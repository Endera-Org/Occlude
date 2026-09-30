package org.endera.rayedantixray.config

import kotlinx.serialization.Serializable
import org.endera.enderalib.utils.configuration.Comment
import kotlin.random.Random

@Serializable
data class PluginConfig(
    @Comment("Worker threads for ray tracing. 0 uses half of the available cores.")
    val threads: Int = 0,

    @Comment("Ticks between visibility checks for each player.")
    val traceInterval: Int = 1,

    @Comment("Secret mixed into fake ore placement so veins can't be predicted from the world seed.")
    val fakeOreSalt: Long = Random.nextLong(),

    val messages: Messages = Messages(),
)

@Serializable
data class Messages(
    val prefix: String = "<dark_aqua>AntiXray</dark_aqua> <dark_gray>»</dark_gray> ",
    val reloaded: String = "<white>Configuration reloaded. Changes apply to chunks sent from now on.",
    val bypassOn: String = "<white>X-ray bypass <green>enabled</green>.",
    val bypassOff: String = "<white>X-ray bypass <red>disabled</red>.",
    val playersOnly: String = "<red>Only players can use this.",
    val unknownWorld: String = "<red>This world is not handled by the anti-xray.",
)
