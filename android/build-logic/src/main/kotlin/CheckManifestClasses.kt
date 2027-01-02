import org.gradle.api.DefaultTask
import org.gradle.api.GradleException
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.InputDirectory
import org.gradle.api.tasks.InputFile
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.w3c.dom.Element
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

private const val ANDROID = "http://schemas.android.com/apk/res/android"
private const val PUBLIC = 1

/**
 * Android and some libraries instantiate classes named in the manifest. R8 does not know that: it may remove
 * such a class or its constructor, and only the release build fails, on the device.
 */
@CacheableTask
abstract class CheckManifestClasses : DefaultTask() {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val apks: DirectoryProperty

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val manifest: RegularFileProperty

    @get:OutputFile
    abstract val report: RegularFileProperty

    @TaskAction
    fun check() {
        val names = classesIn(manifest.get().asFile)
        val files = apks.get().asFile.walk().filter { it.extension == "apk" }.toList()
        check(names.isNotEmpty() && files.isNotEmpty()) { "There is no class or no APK to check" }
        val problems = files.flatMap { apk ->
            val creatable = creatableClassesIn(apk)
            names.filter { it !in creatable }.map { "${apk.name}: $it" }
        }
        if (problems.isNotEmpty()) {
            throw GradleException(
                "The manifest names classes that are not in the APK, or not public with a public constructor " +
                    "without parameters. They need a rule in proguard-rules.pro:\n" + problems.joinToString("\n"),
            )
        }
        report.get().asFile.writeText(names.joinToString("\n", postfix = "\n"))
    }
}

/** The components, and what the libraries look up in the meta-data. */
private fun classesIn(manifest: File): Set<String> {
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
    val application = factory.newDocumentBuilder().parse(manifest).getElementsByTagName("application").item(0) as Element
    fun Element.named(attribute: String) = getAttributeNS(ANDROID, attribute).takeIf { it.isNotEmpty() }
    fun all(tag: String) = application.getElementsByTagName(tag).let { nodes -> List(nodes.length) { nodes.item(it) as Element } }
    val parts = listOf("activity", "service", "receiver", "provider").flatMap(::all).mapNotNull { it.named("name") }
    val own = listOf("name", "appComponentFactory", "backupAgent", "zygotePreloadName").mapNotNull(application::named)
    // A library looks up its classes by the key, possibly after a prefix; the value describes them. An entry with a
    // resource is a setting.
    val listed = all("meta-data").filter { it.named("value")?.startsWith("@") == false }
        .mapNotNull { it.named("name")?.substringAfterLast(':') }
        .filter { Regex("""([a-z]\w*\.)+[A-Z]\w*[a-z][\w$]*""").matches(it) }
    return (own + parts + listed).toSortedSet()
}

/** The public classes that have a public constructor without parameters. */
private fun creatableClassesIn(apk: File): Set<String> = ZipFile(apk).use { zip ->
    zip.entries().asSequence().filter { it.name.matches(Regex("""classes\d*\.dex""")) }
        .flatMap { entry -> DexFile(zip.getInputStream(entry).use { it.readBytes() }).creatableClasses() }.toSet()
}

/** As much of https://source.android.com/docs/core/runtime/dex-format as the check needs. */
private class DexFile(bytes: ByteArray) {
    private val data = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)

    fun creatableClasses(): List<String> = List(data.getInt(0x60)) { data.getInt(0x64) + 32 * it }
        .filter { data.getInt(it + 4) and PUBLIC != 0 && hasConstructor(data.getInt(it + 24)) }
        .map { typeAt(data.getInt(it)).removeSurrounding("L", ";").replace('/', '.') }

    private fun hasConstructor(classData: Int): Boolean {
        if (classData == 0) return false
        data.position(classData)
        val (staticFields, instanceFields, directMethods) = List(4) { number() }
        repeat(2 * (staticFields + instanceFields)) { number() }
        var method = 0
        val methods = List(directMethods) {
            method += number()
            val access = number()
            number()
            method to access
        }
        return methods.any { (id, access) -> access and PUBLIC != 0 && isPlainConstructor(data.getInt(0x5C) + 8 * id) }
    }

    private fun isPlainConstructor(method: Int): Boolean {
        val prototype = data.getInt(0x4C) + 12 * (data.getShort(method + 2).toInt() and 0xFFFF)
        return stringAt(data.getInt(method + 4)) == "<init>" && data.getInt(prototype + 8) == 0
    }

    private fun typeAt(index: Int) = stringAt(data.getInt(data.getInt(0x44) + 4 * index))

    private fun stringAt(index: Int): String {
        data.position(data.getInt(data.getInt(0x3C) + 4 * index))
        number()
        val start = data.position()
        val length = generateSequence(start) { it + 1 }.indexOfFirst { data.get(it) == 0.toByte() }
        return String(data.array(), start, length)
    }

    /** An unsigned number in LEB128 at the position. */
    private fun number(): Int {
        var result = 0
        var shift = 0
        do {
            val byte = data.get().toInt()
            result = result or ((byte and 0x7F) shl shift)
            shift += 7
        } while (byte < 0)
        return result
    }
}
