package org.endera.rayedantixray.block

import com.nexomc.nexo.api.NexoBlocks
import com.nexomc.nexo.api.events.NexoItemsLoadedEvent
import dev.lone.itemsadder.api.CustomBlock
import dev.lone.itemsadder.api.Events.ItemsAdderLoadDataEvent
import org.bukkit.Bukkit
import org.bukkit.block.data.BlockData
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.plugin.Plugin

// Each hook lives in its own object so its plugin's classes only load when that plugin is installed.

private object ItemsAdderHook {
    fun blockData(id: String): BlockData? = CustomBlock.getBaseBlockData(id)

    fun listener(onLoad: () -> Unit) = object : Listener {
        @EventHandler
        fun on(event: ItemsAdderLoadDataEvent) = onLoad()
    }
}

private object NexoHook {
    fun blockData(id: String): BlockData? = NexoBlocks.blockData(id)

    fun listener(onLoad: () -> Unit) = object : Listener {
        @EventHandler
        fun on(event: NexoItemsLoadedEvent) = onLoad()
    }
}

/** The vanilla block state behind ItemsAdder and Nexo custom blocks. */
object CustomBlocks {
    private fun installed(name: String) = Bukkit.getPluginManager().isPluginEnabled(name)

    /** Resolves `itemsadder:namespace:id` or `nexo:id`, or null when unknown. */
    fun blockData(entry: String): BlockData? {
        val namespace = entry.substringBefore(':').lowercase()
        val id = entry.substringAfter(':')
        return when (namespace) {
            "itemsadder" -> if (installed("ItemsAdder")) ItemsAdderHook.blockData(id) else null
            "nexo" -> if (installed("Nexo")) NexoHook.blockData(id) else null
            else -> null
        }
    }

    fun isCustom(entry: String) = entry.substringBefore(':').lowercase() in setOf("itemsadder", "nexo")

    /** Calls [onLoad] whenever a custom block plugin finishes (re)loading its items. */
    fun listenForLoads(plugin: Plugin, onLoad: () -> Unit) {
        val pluginManager = plugin.server.pluginManager
        if (installed("ItemsAdder")) pluginManager.registerEvents(ItemsAdderHook.listener(onLoad), plugin)
        if (installed("Nexo")) pluginManager.registerEvents(NexoHook.listener(onLoad), plugin)
    }
}
