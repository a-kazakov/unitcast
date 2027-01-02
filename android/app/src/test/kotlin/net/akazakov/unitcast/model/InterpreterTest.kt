package net.akazakov.unitcast.model

import kotlinx.coroutines.test.runTest
import net.akazakov.unitcast.R
import net.akazakov.unitcast.bindings.FormulaUnit
import net.akazakov.unitcast.bindings.FormulaWords
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.FormulaReader
import net.akazakov.unitcast.calculation.Response
import net.akazakov.unitcast.model.LocalModel.Reply
import net.akazakov.unitcast.model.LocalModel.Status
import net.akazakov.unitcast.ui.calculated
import net.akazakov.unitcast.ui.today
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.shadows.ShadowLog

@RunWith(RobolectricTestRunner::class)
class InterpreterTest {
    private var foreign = emptyList<String>()
    private val reader = object : FormulaReader {
        override suspend fun words() = words

        override suspend fun foreignNumbers(phrase: String, formula: String) = foreign
    }
    private val calculator = Calculator { text, _ ->
        if (text == "1 lb in kg") {
            calculated(text)
        } else {
            Calculation(Response.Failure("syntax", Span(0, 1)), today, today, units = emptyList())
        }
    }

    private fun interpreter(model: LocalModel, isOn: Boolean = true) =
        ModelInterpreter(model, { reader }, calculator, { isOn }) { "Use {units}. It is {today}." }

    private fun saying(text: String) = FakeModel(Status.Available) { Reply.Text(text) }

    @Test
    fun `a formula that passes both checks is the query`() = runTest {
        listOf("1 lb in kg", " 1 lb in kg\n", "1 lb in kg\nPhrase: next").forEach { text ->
            val model = saying(text)
            val interpreter = interpreter(model)
            assertEquals("1 lb in kg", interpreter.formulaOf("how much is a pound in kilos"))
            val (instruction, phrase) = model.asked.single()
            assertEquals("Use km (kilometre), mi, gallon, acre, year, month, week, day. It is this-day.", instruction)
            assertEquals("how much is a pound in kilos", phrase)
            assertNull(interpreter.attempts.value.single().refusal)
        }
    }

    @Test
    fun `the log has the reason for every refusal, and no part of the phrase`() = runTest {
        suspend fun check(expected: Refusal, details: String, model: FakeModel, isOn: Boolean = true) {
            ShadowLog.clear()
            val interpreter = interpreter(model, isOn)
            assertNull(interpreter.formulaOf("secret 7"))
            val attempt = interpreter.attempts.value.single()
            assertEquals(expected to details, attempt.refusal to attempt.details)
            val log = ShadowLog.getLogsForTag("Unitcast").single().msg
            assertTrue(log, expected.label in log)
            assertFalse(log, "7" in log.substringBefore("("))
            assertTrue("the model is asked once at most", model.asked.size <= 1)
        }
        check(Refusal.Off, "", saying("1 lb in kg"), isOn = false)
        check(Refusal.NoModel, "", FakeModel(Status.Unavailable))
        check(Refusal.NotStarted, "GenAiException 4", FakeModel(Status.Failed("GenAiException 4")))
        check(Refusal.NotDownloaded, "", FakeModel(Status.Downloadable))
        check(Refusal.Downloading, "", FakeModel(Status.Downloading))
        for (reason in listOf(Refusal.Busy, Refusal.Quota, Refusal.Background, Refusal.Failed)) {
            check(reason, "code", FakeModel(Status.Available) { Reply.None(reason, "code") })
        }
        check(Refusal.ByModel, "", saying("REFUSE"))
        check(Refusal.ByModel, "", saying(" \n"))
        check(Refusal.NoAnswer, "syntax", saying("nonsense"))
        foreign = listOf("12", "1985-01-01")
        check(Refusal.ForeignNumber, "12, 1985-01-01", saying("1 lb in kg"))
    }

    @Test
    fun `the page for the reasons has the latest phrase first, and forgets the oldest`() = runTest {
        val interpreter = interpreter(saying("REFUSE"))
        repeat(60) { interpreter.formulaOf("$it") }
        assertEquals((59 downTo 10).map { "$it" }, interpreter.attempts.value.map { it.phrase })
    }

    @Test
    fun `the instruction of the app names only what the engine knows`() {
        val template = RuntimeEnvironment.getApplication().resources.openRawResource(R.raw.instruction)
            .bufferedReader().use { it.readText() }
        val instruction = instructionOf(template, words)
        assertTrue(instruction, "km (kilometre), mi, gallon" in instruction)
        assertTrue(instruction, "month6 1 - this-day → week" in instruction)
        assertFalse(instruction, "{" in instruction)
    }

    @Test
    fun `the names of the units leave room for the rest of the instruction`() {
        val long = List(200) { FormulaUnit("unit-$it", "u$it", listOf("x".repeat(100))) }
        val units = instructionOf("{units}", FormulaWords(long, emptyList(), "", "")).split(", ")
        assertEquals("u0 (${"x".repeat(100)})", units.first())
        assertEquals("rare units are not there", "u80", units.last())
        assertEquals(25, units.count { "x" in it })
    }

    private companion object {
        val words = FormulaWords(
            listOf(FormulaUnit("kilometer", "km", listOf("kilometre")), FormulaUnit("mile", "mi", emptyList())) +
                listOf("gallon", "acre", "year", "month", "week", "day").map { FormulaUnit(it, it, emptyList()) },
            List(12) { "month${it + 1}" },
            "this-day",
            "this-moment",
        )
    }
}
