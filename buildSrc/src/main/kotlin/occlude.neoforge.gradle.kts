// NeoForge runs on Mojang's names in production, so there is no remapping step.
plugins {
    id("occlude.kotlin")
    id("net.neoforged.moddev")
}

modSources("neoforge")

neoForge {
    version = property("neoforge") as String
    mods {
        create("occlude") {
            sourceSet(sourceSets.main.get())
        }
    }
}

nestBundled("jarJar")
