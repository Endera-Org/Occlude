package org.endera.occlude.block

/** The running server's block states, indexed by the global state ids used in packets. */
interface BlockStates {
    val size: Int

    /** Opaque full cubes, the blocks that fully stop a ray, by state id. */
    val occluding: BooleanArray

    /** `namespace:path` of the block a state belongs to, null for unused ids. */
    fun blockId(state: Int): String?

    /** The default state of a block id like `minecraft:stone`. */
    fun defaultState(blockId: String): Int?

    /** Exact states like `minecraft:note_block[note=5]` and the entries [isCustom] accepts. */
    fun parseState(entry: String): Int?

    /** Platform ids, e.g. `nexo:ruby_ore`, that only [parseState] understands. */
    fun isCustom(entry: String): Boolean = false
}
