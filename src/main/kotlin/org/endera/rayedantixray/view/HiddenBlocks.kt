package org.endera.rayedantixray.view

/**
 * Blocks of one chunk whose real state we keep from the client, sorted by local index.
 * Arrays are replaced wholesale when an entry is added, so readers on other threads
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

    /** A copy with one more entry; [local] must not be present yet. */
    fun plus(local: Int, realState: Int, kindOf: Byte): HiddenBlocks {
        val at = -(pos.binarySearch(local) + 1)
        fun IntArray.inserted(value: Int) = IntArray(size + 1) { i ->
            when {
                i < at -> this[i]
                i == at -> value
                else -> this[i - 1]
            }
        }
        fun ByteArray.inserted(value: Byte) = ByteArray(size + 1) { i ->
            when {
                i < at -> this[i]
                i == at -> value
                else -> this[i - 1]
            }
        }
        return HiddenBlocks(pos.inserted(local), real.inserted(realState), kind.inserted(kindOf), flags.inserted(0))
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
