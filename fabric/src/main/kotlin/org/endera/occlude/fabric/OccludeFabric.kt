package org.endera.occlude.fabric

import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents
import net.fabricmc.loader.api.FabricLoader
import org.endera.occlude.mod.OccludeMod
import org.endera.occlude.mod.registerCommands

class OccludeFabric : ModInitializer {
    override fun onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register { server ->
            OccludeMod.instance = OccludeMod(server, FabricLoader.getInstance().configDir.resolve("occlude"))
        }
        ServerLifecycleEvents.SERVER_STOPPING.register {
            OccludeMod.instance?.stop()
            OccludeMod.instance = null
        }
        ServerTickEvents.END_SERVER_TICK.register { OccludeMod.instance?.tick() }
        CommandRegistrationCallback.EVENT.register { dispatcher, _, _ -> registerCommands(dispatcher) { OccludeMod.instance } }
    }
}
