package org.endera.rayedantixray

import com.github.retrooper.packetevents.protocol.player.User
import org.bukkit.World
import org.bukkit.block.data.BlockData
import org.endera.rayedantixray.block.BlockRegistry
import org.endera.rayedantixray.config.defaultWorldConfig
import org.endera.rayedantixray.packet.Obfuscator
import org.endera.rayedantixray.trace.BlockTracer
import org.endera.rayedantixray.trace.OcclusionSource
import org.endera.rayedantixray.view.ChunkView
import org.endera.rayedantixray.view.Eye
import org.endera.rayedantixray.view.HiddenBlocks
import org.endera.rayedantixray.view.HiddenBlocksBuilder
import org.endera.rayedantixray.view.PlayerView
import org.endera.rayedantixray.world.Kind
import org.endera.rayedantixray.world.WorldProfile
import org.mockito.Mockito.mock
import java.util.concurrent.ExecutorService
import java.util.logging.Logger
import kotlin.test.Test
import kotlin.test.assertEquals

class BlockTracerTest {
    @Test
    fun `traces exposed blocks and hides revealed blocks that lose exposure or leave range`() {
        val profile = WorldProfile(
            "world", defaultWorldConfig(World.Environment.NORMAL), 0, 16, 0,
            booleanArrayOf(), booleanArrayOf(), IntArray(16), 0, emptyList(), emptySet(),
        )
        val view = PlayerView(mock(User::class.java)).apply { this.profile = profile }
        fun chunk(x: Int) = ChunkView(x, 0, 0, 1).apply {
            hidden = HiddenBlocksBuilder().apply {
                for (lx in 4..7) add(local(lx, 8, 4), 1, if (lx == 7) Kind.FAKE else Kind.ORE)
            }.build()
            view.chunks[ChunkView.key(x, 0)] = this
        }
        val near = chunk(0)
        near.hidden.set(0, HiddenBlocks.EXPOSED, true)
        near.hidden.set(1, HiddenBlocks.REVEALED, true)
        near.hidden.set(3, HiddenBlocks.EXPOSED, true)
        val distant = chunk(10)
        distant.hidden.set(0, HiddenBlocks.REVEALED, true)
        distant.hidden.set(2, HiddenBlocks.EXPOSED, true)
        val constructor = BlockRegistry::class.java.getDeclaredConstructor(Array<BlockData?>::class.java).apply { isAccessible = true }
        val obfuscator = Obfuscator(constructor.newInstance(arrayOfNulls<BlockData>(2)))
        val tracer = BlockTracer(mock(ExecutorService::class.java), obfuscator, Logger.getAnonymousLogger())
        val results = tracer.collect(view, profile, Eye(8.5, 8.5, 4.5, "world"), OcclusionSource { _, _, _ -> false })
        val changes = results.associate { it.chunk to it.changes.take(it.count).toSet() }

        assertEquals(setOf(near.local(4, 8, 4), near.local(5, 8, 4).inv()), changes[near])
        assertEquals(setOf(distant.local(4, 8, 4).inv()), changes[distant])

        // Once hidden, an out-of-range chunk with no revealed entries needs no work.
        distant.hidden.set(0, HiddenBlocks.REVEALED, false)
        val next = tracer.collect(view, profile, Eye(8.5, 8.5, 4.5, "world"), OcclusionSource { _, _, _ -> false })
        assertEquals(listOf(near), next.map { it.chunk })
    }
}
