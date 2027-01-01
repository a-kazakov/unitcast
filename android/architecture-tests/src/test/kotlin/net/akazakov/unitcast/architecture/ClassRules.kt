package net.akazakov.unitcast.architecture

import com.tngtech.archunit.base.DescribedPredicate
import com.tngtech.archunit.core.domain.JavaAccess
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices

private const val EVERY_CLASS_BELOW = ".."

/** The core must not know any rule. */
internal fun coreIgnoresRules(corePackage: String, rulesPackage: String): ArchRule = noClasses()
    .that()
    .resideInAPackage(corePackage + EVERY_CLASS_BELOW)
    .should()
    .dependOnClassesThat()
    .resideInAPackage(rulesPackage + EVERY_CLASS_BELOW)

/** A rule package must not know another rule package, nor the registry in the root package. */
internal fun rulesAreIsolated(rulesPackage: String): List<ArchRule> = listOf(
    slices()
        .matching("$rulesPackage.(*)..")
        .should()
        .notDependOnEachOther()
        .allowEmptyShould(true),
    noClasses()
        .that()
        .resideInAPackage("$rulesPackage.*..")
        .should()
        .dependOnClassesThat()
        .resideInAPackage(rulesPackage)
        .allowEmptyShould(true),
)

/** The parser must not use Android or the unit data. */
internal fun parserIgnoresPlatformAndUnits(parserPackages: List<String>, unitsPackage: String): ArchRule = noClasses()
    .that()
    .resideInAnyPackage(*parserPackages.map { it + EVERY_CLASS_BELOW }.toTypedArray())
    .should()
    .dependOnClassesThat()
    .resideInAnyPackage("android..", "androidx..", unitsPackage + EVERY_CLASS_BELOW)

/** Same input, same output: no clock, default locale or zone, randomness, I/O or global state. */
internal fun parserIsDeterministic(parserPackages: List<String>): List<ArchRule> {
    val parser = parserPackages.map { it + EVERY_CLASS_BELOW }.toTypedArray()
    return listOf(
        noClasses()
            .that()
            .resideInAnyPackage(*parser)
            .should()
            .accessTargetWhere(readsEnvironment),
        noClasses()
            .that()
            .resideInAnyPackage(*parser)
            .should()
            .dependOnClassesThat(
                resideInAnyPackage(
                    "java.io..",
                    "java.net..",
                    "java.nio.file..",
                    "java.nio.channels..",
                    "kotlin.io..",
                    "kotlin.random..",
                ),
            ),
    )
}

private val environmentReads: Map<String, Set<String>> =
    mapOf(
        "java.lang.System" to setOf("currentTimeMillis", "nanoTime", "getProperty", "getenv"),
        "java.util.Locale" to setOf("getDefault", "setDefault"),
        "java.util.TimeZone" to setOf("getDefault", "setDefault"),
        "java.time.ZoneId" to setOf("systemDefault"),
        "java.time.Clock" to setOf("systemUTC", "systemDefaultZone", "system"),
        "java.util.UUID" to setOf("randomUUID"),
        "java.lang.Math" to setOf("random"),
        "kotlin.time.Clock\$System" to setOf("now"),
    )

private val readsEnvironment: DescribedPredicate<JavaAccess<*>> =
    DescribedPredicate.describe("read the clock, the default locale or zone, or another global") { access ->
        val owner = access.targetOwner.name
        access.name in environmentReads[owner].orEmpty() ||
            (owner.startsWith("java.time.") && access.name == "now") ||
            owner in setOf("java.util.Random", "java.util.concurrent.ThreadLocalRandom", "java.security.SecureRandom")
    }
