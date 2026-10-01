package org.endera.rayedantixray.view

/**
 * Blocks of one chunk whose real state we keep from the client, sorted by local index.
 * Arrays are replaced wholesale when entries are added, so readers on other threads
 * always see a consistent set. Only the owning player's netty thread writes.
 */
class HiddenBlocks(
    val pos: IntArray,
    val real: IntArray,
    val kind: ByteArray,
    val flags: ByteArray,
) {
    val size get() = pos.size

    fun indexOf(local: Int): Int = pos.binarySearch(local).let { if (it >= 0) it else -1 }

    fun has(index: Int, flag: Byte) = flags[index].toInt() and flag.toInt() != 0

    fun set(index: Int, flag: Byte, on: Boolean) {
        flags[index] = if (on) (flags[index].toInt() or flag.toInt()).toByte()
        else (flags[index].toInt() and flag.toInt().inv()).toByte()
    }

    /**
     * A copy with [added] merged in, one allocation however many entries arrive. Positions already
     * present keep their current entry. New entries start with no flags.
     */
    fun merged(added: HiddenBlocks): HiddenBlocks {
        if (added.size == 0) return this
        val total = size + added.size
        val newPos = IntArray(total)
        val newReal = IntArray(total)
        val newKind = ByteArray(total)
        val newFlags = ByteArray(total)
        var a = 0
        var b = 0
        var n = 0
        while (a < size || b < added.size) {
            val takeOld = b == added.size || a < size && pos[a] <= added.pos[b]
            if (takeOld) {
                if (b < added.size && pos[a] == added.pos[b]) b++
                newPos[n] = pos[a]; newReal[n] = real[a]; newKind[n] = kind[a]; newFlags[n] = flags[a]
                a++
            } else {
                if (n > 0 && newPos[n - 1] == added.pos[b]) { b++; continue }
                newPos[n] = added.pos[b]; newReal[n] = added.real[b]; newKind[n] = added.kind[b]
                b++
            }
            n++
        }
        return if (n == total) HiddenBlocks(newPos, newReal, newKind, newFlags)
        else HiddenBlocks(newPos.copyOf(n), newReal.copyOf(n), newKind.copyOf(n), newFlags.copyOf(n))
    }

    companion object {
        const val EXPOSED: Byte = 1
        /** The client currently holds the real state. */
        const val REVEALED: Byte = 2
        /** The block changed into something we don't hide; the entry is dead. */
        const val GONE: Byte = 4

        val EMPTY = HiddenBlocks(IntArray(0), IntArray(0), ByteArray(0), ByteArray(0))
    }
}

/** Collects entries in any order while a chunk packet is processed. */
class HiddenBlocksBuilder {
    private var packed = LongArray(64)
    private var count = 0

    fun add(local: Int, real: Int, kind: Byte) {
        if (count == packed.size) packed = packed.copyOf(count * 2)
        packed[count++] = (local.toLong() shl 32) or ((real.toLong() and 0xFFFFFF) shl 8) or (kind.toLong() and 0xFF)
    }

    fun build(): HiddenBlocks {
        if (count == 0) return HiddenBlocks.EMPTY
        val sorted = packed.copyOf(count).also { it.sort() }
        return HiddenBlocks(
            pos = IntArray(count) { (sorted[it] ushr 32).toInt() },
            real = IntArray(count) { ((sorted[it] ushr 8) and 0xFFFFFF).toInt() },
            kind = ByteArray(count) { (sorted[it] and 0xFF).toByte() },
            flags = ByteArray(count),
        )
    }
}
