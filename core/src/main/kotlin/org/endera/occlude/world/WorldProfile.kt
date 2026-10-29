package org.endera.occlude.world

import org.endera.occlude.block.BlockMatcher
import org.endera.occlude.config.WorldConfig

/** Kinds of blocks we keep out of the client's hands. Stored as bytes in [org.endera.occlude.view.HiddenBlocks]. */
object Kind {
    const val NONE: Byte = 0
    const val ORE: Byte = 1
    const val TILE: Byte = 2
    const val FAKE: Byte = 3
}

/**
 * A fake ore vein with its blocks resolved to state ids. [fakeByHost] maps a host rock state
 * to the ore shown in its place, -1 for blocks the vein leaves alone. Veins starting above
 * [ceiling] are skipped, so decoys only appear where real ores are hidden too.
 */
class CompiledVein(
    val fakeByHost: IntArray,
    val count: Int,
    val size: Int,
    val minY: Int,
    val maxY: Int,
    val peakY: Int? = null,
    val ceiling: Int = Int.MAX_VALUE,
)

/** A world's config compiled into lookup tables the packet and trace threads can read cheaply. */
class WorldProfile(
    val worldName: String,
    val config: WorldConfig,
    val minY: Int,
    val maxY: Int,
    val seed: Long,
    private val oreIds: BooleanArray,
    private val tileIds: BooleanArray,
    private val oreReplacementByY: IntArray,
    val tileReplacement: Int,
    val veins: List<CompiledVein>,
    /** Entity type keys like `minecraft:armor_stand`. */
    val cullTypes: Set<String>,
) {
    val oresEnabled get() = config.ores.enabled
    val tilesEnabled get() = config.tiles.enabled
    val fakesEnabled get() = config.fakeOres.enabled && veins.isNotEmpty()
    /** How far hidden blocks of [kind] are traced; beyond that they stay hidden. */
    fun traceDistance(kind: Byte): Double =
        if (kind == Kind.TILE) config.tiles.maxRaytraceDistance else config.ores.maxRaytraceDistance
    val maxTraceDistance get() = maxOf(config.ores.maxRaytraceDistance, config.tiles.maxRaytraceDistance)
    val updateRadius get() = config.ores.updateRadius.coerceIn(1, 4)

    fun kindOf(state: Int, y: Int): Byte = when {
        oresEnabled && y <= config.ores.maxBlockHeight && oreIds.getOrElse(state) { false } -> Kind.ORE
        tilesEnabled && y in config.tiles.minBlockHeight..config.tiles.maxBlockHeight &&
            tileIds.getOrElse(state) { false } -> Kind.TILE
        else -> Kind.NONE
    }

    /** Whether [state] would be hidden anywhere between [fromY] and [toY]. */
    fun mayHide(state: Int, fromY: Int, toY: Int): Boolean =
        oresEnabled && fromY <= config.ores.maxBlockHeight && oreIds.getOrElse(state) { false } ||
            tilesEnabled && fromY <= config.tiles.maxBlockHeight && toY >= config.tiles.minBlockHeight &&
            tileIds.getOrElse(state) { false }

    /** What the client sees while a block of [kind] at [y] is hidden. */
    fun hiddenState(kind: Byte, y: Int, real: Int): Int = when (kind) {
        Kind.ORE -> oreReplacementByY[(y - minY).coerceIn(0, oreReplacementByY.lastIndex)]
        Kind.TILE -> tileReplacement
        else -> real
    }

    companion object {
        fun compile(world: WorldInfo, config: WorldConfig, matcher: BlockMatcher, seedSalt: Long): WorldProfile {
            val minY = world.minY
            val maxY = world.maxY
            val fallback = matcher.state("STONE") ?: 1
            val thresholds = config.ores.replacementBlocks.entries
                .mapNotNull { (y, block) -> matcher.state(block)?.let { y to it } }
                .sortedByDescending { it.first }
            val byY = IntArray(maxY - minY) { index ->
                val y = minY + index
                thresholds.firstOrNull { it.first <= y }?.second ?: thresholds.lastOrNull()?.second ?: fallback
            }
            val tileIds = matcher.resolve(config.tiles.tileEntities, variants = true)
            matcher.resolve(config.tiles.blacklist, variants = true).forEachIndexed { id, blocked ->
                if (blocked) tileIds[id] = false
            }
            val oreIds = matcher.resolve(config.ores.obfuscateBlocks)
            val veins = config.fakeOres.veins.mapNotNull { vein ->
                val fakeByHost = IntArray(oreIds.size) { -1 }
                for ((ore, rocks) in listOf(vein.block to listOf(vein.replace)) + vein.variants.toList()) {
                    val fake = matcher.state(ore) ?: continue
                    matcher.resolve(rocks).forEachIndexed { id, host -> if (host) fakeByHost[id] = fake }
                }
                if (fakeByHost.all { it < 0 }) return@mapNotNull null
                CompiledVein(
                    fakeByHost = fakeByHost,
                    count = vein.veinCount.coerceAtLeast(0),
                    size = vein.veinSize.coerceIn(0, 64),
                    minY = maxOf(vein.minHeight, minY + 1),
                    maxY = minOf(vein.maxHeight, maxY - 2),
                    peakY = vein.peakHeight,
                    ceiling = if (config.ores.enabled) config.ores.maxBlockHeight else Int.MAX_VALUE,
                )
            }
            val cullTypes = config.entities.entityTypes.mapTo(HashSet(), BlockMatcher::key)
            return WorldProfile(
                worldName = world.id,
                config = config,
                minY = minY,
                maxY = maxY,
                seed = world.seed xor seedSalt,
                oreIds = oreIds,
                tileIds = tileIds,
                oreReplacementByY = byY,
                tileReplacement = matcher.state(config.tiles.replacementBlock) ?: 0,
                veins = veins,
                cullTypes = cullTypes,
            )
        }
    }
}
