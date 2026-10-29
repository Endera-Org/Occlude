// Fabric on obfuscated Minecraft (1.21.x): compiled against Mojang's names, remapped to intermediary.
plugins {
    id("occlude.kotlin")
    id("net.fabricmc.fabric-loom-remap")
}

modSources("fabric")

val loom = extensions.getByType<net.fabricmc.loom.api.LoomGradleExtensionAPI>()

dependencies {
    "minecraft"("com.mojang:minecraft:$minecraft")
    "mappings"(loom.officialMojangMappings())
    "modImplementation"("net.fabricmc:fabric-loader:${property("fabric_loader")}")
    "modImplementation"("net.fabricmc.fabric-api:fabric-api:${property("fabric_api")}")
}

nestBundled("include")

loom.mixin.defaultRefmapName.set("occlude.refmap.json")
