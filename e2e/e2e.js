// End to end check: builds an arena from the console, then compares what the bot's client holds.
const { spawn } = require('child_process')
const fs = require('fs')
const mineflayer = require('mineflayer')
const { Vec3 } = require('vec3')

const serverDir = process.argv[2]
const version = process.argv[3] || '26.1'
// Paper and Fabric start from a jar, SERVER_JAR names it (paper.jar by default).
// NeoForge starts from argument files instead, passed whole as SERVER_ARGS.
const launch = process.env.SERVER_ARGS ? process.env.SERVER_ARGS.split(' ') : ['-jar', process.env.SERVER_JAR || 'paper.jar']
// PORT must match server-port in server.properties; JAVA picks the runtime for older servers.
const port = Number(process.env.PORT || 25599)
const log = fs.createWriteStream(serverDir + '/e2e-server.log')
const server = spawn(process.env.JAVA || 'java', ['-Xmx3G', ...(process.env.JFR ? ['-XX:StartFlightRecording=filename=' + process.env.JFR + ',settings=profile'] : []), ...launch, 'nogui'], { cwd: serverDir })
let serverOut = ''
server.stdout.on('data', d => { serverOut += d; log.write(d) })
server.stderr.on('data', d => log.write(d))
const cmd = c => server.stdin.write(c + '\n')
const sleep = ms => new Promise(r => setTimeout(r, ms))
const waitFor = async (text, ms = 180000) => {
  const start = Date.now()
  while (!serverOut.includes(text)) {
    if (Date.now() - start > ms) throw new Error('timeout waiting for ' + text)
    await sleep(200)
  }
}

// 1.21.2 to 1.21.5 servers still take sneaking from entity_action, but mineflayer only sends player_input there.
const sneak = (bot, state) => {
  bot.setControlState('sneak', state)
  const actions = bot.registry.protocol.play.toServer.types.packet_entity_action[1][1].type[1].mappings
  if (bot.supportFeature('newPlayerInputPacket') && Object.values(actions).includes('start_sneaking')) {
    bot._client.write('entity_action', { entityId: bot.entity.id, actionId: state ? 'start_sneaking' : 'stop_sneaking', jumpBoost: 0 })
  }
}

const results = []
const check = (name, ok, detail = '') => { results.push({ name, ok, detail }); console.log((ok ? 'PASS ' : 'FAIL ') + name + (detail ? '  ' + detail : '')) }
const checkEventually = async (name, matches) => {
  const deadline = Date.now() + 4000
  while (!matches() && Date.now() < deadline) await sleep(50)
  const ok = matches()
  check(name, ok)
  return ok
}

async function main () {
  await waitFor('Done (')
  // Arena: a stone cube with a room, sealed pockets, ores and chests at known spots.
  // Sign lines are JSON strings before 1.21.5 and text components after.
  const [major, minor, patch = 0] = version.split('.').map(Number)
  const legacyText = major === 1 && (minor < 21 || patch < 5)
  const signLines = ['BYPASS', '', '', ''].map(t => legacyText ? `'{"text":"${t}"}'` : `{text:"${t}"}`).join(',')
  const build = [
    'forceload add 990 990 1040 1040',
    'fill 1000 -50 1000 1030 -20 1030 stone',
    'fill 1005 -45 1005 1025 -25 1025 air',
    'setblock 1004 -44 1015 diamond_ore', // A: in the room wall, visible
    'setblock 1001 -44 1015 air', // pocket behind B
    'setblock 1002 -44 1015 diamond_ore', // B: exposed only to a sealed pocket
    'setblock 1001 -48 1001 diamond_ore', // C: fully buried
    'setblock 1015 -45 1020 chest', // D: chest in the room
    'setblock 1001 -44 1005 chest', // E: chest buried in stone
    `setblock 1012 -45 1012 oak_sign{front_text:{messages:[${signLines}]}}`,
    'fill 1001 -44 1025 1001 -42 1025 air', // pocket for a hidden armor stand
    'summon armor_stand 1001.5 -44 1025.5 {NoGravity:1b,Tags:["hidden"]}',
    'summon armor_stand 1015.5 -45 1010.5 {NoGravity:1b,Tags:["shown"]}',
  ]
  const bot = mineflayer.createBot({ host: '127.0.0.1', port, username: 'RaxBot', version, auth: 'offline' })
  bot.on('kicked', r => console.log('kicked', JSON.stringify(r)))
  bot.on('error', e => console.log('bot error', e.message))
  // Mineflayer accepts TAG_End here, but vanilla requires a compound in standalone updates.
  let invalidTilePackets = 0
  bot._client.on('tile_entity_data', packet => {
    if (packet.nbtData?.type !== 'compound') invalidTilePackets++
  })
  let leakedHiddenStand = false
  bot.on('entitySpawn', entity => {
    if (entity.name === 'armor_stand' && Math.abs(entity.position.x - 1001.5) < 1 && Math.abs(entity.position.z - 1025.5) < 1) leakedHiddenStand = true
  })
  await new Promise(r => bot.once('spawn', r))
  // Folia has no forceload: bring the bot over to load the arena, build, then leave and come back
  // so the arena also arrives as fresh chunk packets.
  cmd('op RaxBot'); cmd('gamemode creative RaxBot'); cmd('tp RaxBot 1015 -45 1015 90 0')
  await sleep(6000)
  for (const c of build.slice(1)) { cmd(c); await sleep(200) }
  await sleep(2000)
  cmd('tp RaxBot 1015 150 5000')
  await sleep(5000)
  cmd('tp RaxBot 1015 -45 1015 90 0')
  await sleep(6000)
  bot.look(Math.PI / 2, 0, true)

  const name = (x, y, z) => bot.blockAt(new Vec3(x, y, z))?.name
  const standNear = (x, z) => Object.values(bot.entities).find(e => e.name === 'armor_stand' && Math.abs(e.position.x - x) < 1 && Math.abs(e.position.z - z) < 1)
  console.log('bot at', bot.entity.position)

  check('A visible ore in wall is sent', name(1004, -44, 1015) === 'diamond_ore', name(1004, -44, 1015))
  check('B ore facing a sealed pocket is hidden', name(1002, -44, 1015) === 'deepslate', name(1002, -44, 1015))
  check('C buried ore is hidden', name(1001, -48, 1001) === 'deepslate', name(1001, -48, 1001))
  check('D chest in view is sent', name(1015, -45, 1020) === 'chest', name(1015, -45, 1020))
  check('E buried chest is hidden', name(1001, -44, 1005) === 'air', name(1001, -44, 1005))
  check('F armor stand in view is shown', !!standNear(1015.5, 1010.5))
  check('G armor stand in sealed pocket is hidden', !standNear(1001.5, 1025.5))
  check('hidden armor stand was never sent, even temporarily', !leakedHiddenStand)

  // Snapshot natural terrain around the arena to spot fakes and hidden real ores.
  const isOre = n => n && (n.endsWith('_ore') || n === 'ancient_debris')
  const scan = () => {
    const out = new Map()
    const c = bot.entity.position.floored()
    for (let x = c.x - 40; x <= c.x + 40; x++) for (let z = c.z - 40; z <= c.z + 40; z++) for (let y = -60; y <= 60; y++) {
      const n = name(x, y, z)
      if (n) out.set(`${x},${y},${z}`, n)
    }
    return out
  }
  const before = scan()

  bot.chat('/occlude toggle')
  await sleep(3000)
  check('bypass reveals B', name(1002, -44, 1015) === 'diamond_ore', name(1002, -44, 1015))
  check('bypass reveals C', name(1001, -48, 1001) === 'diamond_ore', name(1001, -48, 1001))
  check('bypass reveals E', name(1001, -44, 1005) === 'chest', name(1001, -44, 1005))
  check('bypass shows hidden armor stand', !!standNear(1001.5, 1025.5))
  const after = scan()

  let fakes = 0, fakesExposed = 0, revealed = 0
  let misplacedFakes = 0
  const fakesByOre = {}
  const solid = (map, k) => { const n = map.get(k); return n && !['air', 'cave_air', 'water', 'lava', 'glow_lichen', 'pointed_dripstone'].includes(n) }
  for (const [k, n] of before) {
    const [kx, , kz] = k.split(',').map(Number)
    if (kx >= 1000 && kx <= 1030 && kz >= 1000 && kz <= 1030) continue
    const now = after.get(k)
    if (isOre(n) && !isOre(now)) {
      fakes++
      const [x, y, z] = k.split(',').map(Number)
      fakesByOre[n] = (fakesByOre[n] || 0) + 1
      if (n.endsWith('coal_ore') && y < 0 || n.endsWith('copper_ore') && y < -16 || n.endsWith('diamond_ore') && y > 16) misplacedFakes++
      const around = [[1,0,0],[-1,0,0],[0,1,0],[0,-1,0],[0,0,1],[0,0,-1]].map(([a,b,c]) => `${x+a},${y+b},${z+c}`)
      const c = bot.entity.position.floored()
      if (Math.abs(x - c.x) >= 40 || Math.abs(z - c.z) >= 40 || y <= -60 || y >= 60) continue
      if (!around.every(p => solid(before, p))) {
        fakesExposed++
        if (fakesExposed <= 5) console.log('  exposed fake', k, n, around.map(p => before.get(p)).join(','))
      }
    }
    if (!isOre(n) && isOre(now)) revealed++
  }
  check('fake ores exist in natural terrain', fakes > 0, `fakes=${fakes}`)
  check('fake ores are never next to air', fakesExposed === 0, `exposed=${fakesExposed}`)
  check('stock fake ores respect ore-specific height ranges', misplacedFakes === 0, `misplaced=${misplacedFakes}`)
  console.log('fake ores by type', JSON.stringify(fakesByOre))
  check('real ores were hidden in natural terrain', revealed > 0, `hidden real ores=${revealed}`)

  bot.chat('/occlude toggle')
  await sleep(3000)
  check('toggle back hides B', name(1002, -44, 1015) === 'deepslate', name(1002, -44, 1015))
  check('toggle back hides E', name(1001, -44, 1005) === 'air', name(1001, -44, 1005))
  check('toggle back keeps A visible', name(1004, -44, 1015) === 'diamond_ore', name(1004, -44, 1015))
  check('toggle back hides armor stand', !standNear(1001.5, 1025.5))

  // Dig a tunnel from the room to B: it should appear as soon as it is in line of sight.
  cmd('fill 1003 -44 1015 1004 -43 1015 air')
  await checkEventually('tunnel makes B visible', () => name(1002, -44, 1015) === 'diamond_ore')

  // Change only a distant blocker. Neither the player nor B's exposed faces change.
  cmd('fill 1008 -45 1013 1008 -41 1017 stone')
  await checkEventually('a distant wall re-hides B while standing still', () => name(1002, -44, 1015) === 'deepslate')
  cmd('fill 1008 -45 1013 1008 -41 1017 air')
  await checkEventually('removing the wall reveals B again', () => name(1002, -44, 1015) === 'diamond_ore')

  // Wall the room off from D: the chest should hide again.
  cmd('fill 1005 -45 1018 1025 -25 1018 stone')
  await sleep(1500)
  check('walling off D hides it', name(1015, -45, 1020) === 'air', name(1015, -45, 1020))
  cmd('setblock 1015 -44 1018 glass')
  await sleep(1500)
  check('window shows D again', name(1015, -45, 1020) === 'chest', name(1015, -45, 1020))

  // A sneaking player in a sealed pocket must vanish as an entity but stay in the tab list.
  cmd('fill 1001 -44 1020 1001 -43 1020 air')
  const sneaker = mineflayer.createBot({ host: '127.0.0.1', port, username: 'RaxSneak', version, auth: 'offline' })
  sneaker.on('error', e => console.log('sneaker error', e.message))
  await new Promise(r => sneaker.once('spawn', r))
  cmd('gamemode creative RaxSneak'); cmd('tp RaxSneak 1001.5 -44 1020.5')
  await sleep(4000)
  sneak(sneaker, true)
  await sleep(2500)
  const sneakerEntity = () => Object.values(bot.entities).find(e => e.type === 'player' && e.username === 'RaxSneak')
  check('sneaking player behind walls is hidden', !sneakerEntity())
  check('hidden player stays in tab list', !!bot.players.RaxSneak, Object.keys(bot.players).join(','))
  sneak(sneaker, false)
  await sleep(2500)
  check('player shows again once standing', !!sneakerEntity())
  check('player still in tab list after reveal', !!bot.players.RaxSneak)

  // The ore is on the last column of chunk 62. Its only possible window is in
  // chunk 63, where both players stand. Only the player straight ahead can see in.
  const ore = new Vec3(1007, -44, 1015)
  const cover = new Vec3(1008, -44, 1015)
  const front = new Vec3(1011.5, -45, 1015.5)
  const side = new Vec3(1011.5, -45, 1011.5)
  const at = (player, pos) => player.entity.position.distanceTo(pos) < 0.1
  const sees = (player, pos, block) => player.blockAt(pos)?.name === block
  cmd('fill 1006 -45 1014 1008 -43 1016 stone')
  cmd('setblock 1007 -44 1015 diamond_ore')
  cmd('tp RaxBot 1011.5 -45 1015.5')
  cmd('tp RaxSneak 1011.5 -45 1011.5')
  const ready = await checkEventually('both players see the buried border ore masked', () =>
    at(bot, front) && at(sneaker, side) && [bot, sneaker].every(player =>
      sees(player, cover, 'stone') && sees(player, ore, 'deepslate')))
  if (ready) {
    let leaked = false
    const watchOre = (_, block) => {
      if (block?.position.equals(ore) && block.name === 'diamond_ore') leaked = true
    }
    sneaker.on('blockUpdate', watchOre)
    await bot.dig(bot.blockAt(cover), true)
    await checkEventually('mining across a chunk boundary reveals ore only through the opening', () =>
      sees(bot, cover, 'air') && sees(sneaker, cover, 'air') &&
      sees(bot, ore, 'diamond_ore') && sees(sneaker, ore, 'deepslate'))
    sneaker.removeListener('blockUpdate', watchOre)
    check('the side viewer never received a transient ore reveal', !leaked)

    cmd('tp RaxBot 1011.5 -45 1011.5')
    cmd('tp RaxSneak 1011.5 -45 1015.5')
    await checkEventually('swapping positions reverses visibility for the same ore', () =>
      at(bot, side) && at(sneaker, front) && sees(bot, ore, 'deepslate') && sees(sneaker, ore, 'diamond_ore'))
    cmd('setblock 1008 -44 1015 stone')
    await checkEventually('closing the border window hides the ore from both players', () =>
      [bot, sneaker].every(player => sees(player, cover, 'stone') && sees(player, ore, 'deepslate')))
  }
  cmd('fill 1006 -45 1014 1008 -43 1016 air')
  sneaker.quit()
  await sleep(1500)
  check('quitting player leaves the tab list', !bot.players.RaxSneak)

  // Load the sign with bypass on, then require fresh NBT when bypass hides and reveals it.
  bot.chat('/occlude toggle')
  await sleep(1000)
  cmd('tp RaxBot 1015 150 5000')
  await sleep(5000)
  cmd('tp RaxBot 1015 -45 1015')
  await sleep(6000)
  let restoredSign = false
  const onTile = packet => {
    if (packet.location.x === 1012 && packet.location.y === -45 && packet.location.z === 1012 && JSON.stringify(packet.nbtData).includes('BYPASS')) restoredSign = true
  }
  bot._client.on('tile_entity_data', onTile)
  bot.chat('/occlude toggle')
  await sleep(3000)
  bot._client.removeListener('tile_entity_data', onTile)
  check('sign loaded during bypass receives its NBT after bypass ends', restoredSign)
  check('standalone block entity updates always contain compound NBT', invalidTilePackets === 0, `invalid=${invalidTilePackets}`)

  bot.quit()
  await sleep(1000)
  const errors = serverOut.split('\n').filter(l => /occlude/i.test(l) && /(ERROR|WARN|Exception)/.test(l))
  check('no plugin errors in server log', errors.length === 0, errors.slice(0, 3).join(' | '))
  cmd('stop')
  await new Promise(r => server.once('exit', r))
  const failed = results.filter(r => !r.ok).length
  console.log(`\n${results.length - failed}/${results.length} passed`)
  process.exit(failed ? 1 : 0)
}

main().catch(e => { console.error(e); cmd('stop'); setTimeout(() => process.exit(2), 5000) })
