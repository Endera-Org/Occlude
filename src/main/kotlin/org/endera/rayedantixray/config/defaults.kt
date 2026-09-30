package org.endera.rayedantixray.config

import org.bukkit.World

private val overworldOres = listOf(
    "COAL_ORE", "COPPER_ORE", "IRON_ORE", "GOLD_ORE", "REDSTONE_ORE", "LAPIS_ORE", "DIAMOND_ORE", "EMERALD_ORE",
    "DEEPSLATE_COAL_ORE", "DEEPSLATE_COPPER_ORE", "DEEPSLATE_IRON_ORE", "DEEPSLATE_GOLD_ORE",
    "DEEPSLATE_REDSTONE_ORE", "DEEPSLATE_LAPIS_ORE", "DEEPSLATE_DIAMOND_ORE", "DEEPSLATE_EMERALD_ORE",
)

private val overworldVeins = listOf(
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

private val netherVeins = listOf(
    FakeVein("NETHER_QUARTZ_ORE", "NETHERRACK", 16, 14, 10, 117),
    FakeVein("NETHER_GOLD_ORE", "NETHERRACK", 10, 10, 10, 117),
    FakeVein("ANCIENT_DEBRIS", "NETHERRACK", 2, 3, 8, 24),
)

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
