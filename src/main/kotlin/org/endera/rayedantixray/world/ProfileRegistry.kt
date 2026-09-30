package org.endera.rayedantixray.world

import org.endera.rayedantixray.block.BlockMatcher
import org.endera.rayedantixray.block.BlockRegistry
import org.endera.rayedantixray.config.ConfigStore
import org.endera.rayedantixray.config.WorldConfig
import org.bukkit.Bukkit
import org.bukkit.NamespacedKey
import org.bukkit.World
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/** Compiled profiles of all loaded worlds, looked up by name or by the dimension key in packets. */
class ProfileRegistry(registry: BlockRegistry, private val store: ConfigStore, logger: Logger) {
    private val matcher = BlockMatcher(registry, logger)
    private val profiles = ConcurrentHashMap<String, WorldProfile>()

    @Volatile
    var salt = 0L

    operator fun get(worldName: String): WorldProfile? = profiles[worldName]

    /** Resolves a dimension key such as `minecraft:overworld` from a join or respawn packet. */
    fun byKey(key: String?): WorldProfile? {
        val world = key?.let(NamespacedKey::fromString)?.let(Bukkit::getWorld) ?: return null
        return profiles[world.name]
    }

    fun load(world: World): WorldProfile =
        WorldProfile.compile(world, store.loadWorld(world), matcher, salt).also { profiles[world.name] = it }

    fun loadAll() = Bukkit.getWorlds().forEach(::load)

    fun unload(world: World) = profiles.remove(world.name)

    /** Saves an edited config, e.g. from the menu, and recompiles its profile. */
    fun update(world: World, config: WorldConfig): WorldProfile {
        store.saveWorld(world, config)
        return WorldProfile.compile(world, config, matcher, salt).also { profiles[world.name] = it }
    }
}
