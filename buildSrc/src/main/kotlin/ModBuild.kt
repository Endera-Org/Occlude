import org.gradle.api.Project
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.tasks.SourceSetContainer
import org.gradle.api.tasks.testing.Test
import org.gradle.kotlin.dsl.getByType
import org.gradle.language.jvm.tasks.ProcessResources
import org.gradle.jvm.tasks.Jar
import org.gradle.kotlin.dsl.named
import org.gradle.kotlin.dsl.withType
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

/** Libraries every mod jar nests along with their dependencies, since mod loaders don't provide them. */
val bundledLibraries = listOf(
    EnderaLib.config,
    "org.jetbrains.kotlin:kotlin-stdlib:2.4.20",
    "org.jetbrains.kotlin:kotlin-reflect:2.4.20",
)

/**
 * Adds [bundledLibraries] and every jar they pull in to the loader's nesting configuration
 * (`include` on Fabric, `jarJar` on NeoForge). Resolved lazily, when the loader packages the jar.
 */
fun Project.nestBundled(configuration: String) {
    val bundled = configurations.create("bundled") {
        isCanBeConsumed = false
        exclude(mapOf("group" to "org.jetbrains", "module" to "annotations"))
    }
    for (library in bundledLibraries) dependencies.add(bundled.name, library)
    configurations.getByName(configuration).dependencies.addAllLater(provider {
        bundled.incoming.artifacts.artifacts.map { artifact ->
            val id = artifact.id.componentIdentifier
            check(id is ModuleComponentIdentifier) { "Expected a published module for $id" }
            dependencies.create("${id.group}:${id.module}:${id.version}")
        }
    })
}

/** Minecraft version this project builds against, from the version folder's gradle.properties. */
val Project.minecraft: String get() = property("minecraft") as String

/**
 * Wires a per-version loader project to the shared sources: core is merged into the jar,
 * `mod/` holds the vanilla code both loaders share and `<loader>/` the loader glue.
 * Each folder under `mod/compat/` implements one vanilla API in one of its shapes;
 * the `compat` property lists the ones matching this Minecraft version.
 */
fun Project.modSources(loader: String) {
    val compat = (property("compat") as String).split(',').map(String::trim)
    val root = rootProject.layout.projectDirectory
    val sourceSets = extensions.getByType<SourceSetContainer>()
    val main = sourceSets.getByName("main")
    val kotlinSources = extensions.getByType<KotlinJvmProjectExtension>().sourceSets
    kotlinSources.getByName("main").kotlin.apply {
        srcDir(root.dir("mod/src/main/kotlin"))
        compat.forEach { srcDir(root.dir("mod/compat/$it/kotlin")) }
        srcDir(root.dir("$loader/src/main/kotlin"))
    }
    // Exercise the common packet encoder against vanilla registries. NeoForge's patched
    // registries require a full FML launch and client assets even for a section unit test.
    if (loader == "fabric") {
        kotlinSources.getByName("test").kotlin.srcDir(root.dir("mod/src/test/kotlin"))
        dependencies.add("testImplementation", "org.jetbrains.kotlin:kotlin-test")
        tasks.withType<Test>().configureEach { workingDir(layout.buildDirectory) }
    }
    main.java.srcDir(root.dir("mod/src/main/java"))
    compat.forEach { main.java.srcDir(root.dir("mod/compat/$it/java")) }
    main.resources.srcDir(root.dir("mod/src/main/resources"))
    main.resources.srcDir(root.dir("$loader/src/main/resources"))

    dependencies.add("implementation", dependencies.project(mapOf("path" to ":core")))
    for (library in bundledLibraries) dependencies.add("implementation", library)

    val core = evaluationDependsOn(":core").extensions.getByType<SourceSetContainer>().getByName("main")
    tasks.named<Jar>("jar") {
        from(core.output)
        from(rootProject.file("LICENSE"))
    }
    val properties = mapOf(
        "version" to version.toString(),
        "minecraft" to property("minecraft_range") as String,
    )
    tasks.withType<ProcessResources>().configureEach {
        inputs.properties(properties)
        filesMatching(listOf("fabric.mod.json", "META-INF/neoforge.mods.toml")) { expand(properties) }
    }
    extensions.getByType<org.gradle.api.plugins.BasePluginExtension>().archivesName.set("occlude-$loader-mc$minecraft")
}
