package org.endera.occlude.block

import java.util.logging.Logger

/** Turns config block entries into sets of global state ids. */
class BlockMatcher(private val states: BlockStates, private val logger: Logger) {
    private val blockIds = Array(states.size, states::blockId)
    private val known = blockIds.filterNotNullTo(HashSet())

    /**
     * Accepts block names (all states), exact states like `minecraft:note_block[note=5]`,
     * and custom block ids. With [variants], `SIGN` also matches `OAK_WALL_SIGN` and friends,
     * in any namespace unless the entry names one.
     */
    fun resolve(entries: List<String>, variants: Boolean = false): BooleanArray {
        val ids = BooleanArray(states.size)
        val blocks = HashSet<String>()
        for (entry in entries) {
            if (states.isCustom(entry) || '[' in entry) {
                state(entry)?.let { ids[it] = true }
                continue
            }
            val matched = if (variants) variantsOf(entry) else listOfNotNull(key(entry).takeIf { it in known })
            if (matched.isEmpty()) logger.warning("Unknown block '$entry', skipping it")
            blocks += matched
        }
        if (blocks.isNotEmpty()) {
            for (id in blockIds.indices) if (blockIds[id] in blocks) ids[id] = true
        }
        return ids
    }

    /** A single state: the default state of a block, or an exact or custom state. */
    fun state(entry: String): Int? {
        val state = if (states.isCustom(entry) || '[' in entry) states.parseState(entry) else states.defaultState(key(entry))
        if (state == null) logger.warning("Unknown block '$entry', skipping it")
        return state
    }

    private fun variantsOf(entry: String): List<String> {
        val namespace = entry.substringBefore(':', "").lowercase().takeIf { it.isNotEmpty() }
        val name = entry.substringAfter(':').lowercase()
        return known.filter { id ->
            val path = id.substringAfter(':')
            (namespace == null || id.startsWith("$namespace:")) && (path == name || path.endsWith("_$name"))
        }
    }

    companion object {
        /** `DIAMOND_ORE` and `minecraft:diamond_ore` both become `minecraft:diamond_ore`. */
        fun key(entry: String): String = entry.trim().lowercase().let { if (':' in it) it else "minecraft:$it" }
    }
}
