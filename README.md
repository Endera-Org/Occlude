# RayedAntiXray

Ray traced anti-xray and anti-ESP for Paper and Folia 26.1+.

Paper's anti-xray only hides ores that are fully buried, so every ore touching a cave stays visible to x-ray. RayedAntiXray hides every configured block the player has no line of sight to and reveals it the moment it comes into view.

- **Ores**: hidden unless visible from the player's eye. Buried ores are never sent.
- **Fake ores**: deterministic veins inside solid rock that mislead x-ray users and vanish when someone mines near them.
- **Entity culling**: entities behind walls are removed from the client, so ESP and tracers see nothing. Players are only culled while sneaking, since name tags show through walls anyway. Tab list entries stay.
- **Tile culling**: chests, spawners, signs and other block entities are sent as air, along with their NBT, until visible.
- **Custom blocks**: ItemsAdder and Nexo ids, or any exact block state.

## Install

Requires [PacketEvents](https://github.com/retrooper/packetevents) 2.14+ and [EnderaLib](https://github.com/Endera-Org/EnderaLib) 1.6+. Disable Paper's own anti-xray in the worlds this plugin handles.

## Commands

| Command | Permission | |
|---|---|---|
| `/antixray` (`/rax`) | `rayedantixray.command` | Settings menu for the current world |
| `/antixray toggle` | `rayedantixray.command.toggle` | Personal x-ray bypass |
| `/antixray reload` | `rayedantixray.command.reload` | Reload all configs |

Config reloads and menu changes apply to chunks sent afterwards. Disabling a feature reveals what it had hidden right away.

## Config

`config.yml` holds the worker thread count, trace interval, fake ore salt and messages. Each world gets `worlds/<name>.yml`, created from overworld, nether or end defaults the first time the world loads.

Block lists take material names (`DIAMOND_ORE`), exact states (`minecraft:note_block[instrument=banjo,note=3]`), or custom ids (`itemsadder:myores:ruby_ore`, `nexo:ruby_ore`). Tile entries also cover variants, so `SIGN` matches `OAK_WALL_SIGN`.

## How it works

Each outgoing chunk packet is scanned on the player's netty thread. Configured blocks are swapped for their replacement, fake veins are placed where every neighbour is solid, and the player keeps a compact copy of which blocks occlude. Block change packets keep that copy current.

Every tick the player's eye position is snapshotted on their region thread. Worker threads then trace rays from the eye to each exposed face of every hidden block, and to the corners of each tracked entity's hitbox. Blocks that change visibility are sent back through the netty thread, and entities are hidden or shown with Paper's `hideEntity`. Tracing is skipped while the player stands still and nothing in their view changes.

## Development

```
./gradlew build
```

`e2e/` drives a real server and a mineflayer bot, and asserts what the client receives. Put `paper.jar` (Paper or Folia) plus the three plugin jars in a server folder, accept the EULA, set `online-mode=false` and `server-port=25599`, then:

```
cd e2e && npm install && node e2e.js /path/to/server 26.1
```
