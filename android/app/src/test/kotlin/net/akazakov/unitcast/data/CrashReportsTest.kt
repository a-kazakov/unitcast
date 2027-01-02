package net.akazakov.unitcast.data

import android.app.ActivityManager
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED
import android.app.ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.net.Uri
import android.os.Process
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowActivityManager.ApplicationExitInfoBuilder
import java.io.File
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

private const val PID = 4321
private val Recent: Duration = Duration.ofDays(1)

/** A whole query: a part of it would be left in a report. */
private const val SECRET = "my rent / 31 days"

/** Android does this before the app starts. Without it, the provider has the folders of an earlier test. */
internal fun startReportsProvider(context: Context) =
    checkNotNull(context.contentResolver.acquireContentProviderClient("${context.packageName}.reports")).close()

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CrashReportsTest {
    private val app = RuntimeEnvironment.getApplication()
    private val folder = app.noBackupFilesDir.resolve("crashes")
    private val now: Instant = Instant.now()
    private val handler = Thread.getDefaultUncaughtExceptionHandler()

    @Before
    fun setUp() = startReportsProvider(app)

    @After
    fun tearDown() = Thread.setDefaultUncaughtExceptionHandler(handler)

    private fun reports(at: Instant = now) =
        CrashReports(app, CoroutineScope(Dispatchers.Unconfined), Clock.fixed(at, ZoneOffset.UTC))

    private fun found(at: Instant = now): Crash? = reports(at).also { it.find() }.crash.value

    private fun file(name: String, text: String, time: Instant) = folder.apply { mkdirs() }.resolve(name).apply {
        writeText(text)
        setLastModified(time.toEpochMilli())
    }

    private fun exit(
        reason: Int,
        before: Duration = Duration.ofMinutes(1),
        trace: ByteArray? = null,
        importance: Int = IMPORTANCE_FOREGROUND,
        description: String? = null,
    ) {
        val exit = ApplicationExitInfoBuilder.newBuilder().setPid(PID).setReason(reason).setImportance(importance)
            .setTimestamp((now - before).toEpochMilli()).setDescription(description)
        if (trace != null) exit.setTraceInputStream(trace.inputStream())
        shadowOf(app.getSystemService(ActivityManager::class.java)).addApplicationExitInfo(exit.build())
    }

    /** The exception that closed 0.1.54 when the text menu of the field opened. */
    private fun clipboardFailure() = IllegalArgumentException(
        "Extracting native reference is only supported from androidx.compose.ui.platform.AndroidClipboard " +
            "instances but received tk",
    )

    private fun crashWith(failure: Throwable) {
        var passed: Throwable? = null
        Thread.setDefaultUncaughtExceptionHandler { _, thrown -> passed = thrown }
        reports().install()
        Thread({ throw failure }, "worker 1").apply { start() }.join()
        assertEquals("the handler of Android has to run too", failure, passed)
    }

    @Test
    fun `an exception on any thread gets into the report with the version of that time`() = runTest {
        reports().remember("5 km")
        crashWith(clipboardFailure())
        // The process that has ended had another number.
        folder.listFiles().orEmpty().forEach {
            val text = it.readText().split('\n', limit = 2)
            file("$PID.${it.extension}", "0.1.54 (55)\n${text[1]}", now - Duration.ofMinutes(2))
        }
        exit(ApplicationExitInfo.REASON_CRASH, description = "crash")

        val report = checkNotNull(found()).report(withQuery = true)
        listOf("App: 0.1.54 (55)", "API 36", "Reason: exception", "Last query: 5 km", "Thread: worker 1").forEach {
            assertTrue("$it is not in $report", it in report)
        }
        assertTrue(report, "IllegalArgumentException: Extracting native reference is only supported" in report)
        assertTrue(report, "\tat net.akazakov.unitcast.data.CrashReportsTest.clipboardFailure" in report)
    }

    @Test
    fun `running out of memory in Kotlin is an exception too`() {
        crashWith(OutOfMemoryError("Failed to allocate"))
        assertTrue("OutOfMemoryError" in folder.resolve("${Process.myPid()}.exception").readText())
    }

    @Test
    @Config(sdk = [28])
    fun `older versions have only the file of the exception`() {
        assertNull(found())
        file("$PID.query", "0.1.54 (55)\n5 km", now - Duration.ofMinutes(3))
        file("$PID.exception", "0.1.54 (55)\nThread: main\nboom", now - Duration.ofMinutes(2))
        val crash = checkNotNull(found())
        assertEquals("5 km", crash.query)
        assertTrue("boom" in crash.report(withQuery = false))
        assertNull(found(now + Recent))
    }

    @Test
    fun `a native crash has its tombstone as text`() {
        exit(ApplicationExitInfo.REASON_CRASH_NATIVE, trace = tombstone())
        val report = checkNotNull(found()).report(withQuery = true)
        listOf(
            "Reason: native crash",
            "signal 6 (SIGABRT), code -1 (SI_QUEUE), fault address 0x0",
            "Abort message: stack overflow",
            """Thread 12 "worker", crashed""",
            "    #00 pc 00000000000000ff  /lib/libunitcast_bindings.so (answer+8) (BuildId: abc123)",
            """Thread 11 "main"""",
        ).forEach { assertTrue("$it is not in $report", it in report) }
        assertTrue("the crashed thread is first", report.indexOf("worker") < report.indexOf("Thread 11"))
        assertFalse("the memory can have text of the user", SECRET in report)
    }

    @Test
    fun `a damaged tombstone still leaves a report`() {
        exit(ApplicationExitInfo.REASON_CRASH_NATIVE, trace = tombstone().copyOf(20))
        assertTrue("The trace cannot be read" in checkNotNull(found()).report(withQuery = true))
    }

    @Test
    fun `a process that did not answer has its stacks, line by line`() {
        val stacks = listOf(""""main" prio=5 tid=1 Native""", "  | group=main sCount=1", "  at a.b(SourceFile:1)")
            .joinToString("\n")
        exit(ApplicationExitInfo.REASON_ANR, trace = stacks.encodeToByteArray())
        val report = checkNotNull(found()).report(withQuery = true)
        assertTrue(report, "Reason: not responding" in report && stacks in report)
    }

    @Test
    fun `only an end that the user sees counts, and only for a day`() {
        exit(ApplicationExitInfo.REASON_USER_REQUESTED)
        exit(ApplicationExitInfo.REASON_LOW_MEMORY, importance = IMPORTANCE_CACHED)
        exit(ApplicationExitInfo.REASON_SIGNALED, importance = IMPORTANCE_CACHED)
        exit(ApplicationExitInfo.REASON_CRASH, before = Duration.ofHours(25))
        assertNull(found())
        exit(ApplicationExitInfo.REASON_LOW_MEMORY)
        assertTrue("out of memory" in checkNotNull(found()).report(withQuery = true))
    }

    @Test
    fun `a saved report can be taken again for a day, and the next crash takes its place`() = runTest {
        exit(ApplicationExitInfo.REASON_CRASH, before = Duration.ofMinutes(9))
        val reports = reports().apply { find() }
        listOf("first.txt", "second.txt").forEach { name ->
            val target = File(app.cacheDir, name)
            reports.save(Uri.fromFile(target)) {}
            assertTrue(target.readText().startsWith("Crash report of One-Line Unit Converter"))
        }
        assertEquals(found()?.time, reports.recentTime.first())
        assertNull(found(now + Recent))
        exit(ApplicationExitInfo.REASON_CRASH, before = Duration.ofMinutes(1))
        assertEquals((now - Duration.ofMinutes(1)).toEpochMilli(), checkNotNull(found()).time.toEpochMilli())
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `whoever watches the crash sees it go when it is a day old`() = runTest {
        exit(ApplicationExitInfo.REASON_CRASH)
        val clock = object : Clock() {
            override fun instant() = now.plusMillis(testScheduler.currentTime)
            override fun getZone() = ZoneOffset.UTC
            override fun withZone(zone: ZoneId?) = this
        }
        val reports = CrashReports(app, CoroutineScope(Dispatchers.Unconfined), clock)
        val seen = mutableListOf<Instant?>()
        backgroundScope.launch { reports.recentTime.toList(seen) }
        runCurrent()
        assertEquals("nothing is known yet", emptyList<Instant?>(), seen)
        reports.find()
        runCurrent()
        val time = checkNotNull(seen.single())
        val left = Duration.between(now, time + Recent)
        advanceTimeBy(left.toMillis() - 1)
        runCurrent()
        assertEquals(listOf<Instant?>(time), seen)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(listOf(time, null), seen)
    }

    @Test
    fun `a report that could not be written remains available, and the failure is reported`() {
        exit(ApplicationExitInfo.REASON_CRASH)
        var failures = 0
        reports().save(Uri.fromFile(File(app.cacheDir, "missing/chosen.txt"))) { failures++ }
        assertEquals(1, failures)
        reports().save(Uri.fromFile(File(app.cacheDir, "chosen.txt"))) { failures++ }
        assertEquals(1, failures)
        assertTrue(found() != null)
    }

    @Test
    fun `without the consent the query is nowhere in the report`() {
        file("$PID.query", "0.1.54 (55)\n$SECRET", now - Duration.ofMinutes(3))
        file("$PID.exception", "0.1.54 (55)\nThread: main\nbad place 3 in $SECRET", now - Duration.ofMinutes(2))
        exit(ApplicationExitInfo.REASON_CRASH)
        val crash = checkNotNull(found())
        assertTrue("Last query: $SECRET" in crash.report(withQuery = true))
        val report = crash.report(withQuery = false)
        assertFalse(report, SECRET in report)
        assertTrue(report, "\n[query]" in report)
    }

    private fun crashWithQuery(query: String, exception: String): Crash {
        file("$PID.query", "0.1.54 (55)\n$query", now - Duration.ofMinutes(3))
        file("$PID.exception", "0.1.54 (55)\nThread: main\n$exception", now - Duration.ofMinutes(2))
        exit(ApplicationExitInfo.REASON_CRASH)
        return checkNotNull(found())
    }

    @Test
    fun `a short query is hidden too, and the stack stays as it is`() {
        val exception = """
            a.b: bad 42
            in the line of 42
            and 7 more
            \tat a.b.c(SourceFile:42)
            \tSuppressed: a.d42
            \t\tat a.b.e(SourceFile:1)
            Caused by: a.c: 1420
            \t... 42 more
        """.trimIndent().replace("\\t", "\t")
        val report = crashWithQuery("42 ", exception).report(withQuery = false)
        val expected = """
            a.b: [query]
            \tat a.b.c(SourceFile:42)
            \tSuppressed: a.d42
            \t\tat a.b.e(SourceFile:1)
            Caused by: a.c: [query]
            \t... 42 more
        """.trimIndent().replace("\\t", "\t")
        assertTrue(report, report.endsWith("\nThread: main\n$expected"))
    }

    @Test
    fun `a query of several lines is hidden too`() {
        val query = "5 km\nin m"
        val crash = crashWithQuery(query, "a.b: bad place in $query\nCaused by: a.c: $query")
        assertTrue(crash.report(withQuery = false).endsWith("\na.b: [query]\nCaused by: a.c: [query]"))
    }

    @Test
    fun `the message of a native crash does not reveal the query either`() {
        file("$PID.query", "0.1.54 (55)\nstack", now - Duration.ofMinutes(3))
        exit(ApplicationExitInfo.REASON_CRASH_NATIVE, trace = tombstone())
        val crash = checkNotNull(found())
        assertTrue("Abort message: [query]\n" in crash.report(withQuery = false))
    }

    @Test
    fun `the choice stays for this crash, even in another process`() {
        val crash = crashWithQuery(SECRET, "a.b: $SECRET")
        assertTrue(crash.withQuery.value)
        crash.choose(withQuery = false)
        assertFalse(checkNotNull(found()).withQuery.value)
        val target = File(app.cacheDir, "chosen.txt")
        reports().save(Uri.fromFile(target)) {}
        assertFalse(SECRET in target.readText())

        exit(ApplicationExitInfo.REASON_CRASH, before = Duration.ofSeconds(1))
        assertTrue("another crash is another choice", checkNotNull(found()).withQuery.value)
    }

    @Test
    fun `a copy that another app has got does not change any more`() = runTest {
        fun read(copy: Uri?) = checkNotNull(app.contentResolver.openInputStream(checkNotNull(copy)))
            .use { it.reader().readText() }

        val crash = crashWithQuery(SECRET, "a.b: $SECRET")
        val first = reports().share(crash)
        crash.choose(withQuery = false)
        val second = reports().share(crash)
        assertTrue(SECRET in read(first))
        assertFalse(SECRET in read(second))
    }

    @Test
    fun `copies for other apps are deleted after a day`() = runTest {
        reports().share(crashWithQuery(SECRET, "a.b"))
        val copies = app.cacheDir.resolve("reports")
        found(now + Duration.ofHours(23))
        assertEquals(1, copies.list().orEmpty().size)
        found(now + Duration.ofHours(25))
        assertEquals(0, copies.list().orEmpty().size)
    }

    @Test
    fun `a later process with the same number does not lend its query`() {
        exit(ApplicationExitInfo.REASON_CRASH, before = Duration.ofHours(2))
        file("$PID.query", "0.1.56 (57)\n$SECRET", now - Duration.ofHours(1))
        assertNull(checkNotNull(found()).query)
    }

    /** The fields of `tombstone.proto` that the report uses, and some that it leaves out. */
    private fun tombstone(): ByteArray {
        fun frame(function: String) = number(1, 255) + text(4, function) + number(5, 8) +
            text(6, "/lib/libunitcast_bindings.so") + text(8, "abc123")

        fun thread(id: Int, name: String) = bytes(
            16,
            number(1, id) + bytes(2, number(1, id) + text(2, name) + bytes(4, frame("answer")) + text(5, SECRET)),
        )
        val signal = number(1, 6) + text(2, "SIGABRT") + number(3, -1) + text(4, "SI_QUEUE")
        return number(5, 11) + number(6, 12) + bytes(10, signal) + text(14, "stack overflow") +
            thread(11, "main") + thread(12, "worker") + text(18, SECRET)
    }

    private fun varint(value: Long): ByteArray {
        val bytes = mutableListOf<Byte>()
        var rest = value
        while (rest ushr 7 != 0L) {
            bytes += (rest and 0x7f or 0x80).toByte()
            rest = rest ushr 7
        }
        return (bytes + rest.toByte()).toByteArray()
    }

    private fun number(field: Int, value: Int) = varint(field * 8L) + varint(value.toLong())

    private fun bytes(field: Int, value: ByteArray) = varint(field * 8L + 2) + varint(value.size.toLong()) + value

    private fun text(field: Int, value: String) = bytes(field, value.encodeToByteArray())
}
