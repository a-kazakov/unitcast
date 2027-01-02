package net.akazakov.unitcast.data

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Process
import androidx.annotation.RequiresApi
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

private const val EXCEPTION = "exception"
private const val QUERY = "query"

/** The traces of a process that did not answer are long. What matters is at the start. */
private const val LONGEST_TRACE = 1_000_000

private val Recent = Duration.ofDays(1)

/** The end of an earlier process of the app that the user did not ask for. */
class Crash internal constructor(
    val time: Instant,
    /** The last text in the field, if it is known. */
    val query: String?,
    private val version: String,
    private val reason: String,
    /** The thread and the stack trace, if it was an exception. */
    private val exception: String?,
    isQueryWanted: Boolean,
    private val trace: () -> String?,
) {
    /** Whether the user wants the last query in the report. */
    val withQuery: StateFlow<Boolean>
        field = MutableStateFlow(isQueryWanted)

    fun choose(withQuery: Boolean) {
        this.withQuery.value = withQuery
    }

    /** The name for the file of the report, with the local time. */
    val fileName: String
        get() {
            val time = LocalDateTime.ofInstant(time, ZoneId.systemDefault())
            return "unitcast-crash-${DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT).format(time)}.txt"
        }

    /** All that is known, as text. The last query is nowhere in it [unless the user wants that][withQuery]. */
    fun report(withQuery: Boolean): String {
        val known = query?.takeIf { it.isNotBlank() }
        val hidden = known?.takeUnless { withQuery }?.let(::HiddenQuery)
        val stacks = listOfNotNull(
            exception?.let { hidden?.inException(it) ?: it },
            trace()?.let { hidden?.inTrace(it) ?: it },
        )
        return listOfNotNull(
            "Crash report of One-Line Unit Converter",
            "App: $version",
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.joinToString()}",
            "Time: $time",
            "Reason: $reason",
            known?.takeIf { withQuery }?.let { "Last query: $it" },
            "",
            stacks.joinToString("\n\n").ifEmpty { "Android has no trace of it." },
        ).joinToString("\n")
    }
}

/**
 * Finds the last crash and describes it in a text. The text leaves the device only if the user saves or shares it.
 *
 * Android 11 and later keep the reasons why processes ended, also for crashes in the native library, for a process that
 * did not answer, and for a lack of memory. The stack of an exception is not in there, so a handler writes it to a
 * file, which is all there is on older versions. The files have the number of their process in their names.
 */
class CrashReports(
    private val context: Context,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
    private val clock: Clock = Clock.systemUTC(),
) {
    private val folder = context.noBackupFilesDir.resolve("crashes")

    /** The time of the last crash whose query the user does not want in the report. */
    private val withoutQuery = folder.resolve("without-query")

    /** The copies that other apps may read. */
    private val shared = context.cacheDir.resolve("reports")

    private val version by lazy {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${PackageInfoCompat.getLongVersionCode(info)})"
    }

    /** The last crash; `null` if there was none within a day before the start, or if it is not known yet. */
    val crash: StateFlow<Crash?>
        field = MutableStateFlow<Crash?>(null)

    /** Completed as soon as it is known whether there was a crash. */
    private val isKnown = CompletableDeferred<Unit>()

    /** The time of the crash until it is a day old, and then `null`. Nothing comes before it is known. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val recentTime: Flow<Instant?> = crash.onStart { isKnown.await() }.transformLatest { crash ->
        val left = crash?.let { Duration.between(clock.instant(), it.time + Recent) } ?: Duration.ZERO
        if (left > Duration.ZERO) {
            emit(crash?.time)
            delay(left.toMillis())
        }
        emit(null)
    }

    /** Writes every exception that ends the process to a file. Then the earlier handler does what it always did. */
    fun install() {
        val next = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, failure ->
            write(EXCEPTION) { "Thread: ${thread.name}\n${failure.stackTraceToString()}" }
            next?.uncaughtException(thread, failure)
        }
    }

    /** Keeps the [query] for the report, in case that it is the last one of this process. */
    suspend fun remember(query: String) = withContext(Dispatchers.IO) { write(QUERY) { query } }

    /** Looks for a crash within the last day. */
    fun find() {
        scope.launch {
            // Without a report the app still has to start.
            val found = runCatching { latest() }.getOrNull()
            crash.value = found
            isKnown.complete(Unit)
            // The choice stays for this crash, even if Android ends the process before the report is saved.
            found?.withQuery?.collect { isWanted ->
                val _ = runCatching {
                    if (isWanted) withoutQuery.delete() else withoutQuery.write(found.time)
                }
            }
        }
    }

    /** Writes the report to the [file] that the user has chosen. Calls [onFailure] on the main thread if it cannot. */
    fun save(file: Uri, onFailure: () -> Unit) {
        scope.launch {
            // While the user chose the file, Android may have ended the process.
            val saved = runCatching {
                val crash = checkNotNull(crash.value ?: latest())
                checkNotNull(context.contentResolver.openOutputStream(file, "wt")).use {
                    it.write(crash.report(crash.withQuery.value).encodeToByteArray())
                }
            }
            if (saved.isFailure) withContext(Dispatchers.Main.immediate) { onFailure() }
        }
    }

    /**
     * A copy of the report that another app may read; `null` if there is no space for it. Each has a file of its own,
     * because an app may read an earlier one only later.
     */
    suspend fun share(crash: Crash): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val file = shared.resolve("${UUID.randomUUID()}").apply { mkdirs() }.resolve(crash.fileName)
            file.writeText(crash.report(crash.withQuery.value))
            FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
        }.getOrNull()
    }

    private fun latest(): Crash? {
        val oldest = clock.instant() - Recent
        folder.listFiles().orEmpty().filter { it.time < oldest }.forEach { it.delete() }
        // The user may have left the list of apps without a choice, and then nobody needs the copy.
        shared.listFiles().orEmpty().filter { it.time < oldest }.forEach { it.deleteRecursively() }
        val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            exits()
        } else {
            folder.listFiles { file -> file.extension == EXCEPTION }.orEmpty()
                .map { crashOf(it.nameWithoutExtension, it.time, "exception") { null } }
        }
        return all.filter { it.time > oldest }.maxByOrNull { it.time }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun exits(): List<Crash> = context.getSystemService(ActivityManager::class.java)
        .getHistoricalProcessExitReasons(context.packageName, 0, 0)
        .mapNotNull { exit ->
            val name = nameOfReason(exit) ?: return@mapNotNull null
            val reason = listOfNotNull("$name, status ${exit.status}", exit.description).joinToString(": ")
            crashOf("${exit.pid}", Instant.ofEpochMilli(exit.timestamp), reason) { traceOf(exit) }
        }

    private fun crashOf(process: String, time: Instant, reason: String, trace: () -> String?): Crash {
        // Another process may have got the same number later.
        fun read(kind: String): List<String>? = folder.resolve("$process.$kind")
            .takeIf { it.exists() && it.time <= time }
            ?.let { file -> runCatching { file.readText().split('\n', limit = 2) }.getOrNull() }

        val query = read(QUERY)
        val exception = read(EXCEPTION)
        val crashed = (exception ?: query)?.first() ?: "$version now, unknown at the crash"
        val isQueryWanted = withoutQuery.readTime() != time
        return Crash(time, query?.getOrNull(1), crashed, reason, exception?.getOrNull(1), isQueryWanted, trace)
    }

    /** The first line is the version, because the user may update the app after the crash. */
    private fun write(kind: String, text: () -> String) {
        // The report must never be the reason of a crash, such as on a full disk or without memory for the text.
        val _ = runCatching {
            folder.mkdirs()
            folder.resolve("${Process.myPid()}.$kind").writeText("$version\n${text()}")
        }
    }

    private val File.time: Instant get() = Instant.ofEpochMilli(lastModified())
}

private fun File.write(time: Instant) {
    parentFile?.mkdirs()
    writeText("${time.toEpochMilli()}")
}

private fun File.readTime(): Instant? = runCatching { Instant.ofEpochMilli(readText().toLong()) }.getOrNull()

/** What Android calls a crash, or an end that looks like one to the user; `null` for any other [exit]. */
@RequiresApi(Build.VERSION_CODES.R)
private fun nameOfReason(exit: ApplicationExitInfo): String? {
    // Android ends processes in the background all the time.
    val isVisible = exit.importance <= RunningAppProcessInfo.IMPORTANCE_VISIBLE
    return when (exit.reason) {
        ApplicationExitInfo.REASON_CRASH -> "exception"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "native crash"
        ApplicationExitInfo.REASON_ANR -> "not responding"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "failed to start"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "out of memory".takeIf { isVisible }
        ApplicationExitInfo.REASON_SIGNALED -> "ended by a signal".takeIf { isVisible }
        else -> null
    }
}

/** The stacks of a process that did not answer, or from Android 12 on those of a native crash. */
@RequiresApi(Build.VERSION_CODES.R)
private fun traceOf(exit: ApplicationExitInfo): String? = runCatching {
    exit.traceInputStream?.use { stream ->
        if (exit.reason == ApplicationExitInfo.REASON_CRASH_NATIVE) {
            tombstoneText(stream.readBytes())
        } else {
            stream.start()
        }
    }
}.getOrElse { "The trace cannot be read: $it" }

private fun InputStream.start(): String = bufferedReader().run {
    val text = CharArray(LONGEST_TRACE)
    var length = 0
    while (length < text.size) {
        val count = read(text, length, text.size - length)
        if (count < 0) break
        length += count
    }
    String(text, 0, length)
}
