package org.endera.rayedantixray.config

import org.bukkit.World
import org.endera.enderalib.utils.configuration.ConfigurationManager
import org.endera.enderalib.utils.configuration.writeConfigWithComments
import java.io.File
import java.util.logging.Logger

/** config.yml plus one file per world under worlds/, each created from defaults on first sight. */
class ConfigStore(private val dataFolder: File, private val logger: Logger) {
    private val worldsFolder = File(dataFolder, "worlds")

    fun loadPlugin(): PluginConfig = ConfigurationManager(
        configFile = File(dataFolder, "config.yml"),
        dataFolder = dataFolder,
        defaultConfig = PluginConfig(),
        serializer = PluginConfig.serializer(),
        logger = logger,
        clazz = PluginConfig::class,
    ).loadOrCreateConfig()

    fun loadWorld(world: World): WorldConfig {
        val loaded = ConfigurationManager(
            configFile = worldFile(world),
            dataFolder = worldsFolder,
            defaultConfig = defaultWorldConfig(world.environment),
            serializer = WorldConfig.serializer(),
            logger = logger,
            clazz = WorldConfig::class,
        ).loadOrCreateConfig()
        val upgraded = upgradeDefaultFakeOres(loaded, world.environment)
        if (upgraded !== loaded) {
            saveWorld(world, upgraded)
            logger.info("Updated stock fake ore presets for ${world.name}")
        }
        return upgraded
    }

    fun saveWorld(world: World, config: WorldConfig) =
        writeConfigWithComments(worldFile(world), config, WorldConfig.serializer(), WorldConfig::class)

    private fun worldFile(world: World) = File(worldsFolder, "${world.name}.yml")
}
