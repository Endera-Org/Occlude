package org.endera.rayedantixray

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListenerCommon
import com.github.retrooper.packetevents.event.PacketListenerPriority
import org.endera.rayedantixray.block.BlockRegistry
import org.endera.rayedantixray.block.CustomBlocks
import org.endera.rayedantixray.command.registerCommands
import org.endera.rayedantixray.config.ConfigStore
import org.endera.rayedantixray.config.PluginConfig
import org.endera.rayedantixray.entity.EntityCuller
import org.endera.rayedantixray.menu.MenuListener
import org.endera.rayedantixray.packet.Obfuscator
import org.endera.rayedantixray.packet.PacketHandler
import org.endera.rayedantixray.trace.BlockTracer
import org.endera.rayedantixray.view.Eye
import org.endera.rayedantixray.view.ViewRegistry
import org.endera.rayedantixray.world.ProfileRegistry
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.world.WorldLoadEvent
import org.bukkit.event.world.WorldUnloadEvent
import org.bukkit.plugin.java.JavaPlugin
import org.endera.enderalib.utils.PluginException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class RayedAntiXray : JavaPlugin(), Listener {
    lateinit var settings: PluginConfig
        private set
    lateinit var profiles: ProfileRegistry
        private set
    val views = ViewRegistry()

    private lateinit var store: ConfigStore
    private lateinit var obfuscator: Obfuscator
    private lateinit var pool: ExecutorService
    private lateinit var tracer: BlockTracer
    private lateinit var culler: EntityCuller
    private var packetListener: PacketListenerCommon? = null

    override fun onEnable() {
        store = ConfigStore(dataFolder, logger)
        settings = try {
            store.loadPlugin()
        } catch (e: PluginException) {
            logger.severe("Critical error loading configuration: ${e.message}")
            server.pluginManager.disablePlugin(this)
            return
        }

        val registry = BlockRegistry.build()
        profiles = ProfileRegistry(registry, store, logger).apply {
            salt = settings.fakeOreSalt
            loadAll()
        }
        obfuscator = Obfuscator(registry)
        val threads = settings.threads.takeIf { it > 0 } ?: (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
        pool = tracePool(threads)
        tracer = BlockTracer(pool, obfuscator, logger)
        culler = EntityCuller(this, pool, views)
        packetListener = PacketEvents.getAPI().eventManager
            .registerListener(PacketHandler(views, profiles, obfuscator), PacketListenerPriority.NORMAL)

        server.pluginManager.registerEvents(this, this)
        server.pluginManager.registerEvents(culler, this)
        server.pluginManager.registerEvents(MenuListener, this)
        CustomBlocks.listenForLoads(this) {
            profiles.loadAll()
            refreshViews()
        }
        registerCommands(this)
        server.onlinePlayers.forEach(::startTicking)
        logger.info("Tracing on $threads threads over ${registry.size} block states")
    }

    override fun onDisable() {
        packetListener?.let(PacketEvents.getAPI().eventManager::unregisterListener)
        if (::pool.isInitialized) pool.shutdownNow()
    }

    fun reload() {
        settings = store.loadPlugin()
        profiles.salt = settings.fakeOreSalt
        profiles.loadAll()
        refreshViews()
    }

    /** Points every player at their world's current profile and fixes up what they were sent. */
    fun refreshViews() {
        for (view in views.all()) {
            view.profile = view.profile?.let { profiles[it.worldName] }
            view.runInLoop { obfuscator.resync(view) }
        }
    }

    /** Flips the personal x-ray bypass. Returns the new state, or null when the player isn't tracked. */
    fun toggleBypass(player: Player): Boolean? {
        val view = views[player.uniqueId] ?: return null
        view.bypass = !view.bypass
        view.runInLoop { obfuscator.resync(view) }
        return view.bypass
    }

    @EventHandler
    fun onJoin(event: PlayerJoinEvent) = startTicking(event.player)

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        views.remove(event.player.uniqueId)
    }

    @EventHandler
    fun onWorldLoad(event: WorldLoadEvent) {
        profiles.load(event.world)
    }

    @EventHandler
    fun onWorldUnload(event: WorldUnloadEvent) {
        profiles.unload(event.world)
    }

    /** Snapshots the eye position and drives both tracers from the player's own thread. */
    private fun startTicking(player: Player) {
        player.scheduler.runAtFixedRate(this, {
            val view = views[player.uniqueId] ?: return@runAtFixedRate
            val location = player.eyeLocation
            val eye = Eye(location.x, location.y, location.z, player.world.name)
            view.eye = eye
            view.ticks++
            if (view.ticks % settings.traceInterval.coerceAtLeast(1) == 0L) tracer.tick(view, eye)
            culler.tick(player, view, eye)
        }, null, 1L, 1L)
    }

    private fun tracePool(threads: Int): ExecutorService {
        val counter = AtomicInteger()
        return Executors.newFixedThreadPool(threads) { task ->
            Thread(task, "RayedAntiXray-trace-${counter.incrementAndGet()}").apply { isDaemon = true }
        }
    }
}
