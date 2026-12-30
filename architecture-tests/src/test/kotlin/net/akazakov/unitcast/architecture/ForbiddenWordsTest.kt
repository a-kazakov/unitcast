package net.akazakov.unitcast.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import net.akazakov.unitcast.parser.core.Vocabulary
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Requests that hand-written lists missed, with the unit names in them. */
internal val missedRequests =
    mapOf(
        "100 swiss francs" to listOf("swiss francs"),
        "1 long ton in short tons" to listOf("long ton", "short tons"),
        "491.67 Rankine in C" to listOf("Rankine"),
        "0.5 bitcoin" to listOf("bitcoin"),
        "1 btc / 1 eth" to listOf("btc", "eth"),
        "1 eth in gwei" to listOf("eth", "gwei"),
        "500 poundals in lbf" to listOf("poundals", "lbf"),
        "90 deg in gradians" to listOf("deg", "gradians"),
        "1 arcsec in mas" to listOf("arcsec", "mas"),
        "1 millennium in seconds" to listOf("millennium"),
        "10 cun in chi" to listOf("cun", "chi"),
        "7 stremmata in m2" to listOf("stremmata", "m2"),
        "511 keV in MeV" to listOf("keV", "MeV"),
        "20 bucks + 20 quid" to listOf("bucks", "quid"),
    )

/** Runs on the invented vocabularies of `fixture`, the way the real data is checked. */
class ForbiddenWordsTest {
    private val forbidden =
        ForbiddenWords(
            ClassFileImporter().importPackages("fixture").let { classes ->
                listOf(":units", ":language:invented").flatMap { vocabulariesOf(it, classes, "fixture") }
            },
        )

    @Test
    fun `names are found in identifiers, comments and literals, in any case`() {
        assertEquals(listOf("Blips"), forbidden.inKotlin("val distanceInBlips = 1"))
        assertEquals(listOf("ZKM"), forbidden.inKotlin("val BASE_ZKM = 1"))
        assertEquals(listOf("kiloblip"), forbidden.inKotlin("// one kiloblip"))
        assertEquals(listOf("zKm"), forbidden.inKotlin("""val request = "100 zKm""""))
        assertEquals(listOf("ZoRkMiD"), forbidden.inKotlin("/* 1 ZoRkMiD */"))
    }

    @Test
    fun `names of several words are found as a whole`() {
        assertEquals(listOf("long blop"), forbidden.inKotlin("""val request = "1 long blop""""))
        assertEquals(listOf("long Blop"), forbidden.inKotlin("val longBlop = 1"))
        assertEquals(emptyList<String>(), forbidden.inKotlin("val long: Long = 1 // blop"))
    }

    @Test
    fun `symbols are found in comments and literals, in their own case`() {
        assertEquals(listOf("bP"), forbidden.inKotlin("""val request = "5 bP""""))
        assertEquals(listOf("bP"), forbidden.inKotlin("// 240 bP/x"))
        assertEquals(listOf("m2"), forbidden.inKotlin("""val request = "7 m2""""))
        assertEquals(listOf("° Z"), forbidden.inKotlin("""val request = "20 °Z""""))
        assertEquals(emptyList<String>(), forbidden.inKotlin("val bP = 1 // BP and bp"))
    }

    @Test
    fun `a single letter counts only after a number`() {
        assertEquals(listOf("q"), forbidden.inKotlin("""val request = "5 q""""))
        assertEquals(emptyList<String>(), forbidden.inKotlin("""val pattern = "%q" // q"""))
    }

    @Test
    fun `ordinary words are allowed in identifiers and comments, but not in literals`() {
        assertEquals(emptyList<String>(), forbidden.inKotlin("val second = pair.second // the second point"))
        assertEquals(listOf("second"), forbidden.inKotlin("""val name = "second""""))
        assertEquals(listOf("seconds"), forbidden.inKotlin("""val request = "3 seconds""""))
        assertEquals(listOf("point"), forbidden.inKotlin("""val request = "one point""""))
        assertEquals(listOf("blip Second"), forbidden.inKotlin("val blipSecond = 1").filter { it.contains(' ') })
    }

    @Test
    fun `ordinary words in the quantities of a comment are found`() {
        assertEquals(listOf("seconds"), forbidden.inKotlin("/* 3 seconds */"))
        assertEquals(listOf("point", "seconds"), forbidden.inKotlin("// 1 point + 2 seconds"))
        assertEquals(listOf("second"), forbidden.inKotlin("// flubs per second"))
        assertEquals(listOf("second"), forbidden.inKotlin("// 10 flubs/second"))
        assertEquals(listOf("second", "point"), forbidden.inKotlin("// 10 big flubs / (second * point)"))
        assertEquals(listOf("second"), forbidden.inKotlin("// 60/second"))
        assertEquals(listOf("seconds"), forbidden.inKotlin("// (2 + 3) seconds"))
        assertEquals(listOf("seconds"), forbidden.inKotlin("// ((2 + 3) * 4) seconds"))
        assertEquals(listOf("second"), forbidden.inKotlin("// a 3-second span"))
        assertEquals(listOf("seconds"), forbidden.inKotlin("/* It takes 3\n * seconds. */"))
    }

    @Test
    fun `ordinary words in the prose of a comment are allowed`() {
        val comments =
            listOf(
                "// The second operand, at this point.",
                "// the order of point/second does not matter",
                "/* Has 2 operands.\n * The second is a point. */",
                "// 1. second point",
                "// 2 operands; the second one / the first one",
                "// see parse(text) second",
            )

        comments.forEach { assertEquals(emptyList<String>(), forbidden.inKotlin(it), it) }
    }

    @Test
    fun `context words are allowed everywhere`() {
        assertEquals(emptyList<String>(), forbidden.inKotlin("""val request = "5 flub in 3 in" // in"""))
    }

    @Test
    fun `a string template is code, not a currency sign or text`() {
        assertEquals(emptyList<String>(), forbidden.inKotlin("val line = \"\$count \$second \${pair.second}\""))
        assertEquals(listOf("$"), forbidden.inKotlin("val sign = '$'"))
        assertEquals(listOf("$"), forbidden.inKotlin("val request = \"$5\""))
        assertEquals(listOf("$"), forbidden.inKotlin("""val request = "\${'$'}name""""))
    }

    @Test
    fun `other files are text from start to end`() {
        assertEquals(listOf("blips", "seconds", "bP"), forbidden.inFile("requests.txt", "8 blips\n3 seconds\n5 bP"))
    }

    /** A vocabulary that has the words is enough to find them. */
    @Test
    fun `every spelling of a vocabulary is found in literals, comments and text files`() {
        val vocabulary =
            object : Vocabulary {
                override val symbols = setOf("lbf", "m2", "keV", "MeV")
                override val names = missedRequests.values.flatten().map { it.lowercase() }.toSet() - symbols
            }
        val words = ForbiddenWords(listOf(vocabulary))

        missedRequests.forEach { (request, expected) ->
            assertEquals(expected.toSet(), words.inKotlin("val request = \"$request\"").toSet())
            assertEquals(expected.toSet(), words.inKotlin("// $request").toSet())
            assertEquals(expected.toSet(), words.inFile("requests.txt", request).toSet())
        }
    }

    @Test
    fun `the seed list guards the parser until there is data`() {
        val seed = ForbiddenWords(listOf(SeedVocabulary))

        assertEquals(listOf("miles", "km"), seed.inKotlin("""val request = "5 km in miles""""))
        assertEquals(listOf("uSd", "eUr"), seed.inKotlin("""val request = "100 uSd in eUr""""))
    }
}
