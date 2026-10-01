import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinVersion

plugins {
    kotlin("jvm") version "2.4.20"
    kotlin("plugin.serialization") version "2.4.20"
}

group = "org.endera"
version = "1.0.0"

val paperVersion = "26.2.build.129-stable"

repositories {
    mavenCentral()
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
    maven("https://repo.nexomc.com/releases")
    maven("https://jitpack.io")
}

dependencies {
    compileOnly("org.jetbrains.kotlin:kotlin-stdlib")
    compileOnly("io.papermc.paper:paper-api:$paperVersion")
    compileOnly("com.github.retrooper:packetevents-spigot:2.14.0")
    compileOnly("com.github.Endera-Org:EnderaLib:1.6.0")

    compileOnly("com.github.LoneDev6:API-ItemsAdder:3.6.1") { isTransitive = false }
    compileOnly("com.nexomc:nexo:1.28.0") { isTransitive = false }

    testImplementation(kotlin("test"))
    testImplementation("org.mockito:mockito-core:5.23.0")
}

configurations.testImplementation {
    extendsFrom(configurations.compileOnly.get())
}

tasks.processResources {
    inputs.property("version", rootProject.version)
    filesMatching("**plugin.yml") {
        expand("version" to rootProject.version)
    }
}

tasks.test {
    useJUnitPlatform()
}

kotlin {
    jvmToolchain(25)
    compilerOptions {
        apiVersion.set(KotlinVersion.KOTLIN_2_2)
        jvmTarget.set(JvmTarget.JVM_25)
    }
}

tasks.withType<JavaCompile> {
    targetCompatibility = "25"
}
