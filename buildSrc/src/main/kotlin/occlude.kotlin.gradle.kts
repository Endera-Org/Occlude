import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

// Shared by every module: Kotlin on Java 21 bytecode, the oldest runtime any supported server uses.
// Projects compiling against a newer Minecraft raise it with a `java_version` property.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
}

group = "org.endera"
version = rootProject.version

repositories {
    mavenCentral()
    maven("https://jitpack.io")
}

val java = (findProperty("java_version") as String?)?.toInt() ?: 21

kotlin {
    jvmToolchain(java)
    compilerOptions {
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
        jvmTarget.set(JvmTarget.fromTarget(java.toString()))
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.release.set(java)
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
}
