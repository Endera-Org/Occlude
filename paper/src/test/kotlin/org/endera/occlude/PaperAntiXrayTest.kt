package org.endera.occlude

import org.endera.occlude.world.PaperAntiXray
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PaperAntiXrayTest {
    class CraftWorld(val config: Configuration) {
        fun getHandle() = this
        fun paperConfig() = config
    }

    class Configuration(@JvmField val anticheat: Anticheat)
    class Anticheat(@JvmField val antiXray: AntiXray)
    class AntiXray(@JvmField val enabled: Boolean)

    @Test
    fun `live Paper settings are read separately for each loaded world`() {
        fun world(enabled: Boolean) = CraftWorld(Configuration(Anticheat(AntiXray(enabled))))
        assertFalse(PaperAntiXray.liveSetting(world(false)))
        assertTrue(PaperAntiXray.liveSetting(world(true)))
    }

    @Test
    fun `world overrides take precedence in either direction and an absent key inherits the default`() {
        val folder = createTempDirectory("occlude-paper-test").toFile()
        val world = File(folder, "paper-world.yml")
        val defaults = File(folder, "paper-world-defaults.yml")
        fun File.configure(enabled: Boolean) = writeText("anticheat:\n  anti-xray:\n    enabled: $enabled\n")
        try {
            assertFalse(PaperAntiXray.fileSetting(world, defaults))
            defaults.configure(true)
            assertTrue(PaperAntiXray.fileSetting(world, defaults))
            world.writeText("anticheat:\n  anti-xray:\n    engine-mode: 1\n")
            assertTrue(PaperAntiXray.fileSetting(world, defaults))
            world.configure(false)
            assertFalse(PaperAntiXray.fileSetting(world, defaults))
            defaults.configure(false)
            world.configure(true)
            assertTrue(PaperAntiXray.fileSetting(world, defaults))
        } finally {
            world.delete()
            defaults.delete()
            folder.delete()
        }
    }
}
