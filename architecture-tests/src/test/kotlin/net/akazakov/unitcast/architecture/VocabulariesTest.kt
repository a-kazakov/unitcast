package net.akazakov.unitcast.architecture

import com.tngtech.archunit.core.domain.JavaClasses
import com.tngtech.archunit.core.importer.ClassFileImporter
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class VocabulariesTest {
    private val fixture: JavaClasses = ClassFileImporter().importPackages("fixture")

    @Test
    fun `every data module with content provides its vocabulary`() {
        val root = File(System.getProperty("unitcast.rootDirectory"))

        assertEquals(emptyList<String>(), modulesWithoutVocabulary(root, dataModules, productionClasses, ROOT_PACKAGE))
    }

    @Test
    fun `the unit data and every language are data modules`() {
        assertEquals(setOf(":units", ":language:english"), dataModules)
    }

    @Test
    fun `vocabularies are found by type, as an object or a class`() {
        val found = listOf(":units", ":language:invented").flatMap { vocabulariesOf(it, fixture, "fixture") }

        assertEquals(listOf("InventedUnits", "InventedWords"), found.map { it.javaClass.simpleName })
    }

    @Test
    fun `violation - a data module has content but no vocabulary`(@TempDir root: File) {
        listOf("units", "language/invented", "language/silent").forEach {
            root.resolve("$it/src/main/resources/data.txt").apply { parentFile.mkdirs() }.writeText("blip")
        }
        root.resolve("language/empty").mkdirs()

        assertEquals(
            listOf(":language:silent"),
            modulesWithoutVocabulary(
                root,
                setOf(":units", ":language:invented", ":language:silent", ":language:empty"),
                fixture,
                "fixture",
            ),
        )
    }
}
