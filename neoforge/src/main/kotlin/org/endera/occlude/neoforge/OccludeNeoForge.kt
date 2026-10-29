package org.endera.occlude.neoforge

import net.neoforged.bus.api.EventPriority
import net.neoforged.fml.common.Mod
import net.neoforged.fml.loading.FMLPaths
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.RegisterCommandsEvent
import net.neoforged.neoforge.event.server.ServerStartedEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.event.tick.ServerTickEvent
import org.endera.occlude.mod.OccludeMod
import org.endera.occlude.mod.registerCommands

@Mod("occlude")
class OccludeNeoForge {
    init {
        val bus = NeoForge.EVENT_BUS
        bus.addListener(EventPriority.NORMAL, false, ServerStartedEvent::class.java) { event ->
            OccludeMod.instance = OccludeMod(event.server, FMLPaths.CONFIGDIR.get().resolve("occlude"))
        }
        bus.addListener(EventPriority.NORMAL, false, ServerStoppingEvent::class.java) {
            OccludeMod.instance?.stop()
            OccludeMod.instance = null
        }
        bus.addListener(EventPriority.NORMAL, false, ServerTickEvent.Post::class.java) { OccludeMod.instance?.tick() }
        bus.addListener(EventPriority.NORMAL, false, RegisterCommandsEvent::class.java) { event ->
            registerCommands(event.dispatcher) { OccludeMod.instance }
        }
    }
}
