# Occlude

Ray traced anti-xray and anti-ESP for Paper, Folia, Fabric and NeoForge 1.21.1+, including 26.x.

Paper's anti-xray only hides ores that are fully buried, so every ore touching a cave stays visible to x-ray. Occlude hides every configured block the player has no line of sight to and reveals it the moment it comes into view.

- **Ores**: hidden unless visible from the player's eye. Buried ores are never sent.
- **Fake ores**: deterministic, irregular clusters inside solid rock that run across chunk borders, with ore-specific height distributions. They vanish when someone mines near them.
- **Entity culling**: entities behind walls are removed from the client, so ESP and tracers see nothing. Players are only culled while sneaking, since name tags show through walls anyway. Tab list entries stay.
- **Tile culling**: chests, spawners, signs and other block entities are sent as air, along with their NBT, until visible.
- **Custom blocks**: ItemsAdder and Nexo ids on Paper, modded block ids on Fabric and NeoForge, or any exact block state.

## Install

- **Paper and Folia**: one plugin jar for every version. Requires [PacketEvents](https://github.com/retrooper/packetevents) 2.14+ and [EnderaLib](https://github.com/Endera-Org/EnderaLib) 1.6+ (1.6.2 recommended). Disable Paper's own anti-xray in the worlds this plugin handles.
- **Fabric**: choose the Fabric JAR whose supported range includes your Minecraft version and install [Fabric API](https://modrinth.com/mod/fabric-api).
- **NeoForge**: choose the NeoForge JAR whose supported range includes your Minecraft version. No other mods are required.

Mod jars bundle Kotlin and the config library, so neither Fabric Language Kotlin nor Kotlin for Forge is needed. Only the server needs the mod.

## Commands

| Command | Permission | |
|---|---|---|
| `/occlude` (`/antixray`) | `occlude.command` | Settings menu for the current world |
| `/occlude toggle` | `occlude.command.toggle` | Personal x-ray bypass |
| `/occlude reload` | `occlude.command.reload` | Reload all configs |

On Fabric and NeoForge the commands need permission level 2, and `/occlude` prints which features are on in the current world instead of opening a menu; edit the world file and `/occlude reload` to change them.

Config reloads and menu changes apply to chunks sent afterwards. Disabling a feature reveals what it had hidden right away.

### If an ore stays hidden

1. Check the real block with the server console. A fake ore disappears when a nearby block changes, even if the player never mines the fake itself.
2. Verify that only Occlude masks the chunk. If another plugin has already replaced an ore with stone in the outgoing packet, Occlude has no record of the original ore to restore. Occlude disables itself if any loaded world uses Paper anti-xray, including worlds added after startup. Set `anticheat.anti-xray.enabled` to `false` in `config/paper-world-defaults.yml`, check each world's `paper-world.yml` for overrides, then restart.
3. Check the world's `max-raytrace-distance` and the player's eye position. Occlude traces from the eyes, so a third-person camera may see around a corner before the player does. Reconnect after changing the block list to refresh existing chunks.

## Config

`config.yml` holds the worker thread count, trace interval, fake ore salt and messages. Each world gets `worlds/<name>.yml`, created from overworld, nether or end defaults the first time the world loads. On Fabric and NeoForge the files live in `config/occlude/` and are named after the dimension: `overworld.yml`, `the_nether.yml`, `mymod_moon.yml`. Messages there support MiniMessage colors and decorations only.

<details>
<summary>Example <code>worlds/world.yml</code> (lists shortened)</summary>

```yaml
ores:
  enabled: true
  max-block-height: 64
  max-raytrace-distance: 64.0
  update-radius: 2
  obfuscate-blocks:
    - DIAMOND_ORE
    - DEEPSLATE_DIAMOND_ORE
    - nexo:ruby_ore
  replacement-blocks:
    0: STONE
    -64: DEEPSLATE

fake-ores:
  enabled: true
  veins:
    - block: DIAMOND_ORE
      replace: STONE
      vein-count: 4
      vein-size: 6
      min-height: -64
      max-height: 16
      peak-height: -64
      variants:
        DIAMOND_ORE: [GRANITE, DIORITE, ANDESITE]
        DEEPSLATE_DIAMOND_ORE: [DEEPSLATE, TUFF]

entities:
  enabled: true
  max-distance: 64.0
  bounding-box-expansion: 0.5
  entity-types: [PLAYER, ARMOR_STAND, ITEM_FRAME, MINECART]
  player-only-sneaking: true
  update-rate:
    default: 3
    moving: 1
    player: 1
    projectile: 1

tiles:
  enabled: true
  max-raytrace-distance: 96.0
  replacement-block: AIR
  tile-entities: [CHEST, BARREL, SPAWNER, SHULKER_BOX, SIGN]
  blacklist: [CAMPFIRE, SOUL_CAMPFIRE]
  min-block-height: -64
  max-block-height: 320
```

</details>

Block lists take block names (`DIAMOND_ORE`), namespaced ids (`create:zinc_ore`), exact states (`minecraft:note_block[instrument=banjo,note=3]`), or on Paper custom ids (`itemsadder:myores:ruby_ore`, `nexo:ruby_ore`). Tile entries also cover variants, so `SIGN` matches `OAK_WALL_SIGN`, and modded signs too unless the entry names a namespace. Entity types work the same way: `ARMOR_STAND` or `mymod:golem`.

Fake ore entries accept an optional `peak-height`. Placement tapers away from that height towards `min-height` and `max-height`; omitting it keeps a uniform distribution. `vein-count` is the number of attempts per chunk, and `vein-size` controls cluster shape, up to 64, rather than an exact block count. Rock type and exposure further reduce placement. `variants` lists further ores of the same vein with the rocks each one replaces, so a vein can pass through granite or turn into its deepslate ore below the stone layer. Veins never start above the ores' `max-block-height`, since real ores up there are sent untouched. The presets approximate ordinary ore deposits, without biome bonuses or large iron/copper veins. Emerald decoys require a custom entry because placement does not check mountain biomes.

Unchanged stock fake ore lists from older releases upgrade automatically on load. Customized lists and the enabled flag are preserved. New shapes and settings take effect when chunks are sent again; reconnect to refresh already-loaded chunks.

## How it works

Each outgoing chunk packet is scanned on the player's netty thread. Configured blocks are swapped for their replacement, fake veins are placed where every neighbour is solid, and the player keeps a compact copy of which blocks occlude. Block change packets keep that copy current. Fake ores on a chunk's outermost columns are sent as block changes once the neighbouring chunk arrives, because only then is it known whether they would show in a cave wall.

Every tick the player's eye position is snapshotted on their region thread. Worker threads then trace rays from the eye to each exposed face of every hidden block, and to the corners of each tracked entity's hitbox. Blocks that change visibility are sent back through the netty thread, and entities are hidden or shown with Paper's `hideEntity`. Tracing is skipped while the player stands still and nothing in their view changes.

The Fabric and NeoForge mod shares all of this logic. A netty handler takes the place of PacketEvents. Chunk packets keep a copy of the sections they were built from, since the server can't decode its own chunk bytes, and edited sections are written back with vanilla's encoder. Entities are culled by failing vanilla's tracker visibility check, so the client never receives them.

## Development

```
./gradlew :paper:build               # the plugin
./gradlew :fabric:1.21.1:build       # one mod target
```

Run Gradle with JDK 25. Use `--configure-on-demand` to avoid setting up Minecraft versions unrelated to the requested tasks. Build a few mod targets at a time to limit memory use. Fabric tests exercise the shared section encoder against vanilla registries, including two viewers sharing the same packet.

### Packaging a release

Build every target for a loader from the same commit, then run the matching command with Python 3.11+ and the release version.

```
python tools/group_mod_jars.py 1.1.0 fabric
python tools/group_mod_jars.py 1.1.0 neoforge
```

The script compares the contents of adjacent JARs, ignoring the target version in loader metadata and Kotlin module names. A shared download requires matching compiled code, mixins, resources and bundled dependencies. The script keeps one copy of the code and widens only the Minecraft dependency range. Publish the files listed in the loader's JSON index under `build/releases/<version>/`. The Paper JAR already covers all supported versions.

`core/` holds the platform-free logic and its tests. `paper/` is the plugin. `mod/` is the vanilla code both mod loaders share, with `mod/compat/` holding the few vanilla APIs that changed shape between versions, one folder per shape. `fabric/` and `neoforge/` hold the loader glue plus one folder per Minecraft version, whose `gradle.properties` pins the loader versions and lists its compat folders. Adding a version is a new folder.

`e2e/` drives a real server and a mineflayer bot, and asserts what the client receives. Put the server jar plus the plugin or mod jars in a server folder, accept the EULA, set `online-mode=false` and `server-port=25599`, then:

```
cd e2e && npm install && node e2e.js /path/to/server 26.1
```

`SERVER_JAR` names the server jar (default `paper.jar`). NeoForge starts from argument files instead: pass `SERVER_ARGS=@libraries/net/neoforged/neoforge/<version>/unix_args.txt`. `PORT` and `JAVA` override the port and the Java binary.

## License

[MIT](LICENSE)
