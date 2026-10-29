// Fabric on unobfuscated Minecraft (26.x): no mappings, nothing to remap.
plugins {
    id("occlude.kotlin")
    id("net.fabricmc.fabric-loom")
}

modSources("fabric")

dependencies {
    "minecraft"("com.mojang:minecraft:$minecraft")
    "implementation"("net.fabricmc:fabric-loader:${property("fabric_loader")}")
    "implementation"("net.fabricmc.fabric-api:fabric-api:${property("fabric_api")}")
}

nestBundled("include")
