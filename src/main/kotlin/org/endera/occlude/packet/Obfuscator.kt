package org.endera.occlude.packet

import com.github.retrooper.packetevents.protocol.nbt.NBTCompound
import com.github.retrooper.packetevents.protocol.world.chunk.Column
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18
import com.github.retrooper.packetevents.protocol.world.chunk.palette.GlobalPalette
import org.endera.occlude.block.BlockRegistry
import org.endera.occlude.trace.OcclusionSource
import org.endera.occlude.trace.Raytracer
import org.endera.occlude.view.ChunkView
import org.endera.occlude.view.HiddenBlocks
import org.endera.occlude.view.HiddenBlocks.Companion.EXPOSED
import org.endera.occlude.view.HiddenBlocks.Companion.GONE
import org.endera.occlude.view.HiddenBlocks.Companion.REVEALED
import org.endera.occlude.view.HiddenBlocksBuilder
import org.endera.occlude.view.PlayerView
import org.endera.occlude.world.FakeOres
import org.endera.occlude.world.Kind
import org.endera.occlude.world.WorldProfile
import java.util.BitSet

/**
 * Keeps each client's copy of the world in line with what it may see. Everything here runs
 * on the player's netty thread, the only writer of their [PlayerView] chunk state.
 */
class Obfuscator(private val registry: BlockRegistry) {

    /**
     * Rewrites a chunk packet and records what it hid. Returns the column to send, or null when untouched.
     * Fake ores this chunk settles on the borders of its loaded neighbours are queued into [batch].
     */
    fun onChunk(view: PlayerView, profile: WorldProfile, column: Column, batch: BlockBatch): Column? {
        val sections = column.chunks
        val chunk = ChunkView(column.x, column.z, profile.minY, sections.size)
        val builder = HiddenBlocksBuilder()
        val used = BitSet()
        val edits = Edits()
        val hides = profile.oresEnabled || profile.tilesEnabled

        for (s in sections.indices) {
            val section = sections[s] as? Chunk_v1_18 ?: continue
            val data = section.chunkData
            val palette = data.palette
            val baseY = profile.minY + s * 16

            // Resolve the palette once; a global palette stores state ids directly.
            val states = if (palette is GlobalPalette) null else IntArray(palette.size()) { palette.idToState(it) }
            var mayHide = hides && states == null
            if (states != null) {
                val firstOccludes = registry.isOccluding(states[0])
                var mixed = false
                for (state in states) {
                    if (registry.isOccluding(state) != firstOccludes) mixed = true
                    if (hides && profile.mayHide(state, baseY, baseY + 15)) mayHide = true
                }
                if (!mixed && !mayHide) {
                    chunk.setSection(s, if (firstOccludes) ChunkView.FULL else null)
                    continue
                }
            }

            val occluding = registry.occluding
            val storage = data.storage
            val bits = LongArray(64)
            for (i in 0 until 4096) {
                val raw = storage?.get(i) ?: 0
                val state = states?.get(raw) ?: raw
                if (state < occluding.size && occluding[state]) bits[i ushr 6] = bits[i ushr 6] or (1L shl i)
                if (!mayHide) continue
                val y = baseY + (i shr 8)
                val kind = profile.kindOf(state, y)
                if (kind == Kind.NONE) continue
                val local = (s shl 12) or i
                builder.add(local, state, kind)
                used.set(local)
                edits.add(s, i, profile.hiddenState(kind, y, state))
            }
            chunk.setSection(s, bits)
        }

        if (profile.fakesEnabled && !view.bypass) {
            FakeOres.generate(profile.seed, column.x, column.z, profile.veins) { lx, y, lz, vein ->
                val s = (y - profile.minY) shr 4
                val section = sections.getOrNull(s) ?: return@generate
                val local = chunk.local(lx, y, lz)
                if (used.get(local)) return@generate
                val real = section.getBlockId(lx, y and 15, lz)
                val fake = vein.fakeByHost.getOrElse(real) { -1 }
                if (fake < 0) return@generate
                if (!chunk.isOccluding(lx, y - 1, lz) || !chunk.isOccluding(lx, y + 1, lz)) return@generate
                val west = occludes(view, chunk, lx - 1, y, lz)
                val east = occludes(view, chunk, lx + 1, y, lz)
                val north = occludes(view, chunk, lx, y, lz - 1)
                val south = occludes(view, chunk, lx, y, lz + 1)
                if (west == false || east == false || north == false || south == false) return@generate
                builder.add(local, real, Kind.FAKE)
                used.set(local)
                if (west == null || east == null || north == null || south == null) chunk.borderFakes[local] = fake
                else edits.add(s, local and 4095, fake)
            }
        }

        val hidden = builder.build()
        chunk.hidden = hidden
        // Held back border fakes count as revealed: the client still has the real block.
        for (local in chunk.borderFakes.keys) hidden.set(hidden.indexOf(local), REVEALED, true)
        view.chunks[ChunkView.key(chunk.x, chunk.z)] = chunk
        view.dirty = true
        view.withOcclusion { occlusion ->
            for (i in 0 until hidden.size) {
                if (view.bypass) hidden.set(i, REVEALED, true)
                if (hidden.kind[i] != Kind.FAKE) hidden.set(i, EXPOSED, isExposed(occlusion, chunk, hidden.pos[i]))
            }
            refreshBorders(view, chunk, occlusion)
            placeBorderFakes(view, chunk, occlusion, batch)
        }
        if (hidden.size == 0) return null
        val filtered = stripHiddenTiles(column, chunk, strip = !view.bypass)
        if (view.bypass) return null

        edits.forEach { s, index, state -> sections[s].set(index and 15, (index shr 8) and 15, (index shr 4) and 15, state) }
        return filtered
    }

    /** Cache tile data even during bypass, since a later hide/reveal destroys the client's copy. */
    private fun stripHiddenTiles(column: Column, chunk: ChunkView, strip: Boolean): Column {
        val hidden = chunk.hidden
        val kept = column.tileEntities.filter { tile ->
            val local = chunk.local(tile.x, tile.y, tile.z)
            val index = hidden.indexOf(local)
            val hide = index >= 0 && hidden.kind[index] == Kind.TILE
            if (hide) chunk.tiles[local] = tile
            !hide || !strip
        }
        if (kept.size == column.tileEntities.size) return column
        val heightmaps = column.heightmaps
        return if (heightmaps != null) {
            Column(column.x, column.z, column.isFullChunk, column.chunks, kept.toTypedArray(), heightmaps)
        } else {
            Column(column.x, column.z, column.isFullChunk, column.chunks, kept.toTypedArray(), column.heightMaps)
        }
    }

    /** Border blocks of loaded neighbours may have become exposed now that this chunk is known. */
    private fun refreshBorders(view: PlayerView, chunk: ChunkView, occlusion: OcclusionSource) {
        for ((dx, dz) in NEIGHBOURS) {
            val neighbour = view.chunk(chunk.x + dx, chunk.z + dz) ?: continue
            val hidden = neighbour.hidden
            for (i in 0 until hidden.size) {
                if (hidden.kind[i] == Kind.FAKE) continue
                val local = hidden.pos[i]
                val lx = local and 15
                val lz = (local shr 4) and 15
                val touches = dx == 1 && lx == 0 || dx == -1 && lx == 15 || dz == 1 && lz == 0 || dz == -1 && lz == 15
                if (touches) hidden.set(i, EXPOSED, isExposed(occlusion, neighbour, local))
            }
        }
    }

    /** Occlusion next to a block of a chunk still being built, null when it lies in a neighbour the client doesn't have yet. */
    private fun occludes(view: PlayerView, chunk: ChunkView, lx: Int, y: Int, lz: Int): Boolean? {
        if (lx in 0..15 && lz in 0..15) return chunk.isOccluding(lx, y, lz)
        return view.chunk(chunk.x + (lx shr 4), chunk.z + (lz shr 4))?.isOccluding(lx and 15, y, lz and 15)
    }

    /** Settles the held back border fakes of loaded neighbours whose surroundings are complete now that this chunk is known. */
    private fun placeBorderFakes(view: PlayerView, chunk: ChunkView, occlusion: OcclusionSource, batch: BlockBatch) {
        for ((dx, dz) in NEIGHBOURS) {
            val neighbour = view.chunk(chunk.x + dx, chunk.z + dz) ?: continue
            if (neighbour.borderFakes.isEmpty()) continue
            val west = view.chunk(neighbour.x - 1, neighbour.z) != null
            val east = view.chunk(neighbour.x + 1, neighbour.z) != null
            val north = view.chunk(neighbour.x, neighbour.z - 1) != null
            val south = view.chunk(neighbour.x, neighbour.z + 1) != null
            val hidden = neighbour.hidden
            val pending = neighbour.borderFakes.entries.iterator()
            while (pending.hasNext()) {
                val (local, fake) = pending.next()
                val lx = local and 15
                val lz = (local shr 4) and 15
                if (lx == 0 && !west || lx == 15 && !east || lz == 0 && !north || lz == 15 && !south) continue
                pending.remove()
                val i = hidden.indexOf(local)
                if (i < 0 || hidden.kind[i] != Kind.FAKE || hidden.has(i, GONE) || !hidden.has(i, REVEALED)) continue
                if (view.bypass || isExposed(occlusion, neighbour, local)) {
                    hidden.set(i, GONE, true)
                    continue
                }
                hidden.set(i, REVEALED, false)
                batch.block((neighbour.x shl 4) + lx, neighbour.minY + (local shr 8), (neighbour.z shl 4) + lz, fake)
            }
        }
    }

    /**
     * Handles the block changes of one packet about to reach the client. Each state in [changes]
     * is rewritten to what the client should get, and follow-up changes for nearby hidden blocks
     * are queued into [batch]. New hidden blocks are merged into their chunk in one go, then
     * checked against the occlusion of the whole packet.
     */
    fun onBlockChanges(view: PlayerView, profile: WorldProfile, changes: BlockChanges, batch: BlockBatch) {
        val count = changes.size
        // The chunk of each change that becomes a hidden block, null for all others.
        val pending = arrayOfNulls<ChunkView>(count)
        var additions: ArrayList<Pair<ChunkView, HiddenBlocksBuilder>>? = null

        for (i in 0 until count) {
            val x = changes.x[i]
            val y = changes.y[i]
            val z = changes.z[i]
            val state = changes.state[i]
            val chunk = view.chunk(x shr 4, z shr 4) ?: continue
            chunk.setOccluding(x and 15, y, z and 15, registry.isOccluding(state))
            val local = chunk.local(x and 15, y, z and 15)
            val hidden = chunk.hidden
            val index = hidden.indexOf(local)
            val kind = profile.kindOf(state, y)

            if (index >= 0 && !hidden.has(index, GONE)) {
                val previous = hidden.kind[index]
                if (previous != Kind.FAKE && previous == kind) {
                    hidden.real[index] = state
                    if (!hidden.has(index, REVEALED)) changes.state[i] = profile.hiddenState(kind, y, state)
                    continue
                }
                hidden.set(index, GONE, true)
                chunk.tiles.remove(local)
            }
            if (kind == Kind.NONE) continue

            if (index >= 0) {
                hidden.replace(index, state, kind)
            } else {
                val list = additions ?: ArrayList<Pair<ChunkView, HiddenBlocksBuilder>>(1).also { additions = it }
                val builder = list.firstOrNull { it.first === chunk }?.second
                    ?: HiddenBlocksBuilder().also { list += chunk to it }
                builder.add(local, state, kind)
            }
            pending[i] = chunk
        }
        additions?.forEach { (chunk, builder) -> chunk.hidden = chunk.hidden.merged(builder.build()) }

        view.withOcclusion { occlusion ->
            for (i in 0 until count) {
                val chunk = pending[i] ?: continue
                val x = changes.x[i]
                val y = changes.y[i]
                val z = changes.z[i]
                val hidden = chunk.hidden
                val index = hidden.indexOf(chunk.local(x and 15, y, z and 15))
                val exposed = isExposed(occlusion, chunk, hidden.pos[index])
                hidden.set(index, EXPOSED, exposed)
                if (view.bypass || exposed && canSee(view, profile, occlusion, x, y, z)) {
                    hidden.set(index, REVEALED, true)
                } else {
                    changes.state[i] = profile.hiddenState(hidden.kind[index], y, changes.state[i])
                }
            }

            for (i in 0 until count) {
                if (view.chunk(changes.x[i] shr 4, changes.z[i] shr 4) == null) continue
                updateAround(view, profile, changes.x[i], changes.y[i], changes.z[i], occlusion, batch)
                view.dirty = true
            }
        }
    }

    /** Drops fake ores near a change and re-checks the exposure of hidden blocks touching it. */
    private fun updateAround(
        view: PlayerView, profile: WorldProfile, x: Int, y: Int, z: Int,
        occlusion: OcclusionSource, batch: BlockBatch,
    ) {
        val radius = profile.updateRadius
        for (cx in ((x - radius) shr 4)..((x + radius) shr 4)) for (cz in ((z - radius) shr 4)..((z + radius) shr 4)) {
            val chunk = view.chunk(cx, cz) ?: continue
            val hidden = chunk.hidden
            val from = lowerBound(hidden.pos, (y - radius - chunk.minY).coerceAtLeast(0) shl 8)
            val to = lowerBound(hidden.pos, (y + radius + 1 - chunk.minY).coerceAtLeast(0) shl 8)
            for (i in from until to) {
                if (hidden.has(i, GONE)) continue
                val local = hidden.pos[i]
                val bx = (cx shl 4) + (local and 15)
                val by = chunk.minY + (local shr 8)
                val bz = (cz shl 4) + ((local shr 4) and 15)
                val dx = bx - x
                val dy = by - y
                val dz = bz - z
                if (dx !in -radius..radius || dz !in -radius..radius) continue
                if (dx == 0 && dy == 0 && dz == 0) continue

                if (hidden.kind[i] == Kind.FAKE) {
                    if (!hidden.has(i, REVEALED)) batch.block(bx, by, bz, hidden.real[i])
                    hidden.set(i, GONE, true)
                    continue
                }
                if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) != 1) continue
                val exposed = isExposed(occlusion, chunk, local)
                hidden.set(i, EXPOSED, exposed)
                if (exposed && !hidden.has(i, REVEALED) && canSee(view, profile, occlusion, bx, by, bz)) {
                    hidden.set(i, REVEALED, true)
                    reveal(batch, chunk, hidden, i, bx, by, bz)
                }
            }
        }
    }

    /** Remembers block entity data of hidden tiles. Returns true when the packet must be dropped. */
    fun onTileData(view: PlayerView, x: Int, y: Int, z: Int, type: Int, nbt: NBTCompound?): Boolean {
        val chunk = view.chunk(x shr 4, z shr 4) ?: return false
        val local = chunk.local(x and 15, y, z and 15)
        val hidden = chunk.hidden
        val index = hidden.indexOf(local)
        if (index < 0 || hidden.kind[index] != Kind.TILE || hidden.has(index, GONE)) return false
        chunk.tiles[local] = TileEntity((((x and 15) shl 4) or (z and 15)).toByte(), y.toShort(), type, nbt)
        return !hidden.has(index, REVEALED)
    }

    /** True when a block event (chest lid, note, piston) targets a tile the client can't see. */
    fun isHiddenTile(view: PlayerView, x: Int, y: Int, z: Int): Boolean {
        val chunk = view.chunk(x shr 4, z shr 4) ?: return false
        val hidden = chunk.hidden
        val index = hidden.indexOf(chunk.local(x and 15, y, z and 15))
        return index >= 0 && hidden.kind[index] == Kind.TILE && !hidden.has(index, GONE) && !hidden.has(index, REVEALED)
    }

    /**
     * Brings every hidden block in line with the bypass flag and the enabled features,
     * e.g. after /occlude toggle or a reload. Ray traced blocks start hidden again.
     */
    fun resync(view: PlayerView) {
        val profile = view.profile ?: return
        val batch = BlockBatch()
        for (chunk in view.chunks.values) {
            val hidden = chunk.hidden
            for (i in 0 until hidden.size) {
                if (hidden.has(i, GONE)) continue
                val kind = hidden.kind[i]
                val enabled = when (kind) {
                    Kind.ORE -> profile.oresEnabled
                    Kind.TILE -> profile.tilesEnabled
                    else -> profile.fakesEnabled
                }
                val showReal = view.bypass || !enabled
                if (showReal == hidden.has(i, REVEALED)) continue
                val local = hidden.pos[i]
                val x = (chunk.x shl 4) + (local and 15)
                val y = chunk.minY + (local shr 8)
                val z = (chunk.z shl 4) + ((local shr 4) and 15)
                hidden.set(i, REVEALED, showReal)
                // Fakes don't remember their ore, they come back with the next chunk send.
                if (kind == Kind.FAKE) hidden.set(i, GONE, true)
                if (showReal) reveal(batch, chunk, hidden, i, x, y, z)
                else batch.block(x, y, z, profile.hiddenState(kind, y, hidden.real[i]))
            }
        }
        view.dirty = true
        batch.send(view.user)
    }

    /** Applies trace results: [changes] holds local indices, negative when the block should hide. */
    fun applyVisibility(view: PlayerView, chunk: ChunkView, changes: IntArray, count: Int, batch: BlockBatch) {
        val profile = view.profile ?: return
        if (view.chunk(chunk.x, chunk.z) !== chunk || view.bypass) return
        val hidden = chunk.hidden
        for (n in 0 until count) {
            val visible = changes[n] >= 0
            val local = if (visible) changes[n] else changes[n].inv()
            val i = hidden.indexOf(local)
            if (i < 0 || hidden.has(i, GONE) || hidden.kind[i] == Kind.FAKE || hidden.has(i, REVEALED) == visible) continue
            if (hidden.kind[i] == Kind.ORE && !profile.oresEnabled || hidden.kind[i] == Kind.TILE && !profile.tilesEnabled) continue
            val x = (chunk.x shl 4) + (local and 15)
            val y = chunk.minY + (local shr 8)
            val z = (chunk.z shl 4) + ((local shr 4) and 15)
            hidden.set(i, REVEALED, visible)
            if (visible) reveal(batch, chunk, hidden, i, x, y, z)
            else batch.block(x, y, z, profile.hiddenState(hidden.kind[i], y, hidden.real[i]))
        }
    }

    private fun reveal(batch: BlockBatch, chunk: ChunkView, hidden: HiddenBlocks, i: Int, x: Int, y: Int, z: Int) {
        batch.block(x, y, z, hidden.real[i])
        if (hidden.kind[i] == Kind.TILE) chunk.tiles[hidden.pos[i]]?.let { batch.tile(x, y, z, it) }
    }

    private fun canSee(view: PlayerView, profile: WorldProfile, occlusion: OcclusionSource, x: Int, y: Int, z: Int): Boolean {
        val eye = view.eye?.takeIf { it.worldName == profile.worldName } ?: return false
        val dx = x + 0.5 - eye.x
        val dy = y + 0.5 - eye.y
        val dz = z + 0.5 - eye.z
        val max = profile.traceDistance
        return dx * dx + dy * dy + dz * dz <= max * max && Raytracer.canSeeBlock(occlusion, eye.x, eye.y, eye.z, x, y, z)
    }

    private fun isExposed(occlusion: OcclusionSource, chunk: ChunkView, local: Int): Boolean {
        val x = (chunk.x shl 4) + (local and 15)
        val y = chunk.minY + (local shr 8)
        val z = (chunk.z shl 4) + ((local shr 4) and 15)
        return !occlusion.isOccluding(x - 1, y, z) || !occlusion.isOccluding(x + 1, y, z) ||
            !occlusion.isOccluding(x, y - 1, z) || !occlusion.isOccluding(x, y + 1, z) ||
            !occlusion.isOccluding(x, y, z - 1) || !occlusion.isOccluding(x, y, z + 1)
    }

    private fun lowerBound(sorted: IntArray, value: Int): Int {
        var low = 0
        var high = sorted.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (sorted[mid] < value) low = mid + 1 else high = mid
        }
        return low
    }

    /** Pending block writes into a chunk packet, applied after scanning so palettes stay stable. */
    private class Edits {
        private var packed = LongArray(64)
        private var count = 0

        fun add(section: Int, index: Int, state: Int) {
            if (count == packed.size) packed = packed.copyOf(count * 2)
            packed[count++] = (section.toLong() shl 44) or (index.toLong() shl 32) or (state.toLong() and 0xFFFFFFFFL)
        }

        inline fun forEach(action: (section: Int, index: Int, state: Int) -> Unit) {
            for (n in 0 until count) {
                val value = packed[n]
                action((value ushr 44).toInt(), ((value ushr 32) and 4095).toInt(), value.toInt())
            }
        }
    }

    private companion object {
        val NEIGHBOURS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    }
}
