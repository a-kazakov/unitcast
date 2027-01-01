import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestLogEvent

/** More processes of the app tests need more memory and are not faster. */
private const val MOST_PROCESSES = 8

/** How many processes run the app tests. Robolectric runs the tests of one process one after the other. */
internal val testProcesses: Int = Runtime.getRuntime().availableProcessors().coerceAtMost(MOST_PROCESSES)

/** Prints when each test starts and ends, if tools/tests/run.mjs asks for it: it names those that run at the limit. */
internal fun Test.printEvents() {
    if (project.providers.gradleProperty("unitcast.logTests").isPresent) {
        testLogging.events(TestLogEvent.STARTED, TestLogEvent.PASSED, TestLogEvent.FAILED, TestLogEvent.SKIPPED)
    }
}
