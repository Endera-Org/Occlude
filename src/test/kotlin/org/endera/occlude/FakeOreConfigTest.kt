package org.endera.occlude

import kotlinx.serialization.json.Json
import org.bukkit.World
import org.endera.occlude.config.FakeVein
import org.endera.occlude.config.defaultWorldConfig
import org.endera.occlude.config.upgradeDefaultFakeOres
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FakeOreConfigTest {
    @Test
    fun `existing custom entries load without a height peak`() {
        val entry = Json.decodeFromString<FakeVein>("""{"block":"DIAMOND_ORE","replace":"STONE","veinCount":2,"veinSize":6,"minHeight":0,"maxHeight":16}""")
        assertNull(entry.peakHeight)
        assertEquals(2, entry.veinCount)
        assertTrue(entry.variants.isEmpty())
    }

    @Test
    fun `split stone and deepslate stock entries upgrade to veins with host rock variants`() {
        val defaults = defaultWorldConfig(World.Environment.NORMAL)
        val split = defaults.fakeOres.veins.flatMap {
            listOf(
                it.copy(variants = emptyMap()),
                it.copy(block = "DEEPSLATE_${it.block}", replace = "DEEPSLATE", variants = emptyMap()),
            )
        }
        val updated = upgradeDefaultFakeOres(defaults.copy(fakeOres = defaults.fakeOres.copy(veins = split)), World.Environment.NORMAL)
        assertEquals(defaults, updated)
        assertEquals(listOf("DEEPSLATE", "TUFF"), updated.fakeOres.veins.first().variants["DEEPSLATE_COAL_ORE"])
    }

    @Test
    fun `only unchanged stock vein lists upgrade and disabled state is preserved`() {
        val defaults = defaultWorldConfig(World.Environment.NETHER)
        val old = defaults.copy(fakeOres = defaults.fakeOres.copy(enabled = false, veins = listOf(
            FakeVein("NETHER_QUARTZ_ORE", "NETHERRACK", 16, 14, 10, 117),
            FakeVein("NETHER_GOLD_ORE", "NETHERRACK", 10, 10, 10, 117),
            FakeVein("ANCIENT_DEBRIS", "NETHERRACK", 2, 3, 8, 24),
        )))
        val updated = upgradeDefaultFakeOres(old, World.Environment.NETHER)
        assertEquals(defaults.copy(fakeOres = defaults.fakeOres.copy(enabled = false)), updated)
        assertSame(updated, upgradeDefaultFakeOres(updated, World.Environment.NETHER))

        val customized = old.copy(fakeOres = old.fakeOres.copy(veins = old.fakeOres.veins.map { it.copy(veinCount = 3) }))
        assertSame(customized, upgradeDefaultFakeOres(customized, World.Environment.NETHER))
        assertSame(old, upgradeDefaultFakeOres(old, World.Environment.THE_END))
    }
}
