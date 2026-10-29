plugins {
    id("occlude.kotlin")
    `java-library`
}

// Platform-free logic. Paper gets the config library from the EnderaLib plugin, mods bundle it.
dependencies {
    compileOnlyApi("org.jetbrains.kotlin:kotlin-stdlib")
    compileOnlyApi("org.jetbrains.kotlinx:kotlinx-serialization-core:1.11.0")
    compileOnlyApi("com.github.Endera-Org.EnderaLib:config:1.6.2")

    testImplementation(kotlin("test"))
    testImplementation("com.github.Endera-Org.EnderaLib:config:1.6.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
}
