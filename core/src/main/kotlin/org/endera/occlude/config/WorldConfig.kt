package org.endera.occlude.config

import kotlinx.serialization.Serializable
import org.endera.enderalib.utils.configuration.Comment

@Serializable
data class WorldConfig(
    @Comment("Ray traced ore hiding")
    val ores: OreSettings,

    @Comment("Fake ore veins placed inside solid rock to mislead x-ray users")
    val fakeOres: FakeOreSettings,

    @Comment("Hides entities the player has no line of sight to")
    val entities: EntitySettings,

    @Comment("Hides block entities such as chests and spawners the player has no line of sight to")
    val tiles: TileSettings,
)

@Serializable
data class OreSettings(
    val enabled: Boolean,

    @Comment("Ores above this Y are sent untouched, and no fake veins start there")
    val maxBlockHeight: Int,

    @Comment("Hidden ores farther than this from the player stay hidden")
    val maxRaytraceDistance: Double,

    @Comment("Fake ores within this radius of a changed block are removed")
    val updateRadius: Int,

    @Comment("Block ids like DIAMOND_ORE or mymod:ruby_ore, exact states like minecraft:note_block[note=5], or itemsadder: and nexo: ids on Paper")
    val obfuscateBlocks: List<String>,

    @Comment("Block sent in place of a hidden ore, picked by the highest Y threshold at or below the ore")
    val replacementBlocks: Map<Int, String>,
)

@Serializable
data class FakeOreSettings(
    val enabled: Boolean,
    val veins: List<FakeVein>,
)

@Serializable
data class FakeVein(
    val block: String,

    @Comment("Only blocks of this material are turned into fake ore")
    val replace: String,

    @Comment("Vein attempts per chunk; unsuitable rock and exposed positions are skipped")
    val veinCount: Int,

    @Comment("Vein shape size, up to 64; actual block counts vary")
    val veinSize: Int,
    val minHeight: Int,
    val maxHeight: Int,

    @Comment("Most common vein height, tapering towards min/max. Omit for uniform heights")
    val peakHeight: Int? = null,

    @Comment("More ores of the same vein and the rocks each one replaces, e.g. DEEPSLATE_IRON_ORE: [DEEPSLATE, TUFF]")
    val variants: Map<String, List<String>> = emptyMap(),
)

@Serializable
data class EntitySettings(
    val enabled: Boolean,

    @Comment("Entities farther than this are always hidden")
    val maxDistance: Double,

    @Comment("Grows each hitbox before tracing so partly visible entities stay shown")
    val boundingBoxExpansion: Double,

    @Comment("Entity ids like ARMOR_STAND or mymod:golem")
    val entityTypes: List<String>,

    @Comment("Only hide players while they sneak, name tags show through walls anyway")
    val playerOnlySneaking: Boolean,

    @Comment("Ticks between checks of a single entity")
    val updateRate: UpdateRate,
)

@Serializable
data class UpdateRate(
    val default: Int,

    @Comment("Used while the viewer is moving")
    val moving: Int,

    val player: Int,
    val projectile: Int,
)

@Serializable
data class TileSettings(
    val enabled: Boolean,

    @Comment("Hidden block entities farther than this from the player stay hidden")
    val maxRaytraceDistance: Double = 96.0,

    @Comment("Block sent in place of a hidden block entity")
    val replacementBlock: String,

    @Comment("Each name also covers its variants, so SIGN matches OAK_WALL_SIGN")
    val tileEntities: List<String>,

    val blacklist: List<String>,
    val minBlockHeight: Int,
    val maxBlockHeight: Int,
)
