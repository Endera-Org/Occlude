package org.endera.occlude.menu

import org.endera.occlude.Occlude
import org.endera.occlude.config.WorldConfig
import org.endera.occlude.world.info
import org.bukkit.Bukkit
import org.bukkit.Material
import org.bukkit.World
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.inventory.ClickType
import org.bukkit.event.inventory.InventoryClickEvent
import org.bukkit.event.inventory.InventoryDragEvent
import org.bukkit.inventory.Inventory
import org.bukkit.inventory.InventoryHolder
import org.endera.enderalib.adventure.stringToComponent
import org.endera.enderalib.utils.menu.createMenuItem

/** Per-world settings menu. Every click saves the world file and applies it right away. */
class ConfigMenu(private val plugin: Occlude, private val world: World) : InventoryHolder {
    private val inventory = Bukkit.createInventory(this, 27, "Occlude <gray>${world.name}".stringToComponent())

    private class Button(
        val material: Material,
        val name: String,
        val value: (WorldConfig) -> String,
        val hint: String,
        val change: (WorldConfig, ClickType) -> WorldConfig,
    )

    private val buttons = mapOf(
        10 to Button(Material.DIAMOND_ORE, "Ore hiding", { it.ores.enabled.label() }, TOGGLE) { c, _ ->
            c.copy(ores = c.ores.copy(enabled = !c.ores.enabled))
        },
        11 to Button(Material.SPYGLASS, "Trace distance", { "${it.ores.maxRaytraceDistance.toInt()}" }, STEP) { c, click ->
            c.copy(ores = c.ores.copy(maxRaytraceDistance = (c.ores.maxRaytraceDistance + click.step()).coerceIn(8.0, 256.0)))
        },
        12 to Button(Material.LADDER, "Max ore height", { "${it.ores.maxBlockHeight}" }, STEP) { c, click ->
            c.copy(ores = c.ores.copy(maxBlockHeight = (c.ores.maxBlockHeight + click.step()).coerceIn(world.minHeight, world.maxHeight)))
        },
        13 to Button(Material.DEEPSLATE_DIAMOND_ORE, "Fake ores", { it.fakeOres.enabled.label() }, TOGGLE) { c, _ ->
            c.copy(fakeOres = c.fakeOres.copy(enabled = !c.fakeOres.enabled))
        },
        14 to Button(Material.ZOMBIE_HEAD, "Entity culling", { it.entities.enabled.label() }, TOGGLE) { c, _ ->
            c.copy(entities = c.entities.copy(enabled = !c.entities.enabled))
        },
        15 to Button(Material.ENDER_EYE, "Entity distance", { "${it.entities.maxDistance.toInt()}" }, STEP) { c, click ->
            c.copy(entities = c.entities.copy(maxDistance = (c.entities.maxDistance + click.step()).coerceIn(8.0, 256.0)))
        },
        16 to Button(Material.CHEST, "Tile culling", { it.tiles.enabled.label() }, TOGGLE) { c, _ ->
            c.copy(tiles = c.tiles.copy(enabled = !c.tiles.enabled))
        },
    )

    override fun getInventory(): Inventory = inventory

    fun open(player: Player) {
        render()
        player.openInventory(inventory)
    }

    private fun render() {
        val config = plugin.profiles[world.name]?.config ?: return
        for ((slot, button) in buttons) {
            inventory.setItem(slot, createMenuItem(button.material, button.name, listOf(button.value(config), "<gray>${button.hint}")))
        }
        val worlds = Bukkit.getWorlds()
        if (worlds.size > 1) {
            inventory.setItem(WORLD_SLOT, createMenuItem(Material.COMPASS, "Next world", listOf("<gray>${world.name}")))
        }
    }

    fun click(player: Player, slot: Int, click: ClickType) {
        if (slot == WORLD_SLOT) {
            val worlds = Bukkit.getWorlds().filter { plugin.profiles[it.name] != null }
            if (worlds.size < 2) return
            ConfigMenu(plugin, worlds[(worlds.indexOf(world) + 1) % worlds.size]).open(player)
            return
        }
        val button = buttons[slot] ?: return
        val config = plugin.profiles[world.name]?.config ?: return
        plugin.profiles.update(world.info(), button.change(config, click))
        plugin.refreshViews()
        render()
    }

    private companion object {
        const val WORLD_SLOT = 22
        const val TOGGLE = "Click to toggle"
        const val STEP = "Left +8, right -8"

        fun Boolean.label() = if (this) "<green>Enabled" else "<red>Disabled"
        fun ClickType.step() = if (isRightClick) -8 else 8
    }
}

object MenuListener : Listener {
    @EventHandler
    fun onClick(event: InventoryClickEvent) {
        val menu = event.inventory.holder as? ConfigMenu ?: return
        event.isCancelled = true
        if (event.clickedInventory != event.view.topInventory) return
        menu.click(event.whoClicked as? Player ?: return, event.slot, event.click)
    }

    @EventHandler
    fun onDrag(event: InventoryDragEvent) {
        if (event.inventory.holder is ConfigMenu) event.isCancelled = true
    }
}
