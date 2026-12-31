package org.endera.occlude.mod

import io.netty.channel.Channel
import net.minecraft.network.Connection
import net.minecraft.resources.ResourceKey
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.Level
import org.endera.occlude.config.ConfigStore
import org.endera.occlude.config.PluginConfig
import org.endera.occlude.mixin.ConnectionAccessor
import org.endera.occlude.packet.Obfuscator
import org.endera.occlude.trace.BlockTracer
import org.endera.occlude.view.Eye
import org.endera.occlude.world.Dimension
import org.endera.occlude.world.ProfileRegistry
import org.endera.occlude.world.WorldInfo
import org.endera.occlude.world.WorldProfile
import org.slf4j.LoggerFactory
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Handler
import java.util.logging.LogRecord
import java.util.logging.Logger

/**
 * The mod side of Occlude, shared by Fabric and NeoForge. The loader glue calls [start] once
 * the server has its levels, [tick] at the end of every server tick and [stop] on shutdown;
 * mixins call into it from the network and entity tracking code.
 */
class OccludeMod(val server: MinecraftServer, configDir: Path) {
    val logger: Logger = slf4jLogger("Occlude")
    val views = ConcurrentHashMap<UUID, ModView>()

    private val store = ConfigStore(configDir.toFile(), logger)
    var settings: PluginConfig = store.loadPlugin()
        private set
    private val blocks = ModBlocks()
    val profiles = ProfileRegistry(blocks, store, logger).apply { salt = settings.fakeOreSalt }
    val obfuscator = Obfuscator<ModTile>(blocks.occluding, blocks::blockId)
    private val pool: ExecutorService
    private val tracer: BlockTracer<ModTile>
    val culler: ModEntityCuller

    init {
        val threads = settings.threads.takeIf { it > 0 } ?: (Runtime.getRuntime().availableProcessors() / 2).coerceAtLeast(1)
        pool = tracePool(threads)
        tracer = BlockTracer(pool, obfuscator, logger)
        culler = ModEntityCuller(this, pool)
        server.allLevels.forEach(::load)
        logger.info("Tracing on $threads threads over ${blocks.size} block states")
    }

    fun stop() {
        pool.shutdownNow()
        for (view in views.values) view.runInLoop {
            view.context?.let { if (!it.isRemoved) it.pipeline().remove(it.handler()) }
        }
        views.clear()
    }

    private fun load(level: ServerLevel) = profiles.load(level.info())

    /** Dimensions added after startup get their profile the first time someone asks for it. */
    fun profile(dimension: ResourceKey<Level>): WorldProfile? =
        profiles[dimension.id()] ?: server.getLevel(dimension)?.let(::load)

    /** Starts watching a connection before the login packet goes out, so the first chunks are already ours. */
    fun connect(connection: Connection, player: ServerPlayer) {
        val channel: Channel = (connection as ConnectionAccessor).occludeChannel() ?: return
        val view = ModView(player.uuid, channel)
        views[player.uuid] = view
        // Pipeline edits are thread safe and take effect before the login packet's queued write.
        val pipeline = channel.pipeline()
        if (pipeline.get(HANDLER) != null) pipeline.remove(HANDLER)
        pipeline.addBefore("packet_handler", HANDLER, PacketInterceptor(this, view))
    }

    fun tick() {
        val interval = settings.traceInterval.coerceAtLeast(1)
        for (player in server.playerList.players) {
            val view = views[player.uuid] ?: continue
            val eye = Eye(player.x, player.eyeY, player.z, player.level().dimension().id())
            view.eye = eye
            view.ticks++
            if (view.ticks % interval == 0L) tracer.tick(view, eye)
            culler.tick(player, view, eye)
        }
    }

    fun reload() {
        settings = store.loadPlugin()
        profiles.salt = settings.fakeOreSalt
        server.allLevels.forEach(::load)
        refreshViews()
    }

    /** Points every player at their world's current profile and fixes up what they were sent. */
    private fun refreshViews() {
        for (view in views.values) {
            server.playerList.getPlayer(view.uuid)?.let { culler.refreshPolicy(it, view) }
            // On the netty thread, where dimension changes reset the profile, so this can't undo one.
            view.runInLoop {
                view.profile = view.profile?.let { profiles[it.worldName] }
                obfuscator.resync(view)
            }
        }
    }

    /** Flips the personal x-ray bypass. Returns the new state, or null when the player isn't tracked. */
    fun toggleBypass(player: ServerPlayer): Boolean? {
        val view = views[player.uuid] ?: return null
        view.bypass = !view.bypass
        culler.refreshPolicy(player, view)
        view.runInLoop { obfuscator.resync(view) }
        return view.bypass
    }

    private fun ServerLevel.info() = WorldInfo(
        id = dimension().id(),
        dimension = when (dimension()) {
            Level.NETHER -> Dimension.NETHER
            Level.END -> Dimension.END
            else -> Dimension.OVERWORLD
        },
        minY = bottomY,
        maxY = bottomY + height,
        seed = seed,
    )

    private fun tracePool(threads: Int): ExecutorService {
        val counter = AtomicInteger()
        return Executors.newFixedThreadPool(threads) { task ->
            Thread(task, "Occlude-trace-${counter.incrementAndGet()}").apply { isDaemon = true }
        }
    }

    companion object {
        const val HANDLER = "occlude"

        /** The running instance, null while no server is up. Mixins read it on every call. */
        @JvmStatic
        @Volatile
        var instance: OccludeMod? = null

        /** EnderaLib's config loader logs through java.util.logging; route it into the loader's log. */
        private fun slf4jLogger(name: String): Logger {
            val target = LoggerFactory.getLogger(name)
            return Logger.getLogger("org.endera.occlude.$name").apply {
                useParentHandlers = false
                handlers.forEach(::removeHandler)
                addHandler(object : Handler() {
                    override fun publish(record: LogRecord) {
                        val message = record.message
                        when {
                            record.level.intValue() >= java.util.logging.Level.SEVERE.intValue() -> target.error(message, record.thrown)
                            record.level.intValue() >= java.util.logging.Level.WARNING.intValue() -> target.warn(message, record.thrown)
                            else -> target.info(message, record.thrown)
                        }
                    }

                    override fun flush() = Unit
                    override fun close() = Unit
                })
            }
        }
    }
}
