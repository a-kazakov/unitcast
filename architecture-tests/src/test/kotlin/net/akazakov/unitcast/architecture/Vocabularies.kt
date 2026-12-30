package net.akazakov.unitcast.architecture

import com.tngtech.archunit.core.domain.JavaClass
import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.domain.JavaModifier
import net.akazakov.unitcast.parser.core.Vocabulary
import java.io.File

/** The modules whose data the parser must not know. A new language belongs to them by its path. */
internal val dataModules: Set<String> =
    modulePolicies.keys.filter { it == ":units" || it.startsWith(":language:") }.toSet()

private fun packageOf(module: String, rootPackage: String): String = rootPackage + module.replace(':', '.')

/** The vocabularies that [module] provides, found by type, so that none has to be registered. */
internal fun vocabulariesOf(module: String, classes: JavaClasses, rootPackage: String): List<Vocabulary> {
    val modulePackage = packageOf(module, rootPackage)
    return classes
        .filter { it.packageName == modulePackage || it.packageName.startsWith("$modulePackage.") }
        .filter { it.isAssignableTo(Vocabulary::class.java) }
        .filterNot { it.isInterface || JavaModifier.ABSTRACT in it.modifiers }
        .map(::instantiate)
}

private fun instantiate(javaClass: JavaClass): Vocabulary {
    val type = javaClass.reflect()
    val instance =
        type.declaredFields.find { it.name == "INSTANCE" }?.apply { isAccessible = true }?.get(null)
            ?: type.getDeclaredConstructor().apply { isAccessible = true }.newInstance()
    return instance as Vocabulary
}

/** The [modules] below [root] that have production files, but no vocabulary with a word in it. */
internal fun modulesWithoutVocabulary(
    root: File,
    modules: Set<String>,
    classes: JavaClasses,
    rootPackage: String,
): List<String> = modules
    .filter { module ->
        root.resolve(module.trim(':').replace(':', '/')).resolve("src/main").walkTopDown().any { it.isFile }
    }.filter { module ->
        vocabulariesOf(module, classes, rootPackage).all { it.names.isEmpty() && it.symbols.isEmpty() }
    }
