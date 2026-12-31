package org.endera.occlude

import com.github.retrooper.packetevents.PacketEvents
import com.github.retrooper.packetevents.event.PacketListenerCommon
import com.github.retrooper.packetevents.event.PacketListenerPriority
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import org.endera.occlude.block.PaperBlocks
import org.endera.occlude.block.CustomBlocks
import org.endera.occlude.command.registerCommands
import org.endera.occlude.config.ConfigStore
import org.endera.occlude.config.PluginConfig
import org.endera.occlude.entity.EntityCuller
import org.endera.occlude.menu.MenuListener
import org.endera.occlude.packet.Obfuscator
import org.endera.occlude.packet.PacketHandler
import org.endera.occlude.trace.BlockTracer
import org.endera.occlude.view.Eye
import org.endera.occlude.view.ViewRegistry
import org.endera.occlude.world.PaperAntiXray
import org.endera.occlude.world.ProfileRegistry
import org.endera.occlude.world.info
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerJoinEvent
import org.bukkit.event.world.WorldLoadEvent
import org.bukkit.event.world.WorldUnloadEvent
import org.bukkit.plugin.java.JavaPlugin
import org.endera.enderalib.utils.PluginException
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

class Occlude : JavaPlugin(), Listener {
    @Volatile lateinit var settings: PluginConfig
        private set
    lateinit var profiles: ProfileRegistry
        private set
    val views = ViewRegistry()

    private lateinit var store: ConfigStore
    private lateinit var obfuscator: Obfuscator<TileEntity>
    private lateinit var pool: ExecutorService
    private lateinit var tracer: BlockTracer<TileEntity>
    private lateinit var culler: EntityCuller
    private var packetListener: PacketListenerCommon? = null

    override fun onEnable() {
        if (server.worlds.any(::conflictsWithPaper)) {
            server.pluginManager.disablePlugin(this)
            return
        }
        store = ConfigStore(dataFolder, logger)
        settings = try {
            store.loadPlugin()
        } catch (e: PluginException) {
            logger.severe("Critical error loading configuration: ${e.message}")
            server.pluginManager.disablePlugin(this)
            return
        }

        val blocks = PaperBlocks.build()
        profiles = ProfileRegistry(blocks, store, logger).apply { salt = settings.fakeOreSalt }
        loadWorlds()
        obfuscator = Obfuscator(blocks.occluding, blocks::blockId)
        val threads = settings.threads.takeIf { it > 0 } ?: (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
        pool = tracePool(threads)
        tracer = BlockTracer(pool, obfuscator, logger)
        culler = EntityCuller(this, pool, views)
        packetListener = PacketEvents.getAPI().eventManager
            .registerListener(PacketHandler(views, profiles, obfuscator), PacketListenerPriority.HIGHEST)

        server.pluginManager.registerEvents(this, this)
        server.pluginManager.registerEvents(culler, this)
        server.pluginManager.registerEvents(MenuListener, this)
        CustomBlocks.listenForLoads(this) {
            loadWorlds()
            refreshViews()
        }
        registerCommands(this)
        server.onlinePlayers.forEach(::startTicking)
        logger.info("Tracing on $threads threads over ${blocks.size} block states")
    }

    override fun onDisable() {
        packetListener?.let(PacketEvents.getAPI().eventManager::unregisterListener)
        if (::pool.isInitialized) pool.shutdownNow()
        if (!::culler.isInitialized) return
        for (player in server.onlinePlayers) {
            val view = views[player.uniqueId] ?: continue
            view.bypass = true
            view.runInLoop { obfuscator.resync(view) }
            culler.restore(player, view)
        }
    }

    fun reload() {
        settings = store.loadPlugin()
        profiles.salt = settings.fakeOreSalt
        loadWorlds()
        refreshViews()
    }

    private fun loadWorlds() = server.worlds.forEach { profiles.load(it.info()) }

    /** Points every player at their world's current profile and fixes up what they were sent. */
    fun refreshViews() {
        for (view in views.all()) {
            // On the netty thread, where dimension changes reset the profile, so this can't undo one.
            view.runInLoop {
                view.profile = view.profile?.let { profiles[it.worldName] }
                obfuscator.resync(view)
            }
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

    private fun conflictsWithPaper(world: World): Boolean {
        try {
            if (!PaperAntiXray.enabled(world, logger)) return false
        } catch (e: Exception) {
            logger.severe("Cannot verify Paper anti-xray for '${world.name}': ${e.message}. Disabling Occlude.")
            return true
        }
        logger.severe(
            "Paper anti-xray is enabled in '${world.name}'. Disabling Occlude to prevent double masking. " +
                "Set anticheat.anti-xray.enabled to false in config/paper-world-defaults.yml or the world's " +
                "paper-world.yml, then restart the server.",
        )
        return true
    }

    @EventHandler
    fun onWorldLoad(event: WorldLoadEvent) {
        if (conflictsWithPaper(event.world)) {
            // A world can be added after startup. Never install a profile for it.
            server.globalRegionScheduler.execute(this) { server.pluginManager.disablePlugin(this) }
            return
        }
        profiles.load(event.world.info())
    }

    @EventHandler
    fun onWorldUnload(event: WorldUnloadEvent) {
        profiles.unload(event.world.name)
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
            Thread(task, "Occlude-trace-${counter.incrementAndGet()}").apply { isDaemon = true }
        }
    }
}
