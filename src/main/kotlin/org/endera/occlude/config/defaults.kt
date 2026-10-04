package org.endera.occlude.config

import org.bukkit.World

private val overworldOres = listOf(
    "COAL_ORE", "COPPER_ORE", "IRON_ORE", "GOLD_ORE", "REDSTONE_ORE", "LAPIS_ORE", "DIAMOND_ORE", "EMERALD_ORE",
    "DEEPSLATE_COAL_ORE", "DEEPSLATE_COPPER_ORE", "DEEPSLATE_IRON_ORE", "DEEPSLATE_GOLD_ORE",
    "DEEPSLATE_REDSTONE_ORE", "DEEPSLATE_LAPIS_ORE", "DEEPSLATE_DIAMOND_ORE", "DEEPSLATE_EMERALD_ORE",
)

private val legacyOverworldVeins = listOf(
    FakeVein("COAL_ORE", "STONE", 10, 16, 0, 128),
    FakeVein("COPPER_ORE", "STONE", 20, 8, 0, 64),
    FakeVein("IRON_ORE", "STONE", 10, 8, 0, 64),
    FakeVein("GOLD_ORE", "STONE", 2, 8, 0, 32),
    FakeVein("REDSTONE_ORE", "STONE", 8, 7, 0, 16),
    FakeVein("LAPIS_ORE", "STONE", 1, 6, 0, 32),
    FakeVein("DIAMOND_ORE", "STONE", 1, 7, 0, 16),
    FakeVein("EMERALD_ORE", "STONE", 1, 1, 0, 32),
    FakeVein("DEEPSLATE_COAL_ORE", "DEEPSLATE", 5, 16, -64, 0),
    FakeVein("DEEPSLATE_COPPER_ORE", "DEEPSLATE", 20, 8, -64, 0),
    FakeVein("DEEPSLATE_IRON_ORE", "DEEPSLATE", 5, 8, -64, 0),
    FakeVein("DEEPSLATE_GOLD_ORE", "DEEPSLATE", 2, 8, -64, 0),
    FakeVein("DEEPSLATE_REDSTONE_ORE", "DEEPSLATE", 4, 7, -64, 0),
    FakeVein("DEEPSLATE_LAPIS_ORE", "DEEPSLATE", 1, 6, -64, 0),
    FakeVein("DEEPSLATE_DIAMOND_ORE", "DEEPSLATE", 1, 7, -64, 0),
    FakeVein("DEEPSLATE_EMERALD_ORE", "DEEPSLATE", 1, 1, -64, 0),
)

private val legacyNetherVeins = listOf(
    FakeVein("NETHER_QUARTZ_ORE", "NETHERRACK", 16, 14, 10, 117),
    FakeVein("NETHER_GOLD_ORE", "NETHERRACK", 10, 10, 10, 117),
    FakeVein("ANCIENT_DEBRIS", "NETHERRACK", 2, 3, 8, 24),
)

// One vein spans both rock layers, the host rock under each block selects the ore variant.
private fun oreVein(ore: String, count: Int, size: Int, minY: Int, maxY: Int, peak: Int? = null) = FakeVein(
    "${ore}_ORE", "STONE", count, size, minY, maxY, peak,
    mapOf("${ore}_ORE" to listOf("GRANITE", "DIORITE", "ANDESITE"), "DEEPSLATE_${ore}_ORE" to listOf("DEEPSLATE", "TUFF")),
)

// Approximate ordinary deposits, without biome-specific bonuses or large ore veins.
// Emerald decoys are opt-in because we don't filter candidate positions by mountain biome.
private val overworldVeins = listOf(
    oreVein("COAL", 10, 17, 0, 192, 96),
    oreVein("COPPER", 12, 10, -16, 112, 48),
    oreVein("IRON", 8, 9, -24, 56, 16),
    oreVein("IRON", 2, 4, -64, -25),
    oreVein("GOLD", 4, 9, -64, 32, -16),
    oreVein("REDSTONE", 6, 8, -64, 16, -64),
    oreVein("LAPIS", 2, 7, -32, 32, 0),
    oreVein("DIAMOND", 4, 6, -64, 16, -64),
)

// The previous stock list: the same veins as separate stone and deepslate entries, stone hosts only.
private val splitOverworldVeins = overworldVeins.flatMap {
    listOf(
        it.copy(variants = emptyMap()),
        it.copy(block = "DEEPSLATE_${it.block}", replace = "DEEPSLATE", variants = emptyMap()),
    )
}

private val netherVeins = listOf(
    FakeVein("NETHER_QUARTZ_ORE", "NETHERRACK", 12, 14, 10, 117),
    FakeVein("NETHER_GOLD_ORE", "NETHERRACK", 8, 10, 10, 117),
    FakeVein("ANCIENT_DEBRIS", "NETHERRACK", 1, 3, 8, 24, 16),
)

/** Upgrade only a complete, unchanged stock vein list; retain every operator customization. */
internal fun upgradeDefaultFakeOres(config: WorldConfig, environment: World.Environment): WorldConfig {
    val (old, updated) = when (environment) {
        World.Environment.NORMAL -> listOf(legacyOverworldVeins, splitOverworldVeins) to overworldVeins
        World.Environment.NETHER -> listOf(legacyNetherVeins) to netherVeins
        else -> return config
    }
    if (config.fakeOres.veins !in old) return config
    return config.copy(fakeOres = config.fakeOres.copy(veins = updated))
}

private val cullEntities = listOf(
    "PLAYER", "ARMOR_STAND", "ITEM_FRAME", "GLOW_ITEM_FRAME", "PAINTING", "TNT",
    "MINECART", "CHEST_MINECART", "FURNACE_MINECART", "HOPPER_MINECART", "SPAWNER_MINECART", "TNT_MINECART",
    "ENDERMAN", "BLAZE", "WITCH",
)

private val tileBlocks = listOf(
    "BEACON", "BREWING_STAND", "CHEST", "COMMAND_BLOCK", "STRUCTURE_BLOCK", "COMPARATOR", "CONDUIT",
    "DAYLIGHT_DETECTOR", "DISPENSER", "DROPPER", "ENCHANTING_TABLE", "END_PORTAL_FRAME", "FURNACE", "LECTERN",
    "HOPPER", "JUKEBOX", "NOTE_BLOCK", "REPEATER", "CRAFTING_TABLE", "BARREL", "BELL", "JIGSAW", "BEEHIVE",
    "SCULK_SENSOR", "SCULK_CATALYST", "SCULK_SHRIEKER", "CHISELED_BOOKSHELF", "DECORATED_POT", "SMOKER",
    "CRAFTER", "SPAWNER", "VAULT", "PISTON", "SHULKER_BOX", "SIGN", "BANNER", "HEAD", "SKULL", "BED",
)

private fun entities() = EntitySettings(
    enabled = true,
    maxDistance = 64.0,
    boundingBoxExpansion = 0.5,
    entityTypes = cullEntities,
    playerOnlySneaking = true,
    updateRate = UpdateRate(default = 3, moving = 1, player = 1, projectile = 1),
)

private fun tiles(minY: Int, maxY: Int) = TileSettings(
    enabled = true,
    replacementBlock = "AIR",
    tileEntities = tileBlocks,
    blacklist = listOf("CAMPFIRE", "SOUL_CAMPFIRE"),
    minBlockHeight = minY,
    maxBlockHeight = maxY,
)

/** The config a newly seen world starts with, based on its dimension. */
fun defaultWorldConfig(environment: World.Environment): WorldConfig = when (environment) {
    World.Environment.NETHER -> WorldConfig(
        ores = OreSettings(
            enabled = true,
            maxBlockHeight = 128,
            maxRaytraceDistance = 64.0,
            updateRadius = 2,
            obfuscateBlocks = listOf("NETHER_GOLD_ORE", "NETHER_QUARTZ_ORE", "ANCIENT_DEBRIS"),
            replacementBlocks = mapOf(0 to "NETHERRACK"),
        ),
        fakeOres = FakeOreSettings(enabled = true, veins = netherVeins),
        entities = entities(),
        tiles = tiles(0, 256),
    )

    World.Environment.THE_END -> WorldConfig(
        ores = OreSettings(
            enabled = false,
            maxBlockHeight = 256,
            maxRaytraceDistance = 64.0,
            updateRadius = 2,
            obfuscateBlocks = emptyList(),
            replacementBlocks = mapOf(0 to "END_STONE"),
        ),
        fakeOres = FakeOreSettings(enabled = false, veins = emptyList()),
        entities = entities(),
        tiles = tiles(0, 256),
    )

    else -> WorldConfig(
        ores = OreSettings(
            enabled = true,
            maxBlockHeight = 64,
            maxRaytraceDistance = 64.0,
            updateRadius = 2,
            obfuscateBlocks = overworldOres,
            replacementBlocks = mapOf(0 to "STONE", -64 to "DEEPSLATE"),
        ),
        fakeOres = FakeOreSettings(enabled = true, veins = overworldVeins),
        entities = entities(),
        tiles = tiles(-64, 320),
    )
}
