package org.endera.occlude.config

import org.endera.enderalib.utils.configuration.ConfigurationManager
import org.endera.enderalib.utils.configuration.writeConfigWithComments
import org.endera.occlude.world.WorldInfo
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

    fun loadWorld(world: WorldInfo): WorldConfig {
        val loaded = ConfigurationManager(
            configFile = worldFile(world),
            dataFolder = worldsFolder,
            defaultConfig = defaultWorldConfig(world.dimension),
            serializer = WorldConfig.serializer(),
            logger = logger,
            clazz = WorldConfig::class,
        ).loadOrCreateConfig()
        val upgraded = upgradeDefaultFakeOres(loaded, world.dimension)
        if (upgraded !== loaded) {
            saveWorld(world, upgraded)
            logger.info("Updated stock fake ore presets for ${world.id}")
        }
        return upgraded
    }

    fun saveWorld(world: WorldInfo, config: WorldConfig) =
        writeConfigWithComments(worldFile(world), config, WorldConfig.serializer(), WorldConfig::class)

    private fun worldFile(world: WorldInfo) = File(worldsFolder, "${world.fileName}.yml")
}
