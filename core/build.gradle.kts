plugins {
    id("occlude.kotlin")
    `java-library`
}

// Platform-free logic. Paper gets the config library from the EnderaLib plugin, mods bundle it.
dependencies {
    compileOnlyApi("org.jetbrains.kotlin:kotlin-stdlib")
    compileOnlyApi("org.jetbrains.kotlinx:kotlinx-serialization-core:1.11.0")
    compileOnlyApi(EnderaLib.config)

    testImplementation(kotlin("test"))
    testImplementation(EnderaLib.config)
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
}
