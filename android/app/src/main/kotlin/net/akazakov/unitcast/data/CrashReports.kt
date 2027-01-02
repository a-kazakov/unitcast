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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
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

private const val EXCEPTION = "exception"
private const val QUERY = "query"
private const val QUERY_MARK = "[query]"

/** A shorter query is part of so many words that it says nothing. */
private const val SHORTEST_HIDDEN = 3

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
    private val trace: () -> String?,
) {
    /** The name for the file of the report, with the local time. */
    val fileName: String
        get() {
            val time = LocalDateTime.ofInstant(time, ZoneId.systemDefault())
            return "unitcast-crash-${DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmm", Locale.ROOT).format(time)}.txt"
        }

    /** All that is known, as text. The last query is nowhere in it [unless the user wants that][withQuery]. */
    fun report(withQuery: Boolean): String {
        val known = query?.takeIf { it.isNotBlank() }
        val text = listOfNotNull(
            "Crash report of One-Line Unit Converter",
            "App: $version",
            "Android: ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
            "Device: ${Build.MANUFACTURER} ${Build.MODEL}, ${Build.SUPPORTED_ABIS.joinToString()}",
            "Time: $time",
            "Reason: $reason",
            known?.takeIf { withQuery }?.let { "Last query: $it" },
            "",
            trace() ?: "Android has no trace of it.",
        ).joinToString("\n")
        // The message of an exception can have the query in it.
        val isHidden = !withQuery && known != null && known.length >= SHORTEST_HIDDEN
        return if (isHidden) text.replace(known, QUERY_MARK) else text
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

    /** The time of the last crash that the user has saved or dismissed. */
    private val handled = folder.resolve("handled")

    private val version by lazy {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        "${info.versionName} (${PackageInfoCompat.getLongVersionCode(info)})"
    }

    /** The crash that the user has not been told about yet; `null` if there is none or it is not known yet. */
    val crash: StateFlow<Crash?>
        field = MutableStateFlow<Crash?>(null)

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
        // Without a report the app still has to start.
        scope.launch { crash.value = runCatching { latest() }.getOrNull() }
    }

    /** Writes the report to the file that the user has chosen. After that, the crash does not come back. */
    fun save(file: Uri, withQuery: Boolean) {
        scope.launch {
            // While the user chose the file, Android may have ended the process.
            val saved = runCatching {
                checkNotNull(crash.value ?: latest()).also { crash ->
                    checkNotNull(context.contentResolver.openOutputStream(file, "wt")).use {
                        it.write(crash.report(withQuery).encodeToByteArray())
                    }
                }
            }
            saved.onSuccess(::forget)
        }
    }

    /** A copy of the report that another app may read; `null` if there is no space for it. */
    suspend fun share(crash: Crash, withQuery: Boolean): Uri? = withContext(Dispatchers.IO) {
        runCatching {
            val file = context.cacheDir.resolve("reports").apply { mkdirs() }.resolve(crash.fileName)
            file.writeText(crash.report(withQuery))
            FileProvider.getUriForFile(context, "${context.packageName}.reports", file)
        }.getOrNull()
    }

    fun dismiss(crash: Crash) {
        scope.launch { forget(crash) }
    }

    private fun forget(crash: Crash) {
        val _ = runCatching {
            folder.mkdirs()
            handled.writeText("${crash.time.toEpochMilli()}")
            context.cacheDir.resolve("reports").deleteRecursively()
        }
        this.crash.value = null
    }

    private fun latest(): Crash? {
        val oldest = clock.instant() - Recent
        folder.listFiles().orEmpty().filter { it != handled && it.time < oldest }.forEach { it.delete() }
        val last = runCatching { Instant.ofEpochMilli(handled.readText().toLong()) }.getOrDefault(Instant.EPOCH)
        val all = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            exits()
        } else {
            folder.listFiles { file -> file.extension == EXCEPTION }.orEmpty()
                .map { crashOf(it.nameWithoutExtension, it.time, "exception") { null } }
        }
        return all.filter { it.time > maxOf(oldest, last) }.maxByOrNull { it.time }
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
        return Crash(time, query?.getOrNull(1), crashed, reason) {
            listOfNotNull(exception?.getOrNull(1), trace()).joinToString("\n\n").ifEmpty { null }
        }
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
