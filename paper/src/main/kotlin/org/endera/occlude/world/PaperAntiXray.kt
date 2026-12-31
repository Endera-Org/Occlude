package org.endera.occlude.world

import org.bukkit.World
import org.bukkit.configuration.file.YamlConfiguration
import java.io.File
import java.util.logging.Logger

/** Only called when worlds start. Paper has no public API for the effective per-world value. */
internal object PaperAntiXray {
    private const val KEY = "anticheat.anti-xray.enabled"

    fun enabled(world: World, logger: Logger): Boolean {
        try {
            return liveSetting(world)
        } catch (e: ReflectiveOperationException) {
            logger.warning("Cannot read live Paper anti-xray settings for ${world.name} (${e.message}). Checking YAML files.")
        }
        return fileSetting(File(world.worldFolder, "paper-world.yml"), File("config/paper-world-defaults.yml"))
    }

    // Read the merged configuration, including custom config directories and dimension overrides.
    internal fun liveSetting(world: Any): Boolean {
        val handle = world.javaClass.getMethod("getHandle").invoke(world)
        val config = handle.javaClass.getMethod("paperConfig").invoke(handle)
        val anticheat = config.javaClass.getField("anticheat").get(config)
        val antiXray = anticheat.javaClass.getField("antiXray").get(anticheat)
        return antiXray.javaClass.getField("enabled").getBoolean(antiXray)
    }

    internal fun fileSetting(override: File, defaults: File): Boolean {
        for (file in listOf(override, defaults)) {
            if (!file.exists()) continue
            val yaml = YamlConfiguration().apply { load(file) }
            if (yaml.isBoolean(KEY)) return yaml.getBoolean(KEY)
        }
        return false
    }
}
