package org.endera.rayedantixray.view

import com.github.retrooper.packetevents.protocol.player.User
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class ViewRegistry {
    private val views = ConcurrentHashMap<UUID, PlayerView>()

    operator fun get(uuid: UUID): PlayerView? = views[uuid]

    fun getOrCreate(user: User): PlayerView = views.computeIfAbsent(user.uuid) { PlayerView(user) }

    fun remove(uuid: UUID) = views.remove(uuid)

    fun all(): Collection<PlayerView> = views.values
}
