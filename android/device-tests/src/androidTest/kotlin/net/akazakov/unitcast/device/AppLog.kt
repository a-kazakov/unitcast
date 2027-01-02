package net.akazakov.unitcast.device

import android.app.UiAutomation
import android.os.ParcelFileDescriptor
import android.util.Log
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * Follows the log of the device and keeps what is wrong with the app: that it crashes, that it does not respond, and
 * each error that the code in its package writes. Android writes errors of its own in the process of every app.
 */
internal class AppLog(automation: UiAutomation) {
    private val processes = ConcurrentHashMap.newKeySet<String>()
    private val problems = CopyOnWriteArrayList<String>()
    private val marks = ConcurrentHashMap<String, CountDownLatch>()
    private var markCount = 0

    @Volatile
    private var hasEnded = false
    private val code: AppCode

    init {
        fun run(command: String) = ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command))
        val apk = run("pm path $APP").bufferedReader().use { it.readLine() }.removePrefix("package:")
        code = AppCode(run("cat $apk"))
        val output = run("logcat -v threadtime -b main,system,crash,events -T 1")
        thread(isDaemon = true, name = "log") { output.bufferedReader().forEachLine(::read) }
    }

    /** What went wrong since the last call, up to this moment. */
    fun takeProblems(): List<String> {
        val mark = "mark ${markCount++}"
        val latch = CountDownLatch(1)
        marks[mark] = latch
        Log.i(TAG, mark)
        check(latch.await(LOG_SECONDS, TimeUnit.SECONDS)) { "The log of the device has stopped" }
        return problems.toList().also { problems.removeAll(it.toSet()) }
    }

    /** Whether the process of the app has ended since the last call, up to the last look at the problems. */
    fun takeEnd(): Boolean = hasEnded.also { hasEnded = false }

    private fun read(line: String) {
        val (pid, level, tag, message) = LINE.matchEntire(line)?.destructured ?: return
        val entry = "$tag: $message"
        when (tag) {
            TAG -> marks.remove(message)?.countDown()
            "am_proc_start" -> message.split(',').takeIf { it[3] == APP }?.let { processes += it[1] }
            "am_proc_died", "am_kill" -> if (",$APP," in message) hasEnded = true
            "am_crash", "am_anr" -> if (",$APP," in message) problems += entry
            else -> if (isOfApp(pid, level, tag, message)) problems += entry
        }
    }

    /** Another process writes about a crash in the native code of the app. */
    private fun isOfApp(pid: String, level: String, tag: String, message: String) = when (level) {
        "F" -> pid in processes || APP in message
        "E" -> pid in processes && tag in code
        else -> false
    }

    private companion object {
        const val TAG = "UnitcastDeviceTest"
        const val LOG_SECONDS = 20L
        val LINE = Regex("""\S+ \S+ +(\d+) +\d+ ([A-Z]) (.*?) *: (.*)""")
    }
}
