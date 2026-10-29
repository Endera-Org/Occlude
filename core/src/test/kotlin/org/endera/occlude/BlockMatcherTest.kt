package org.endera.occlude

import org.endera.occlude.block.BlockMatcher
import org.endera.occlude.block.BlockStates
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals

class BlockMatcherTest {
    private val ids = listOf("minecraft:diamond_ore", "minecraft:deepslate_diamond_ore", "minecraft:oak_wall_sign", "mymod:cherry_sign", "mymod:sign_post")
    private val matcher = BlockMatcher(object : BlockStates {
        override val size = ids.size
        override val occluding = BooleanArray(size)
        override fun blockId(state: Int) = ids[state]
        override fun defaultState(blockId: String) = ids.indexOf(blockId).takeIf { it >= 0 }
        override fun parseState(entry: String): Int? = null
    }, Logger.getAnonymousLogger())

    private fun matched(entries: List<String>, variants: Boolean) =
        matcher.resolve(entries, variants).withIndex().filter { it.value }.map { ids[it.index] }

    @Test
    fun `plain names match one vanilla block while variants span namespaces unless one is named`() {
        assertEquals(listOf("minecraft:diamond_ore"), matched(listOf("DIAMOND_ORE"), variants = false))
        assertEquals(listOf("mymod:cherry_sign"), matched(listOf("mymod:cherry_sign"), variants = false))
        assertEquals(listOf("minecraft:oak_wall_sign", "mymod:cherry_sign"), matched(listOf("SIGN"), variants = true))
        assertEquals(listOf("minecraft:oak_wall_sign"), matched(listOf("minecraft:sign"), variants = true))
        assertEquals(1, matcher.state("deepslate_diamond_ore"))
    }
}
