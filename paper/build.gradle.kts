plugins {
    id("occlude.kotlin")
}

val paperVersion = "1.21.1-R0.1-SNAPSHOT"

repositories {
    maven("https://repo.papermc.io/repository/maven-public/")
    maven("https://repo.codemc.io/repository/maven-releases/")
    maven("https://repo.nexomc.com/releases")
}

dependencies {
    implementation(project(":core"))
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

base.archivesName.set("Occlude")

// Core ships inside the plugin jar; everything else comes from the server and its plugins.
tasks.jar {
    from(project(":core").sourceSets.main.map { it.output })
}

tasks.processResources {
    inputs.property("version", project.version)
    filesMatching("**plugin.yml") {
        expand("version" to project.version)
    }
}
