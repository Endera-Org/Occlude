package org.endera.rayedantixray.block

import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.block.data.BlockData
import java.util.logging.Logger

/** Turns config block entries into sets of global state ids. */
class BlockMatcher(private val registry: BlockRegistry, private val logger: Logger) {

    /**
     * Accepts material names (all states), exact states like `minecraft:note_block[note=5]`,
     * and custom block ids. With [variants], `SIGN` also matches `OAK_WALL_SIGN` and friends.
     */
    fun resolve(entries: List<String>, variants: Boolean = false): BooleanArray {
        val ids = BooleanArray(registry.size)
        val materials = HashSet<Material>()
        for (entry in entries) {
            if (CustomBlocks.isCustom(entry) || '[' in entry) {
                state(entry)?.let { ids[it] = true }
                continue
            }
            val matched = if (variants) {
                val name = entry.uppercase()
                registry.materials.filter { it.name == name || it.name.endsWith("_$name") }
            } else {
                listOfNotNull(Material.matchMaterial(entry)?.takeIf { it.isBlock })
            }
            if (matched.isEmpty()) logger.warning("Unknown block '$entry', skipping it")
            materials += matched
        }
        if (materials.isNotEmpty()) {
            for (id in 0 until registry.size) if (registry.material(id) in materials) ids[id] = true
        }
        return ids
    }

    /** A single state: the default state of a material, or an exact or custom state. */
    fun state(entry: String): Int? {
        val data: BlockData? = when {
            CustomBlocks.isCustom(entry) -> CustomBlocks.blockData(entry)
            '[' in entry -> runCatching { Bukkit.createBlockData(entry) }.getOrNull()
            else -> Material.matchMaterial(entry)?.takeIf { it.isBlock }?.createBlockData()
        }
        if (data == null) logger.warning("Unknown block '$entry', skipping it")
        return data?.let(BlockRegistry::idOf)
    }
}
