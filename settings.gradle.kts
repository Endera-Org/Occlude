plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0"
}
rootProject.name = "Occlude"

include("core", "paper")

// One project per Minecraft version and loader; each folder's gradle.properties pins its versions.
for (loader in listOf("fabric", "neoforge")) {
    file(loader).listFiles { file -> file.isDirectory && file.resolve("build.gradle.kts").exists() }?.forEach {
        include("$loader:${it.name}")
    }
}

// Until EnderaLib 1.6.2 is on JitPack, a sibling checkout provides its config module.
if (file("../EnderaLib").exists()) {
    includeBuild("../EnderaLib") {
        dependencySubstitution {
            substitute(module("com.github.Endera-Org.EnderaLib:config")).using(project(":config"))
        }
    }
}
