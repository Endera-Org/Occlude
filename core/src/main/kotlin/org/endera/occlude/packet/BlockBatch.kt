package org.endera.occlude.packet

/**
 * Block changes for one player, collected while a packet or trace result is handled and sent
 * in one go. Sends bypass our own packet listener so they aren't treated as world updates.
 */
interface BlockBatch<T> {
    val isEmpty: Boolean

    fun block(x: Int, y: Int, z: Int, state: Int)

    /** Block entity data to restore after the block itself is revealed. */
    fun tile(x: Int, y: Int, z: Int, tile: T)

    fun send()
}
