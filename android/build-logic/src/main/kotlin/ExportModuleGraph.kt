import org.gradle.api.DefaultTask
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.provider.Property
import org.gradle.api.tasks.CacheableTask
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.TaskAction

/** Value of the `Usage` attribute that marks the exported module graph files. */
const val MODULE_GRAPH_USAGE: String = "unitcast-module-graph"

private val PRODUCTION_BUCKETS = listOf("api", "implementation", "compileOnly", "compileOnlyApi", "runtimeOnly")

/** `implementation`, `debugImplementation`, ... but no test configuration. */
internal fun isProductionBucket(configuration: String): Boolean =
    !configuration.contains("test", ignoreCase = true) &&
        PRODUCTION_BUCKETS.any { configuration.endsWith(it, ignoreCase = true) }

/** `testImplementation`, `androidTestImplementation`, `testFixturesApi`, ... */
internal fun isTestBucket(configuration: String): Boolean =
    configuration.contains("test", ignoreCase = true) &&
        PRODUCTION_BUCKETS.any { configuration.endsWith(it, ignoreCase = true) }

/** Writes the module path on the first line and one declared dependency on each following line. */
@CacheableTask
abstract class ExportModuleGraph : DefaultTask() {
    @get:Input
    abstract val module: Property<String>

    @get:Input
    abstract val dependencies: ListProperty<String>

    @get:OutputFile
    abstract val output: RegularFileProperty

    @TaskAction
    fun export() {
        val lines = listOf(module.get()) + dependencies.get()
        output.get().asFile.writeText(lines.joinToString(separator = "\n", postfix = "\n"))
    }
}
