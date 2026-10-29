package org.endera.occlude.world

import org.endera.occlude.block.BlockMatcher
import org.endera.occlude.block.BlockStates
import org.endera.occlude.config.ConfigStore
import org.endera.occlude.config.WorldConfig
import java.util.concurrent.ConcurrentHashMap
import java.util.logging.Logger

/** Compiled profiles of all loaded worlds, keyed by [WorldInfo.id]. */
class ProfileRegistry(states: BlockStates, private val store: ConfigStore, logger: Logger) {
    private val matcher = BlockMatcher(states, logger)
    private val profiles = ConcurrentHashMap<String, WorldProfile>()

    @Volatile
    var salt = 0L

    operator fun get(id: String): WorldProfile? = profiles[id]

    fun load(world: WorldInfo): WorldProfile =
        WorldProfile.compile(world, store.loadWorld(world), matcher, salt).also { profiles[world.id] = it }

    fun unload(id: String) = profiles.remove(id)

    /** Saves an edited config, e.g. from the menu, and recompiles its profile. */
    fun update(world: WorldInfo, config: WorldConfig): WorldProfile {
        store.saveWorld(world, config)
        return WorldProfile.compile(world, config, matcher, salt).also { profiles[world.id] = it }
    }
}
