package net.akazakov.unitcast.calculation

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class QueryDeadlineTest {
    @Test
    fun deadlineStopsTheWorkerAndDiscardsLateAnswers() = runTest {
        val pending = CompletableDeferred<String>()
        var stopped = false
        assertNull(pending.awaitQuery { stopped = true })
        assertEquals(3_000L, testScheduler.currentTime)
        assertTrue(stopped)
        assertFalse(pending.complete("late"))
    }

    @Test
    fun aNewEditProducesNoResult() = runTest {
        val pending = CompletableDeferred<String>()
        var stopped = false
        var delivered = false
        val edit = launch(start = CoroutineStart.UNDISPATCHED) {
            pending.awaitQuery { stopped = true }
            delivered = true
        }
        edit.cancelAndJoin()
        assertTrue(stopped)
        assertTrue(pending.isCancelled)
        assertFalse(delivered)
    }

    @Test
    fun anAnswerBeforeTheDeadlineSurvives() = runTest {
        val pending = CompletableDeferred("answer")
        assertEquals("answer", pending.awaitQuery { error("unexpected cancellation") })
    }
}
