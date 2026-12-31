package org.endera.occlude

import org.endera.occlude.packet.BlockBatch
import org.endera.occlude.packet.ChunkData
import org.endera.occlude.packet.SectionData
import org.endera.occlude.view.PlayerView
import java.util.UUID

/** Sends recorded by [TestView]: block changes as x, y, z, state and tiles as x, y, z, data. */
class Sent {
    val blocks = mutableListOf<List<Int>>()
    val tiles = mutableListOf<Pair<List<Int>, String>>()
}

class TestBatch(private val sent: Sent) : BlockBatch<String> {
    private val blocks = mutableListOf<List<Int>>()
    private val tiles = mutableListOf<Pair<List<Int>, String>>()

    override val isEmpty get() = blocks.isEmpty() && tiles.isEmpty()
    override fun block(x: Int, y: Int, z: Int, state: Int) { blocks += listOf(x, y, z, state) }
    override fun tile(x: Int, y: Int, z: Int, tile: String) { tiles += listOf(x, y, z) to tile }

    override fun send() {
        sent.blocks += blocks
        sent.tiles += tiles
        blocks.clear()
        tiles.clear()
    }
}

/** A view whose tiles are plain strings and whose netty loop is the calling thread. */
class TestView(private val dispatch: (Runnable) -> Unit = Runnable::run) : PlayerView<String>(UUID.randomUUID()) {
    val sent = Sent()
    override fun runInLoop(task: Runnable) = dispatch(task)
    override fun batch() = TestBatch(sent)
}

class TestSection(val states: IntArray = IntArray(4096)) : SectionData {
    override fun palette() = states.distinct().toIntArray()
    override fun get(index: Int) = states[index]
    override fun set(index: Int, state: Int) { states[index] = state }

    fun at(x: Int, y: Int, z: Int) = states[(y shl 8) or (z shl 4) or x]
}

/** One chunk packet. Tiles are keyed by `y shl 8 or z shl 4 or x` with y relative to the bottom of the world at 0. */
class TestChunk(
    override val x: Int,
    override val z: Int,
    val sections: List<TestSection>,
    tiles: Map<Int, String> = emptyMap(),
) : ChunkData<String> {
    val tiles = tiles.toList().toMutableList()

    override val sectionCount get() = sections.size
    override fun section(index: Int) = sections[index]
    override val tileCount get() = tiles.size
    override fun tileX(index: Int) = tiles[index].first and 15
    override fun tileY(index: Int) = tiles[index].first shr 8
    override fun tileZ(index: Int) = (tiles[index].first shr 4) and 15
    override fun tile(index: Int) = tiles[index].second

    override fun removeTiles(remove: BooleanArray) {
        val kept = tiles.filterIndexed { i, _ -> !remove[i] }
        tiles.clear()
        tiles += kept
    }
}
