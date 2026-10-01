package org.endera.rayedantixray.packet

/** The block changes of one packet. [state] is rewritten in place to what the client should get. */
class BlockChanges(capacity: Int) {
    var size = 0
        private set
    val x = IntArray(capacity)
    val y = IntArray(capacity)
    val z = IntArray(capacity)
    val state = IntArray(capacity)

    fun add(x: Int, y: Int, z: Int, state: Int) {
        this.x[size] = x
        this.y[size] = y
        this.z[size] = z
        this.state[size] = state
        size++
    }
}
