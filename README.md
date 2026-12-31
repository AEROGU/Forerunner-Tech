# Forerunner Bridges and Barriers

**English** | [Español](README.es.md)

> Halo-inspired hard light technology for Minecraft: redstone-controlled light bridges, barriers that stop water but not you, and beams of light that carry redstone signals, even underwater.

[![Forerunner Bridges and Barriers showcase video](docs/images/video-thumbnail.jpg)](https://youtu.be/g8F3F2kLyNk)

*▶ Click the image to watch the showcase on YouTube.*

## What it adds

Forerunner Bridges and Barriers takes the ideas of the classic *Light Bridges and Doors* mod and goes further, with devices inspired by the Forerunner technology of the Halo series. Every device is an **emitter**: power it with redstone and it projects light up to **40 blocks** (configurable) in the direction it faces. Cut the signal and the light retracts.

### Hard light

- **Hard light bridge.** A thin platform of solid light you can walk on, projected by the *Hard light bridge emitter*.
- **Hard light barrier.** A thin wall of solid light that stops players and mobs, projected by the *Hard light barrier emitter*.

### Hard light dome

Power a *Dome emitter* and it fires a beam straight up that opens like a funnel and pours a dome of solid light over everything around it. Right-click the emitter to choose the radius, from **4 to 32 blocks**: the largest one covers a small village.

- It fits the terrain and, like every other light, doesn't pass through solid blocks: caves and tunnels under it stay open, so you can dig your way in. Leave a roof over your tunnel, though: if you break through to the field, it drops through the hole and closes off what is right below it.
- The field weakens away from open air: through a one-block hole it fades out after about 3 blocks, leaving a rippling edge, and the wider the opening, the further it reaches. An emitter at the edge of a cliff closes against the rock, but on a thin platform the dome leaves a gap underneath.
- Sunlight passes through it, and it glows like every other light.
- Domes whose fields touch merge into a single, larger one, with open passage between them. An arc of energy links their emitters, though each one still needs its own redstone signal.
- Rain and snow stop at the dome, so it stays dry inside.
- **Build under the sea.** Store up to a stack of blaze powder in the emitter's screen and press *Evaporate water*, which uses 4: the dome overheats, throws bolts and, in a flash, removes all the water inside. It takes about 3 seconds. Linked domes dry out together, waterlogged blocks lose their water, and closed caves and aquifers where the field doesn't reach keep theirs. The rest stays in the emitter, so if the dome falls and the water comes back, anyone inside can dry it again once it recovers. The powder is not used if there is no water, but those 4 are lost if the dome goes off halfway.
- **Seal a tunnel.** Turn on a dome emitter inside a tunnel and there is no dome: the beam reaches the ceiling, splits into currents of energy that follow the tunnel around its bends and branches, and a wall of light closes each end. The *Evaporate water* button then dries only the inside of the tunnel. It works in dug tunnels up to 9 blocks wide, clearly longer than they are wide, with the ceiling at most 8 blocks above the emitter. In natural caves and crevices of any shape, with at least 3 blocks of rock overhead and the ceiling within 16 blocks, the light takes the shape of each opening and looks for the smallest surface that closes it. A shelter you build yourself works too, even with a one-block roof, as long as its entrance is almost as big as its inside. In a house with ordinary doors, in a cavern too big to close or in the open you get the usual dome, and tunnels dug under a dome still let you in.
- A light bridge or barrier switched on later stops at the dome; one that was already on goes through it. Light power beams always pass through, without opening a gap for anything else.

### Soft light barrier

The *Soft light barrier emitter* projects an intelligent phase barrier: players and mobs walk right through it, but water, lava and any other fluid can't. Use it for underwater tunnels, to hold back lava, or to seal a pool you can still walk in and out of. Projectiles don't get through either: arrows, tridents, snowballs and plasma all stop at it.

### Long-distance redstone

Power a *Light power emitter* with redstone and it projects a beam of light power. While the beam touches a *Light power receiver*, the receiver outputs a full-strength redstone signal (15). It works underwater, with no redstone dust in between, and the beam passes through soft light barriers and domes.

### Forerunner conduit block

Grey Forerunner concrete, made for building the pillars that hold your emitters. Give redstone to any block and every conduit block touching it, directly or through others, lights up its circuit lines at once and passes the signal on to emitters, lamps, dust or anything else next to them.

- Its big lines only join other conduit blocks, so you can draw rows, columns and corners. A lone block shows them on every side.
- The signal keeps its strength across the whole structure, however large.
- Coming in from redstone dust, it loses one level, just like one more step of dust.
- It never loads chunks: the signal reaches as far as the world is loaded, and the rest catches up when it loads. To trigger a distant machine with nobody nearby, keep the whole path loaded, for example with `/forceload`.

### Forerunner blocks

Building blocks with the same grey concrete and faint circuitry, so your walls match the conduit blocks. The *Forerunner block* is the plain one, and the *Forerunner light* glows like a torch while it gets redstone, for example from a conduit block. Its panel stretches away from the block you place it against, so you can lay it flat or stand it upright on walls; on a floor or ceiling, it follows the direction you're facing. *Forerunner slabs* and *stairs* match them. The *Forerunner glass* is a dark tinted glass for floors with a view into the depths: panes placed together share a single frame.

The *Forerunner panel* is a switch with a hologram floating in front of it. Click the hologram to turn it on or off: like a lever, it powers what's around it and the block behind it. Put one on top of another and they join into a single tall panel with a bigger hologram, and clicking either half switches both. It only responds from the front, so nobody can press it from behind the wall.

Sneak and click the hologram to open its menu, where you choose how it works. As a **lever**, it stays on until you press it again. As a **button**, it turns itself off after 1 to 60 seconds: the hologram turns amber, and its bars show how much time is left. Pressing it again restarts the countdown. You can also choose the button's resting state: if it's *on*, pressing it turns it off, and it turns back on when the countdown ends.

The *Forerunner door* is 3 blocks wide, and you place it as a single item: click the floor in the middle of the gap. If there's room, it's 4 blocks tall; otherwise, it's 3 blocks tall, with its own design. It opens while any part of it gets redstone and closes when the signal stops, so nobody can open it by hand. Its two leaves slide into the frame, so the walls next to it don't need free space. Mobs treat it as a wall while it's closed and walk through once it's open. Water never gets through, even when it's open.

Creepers and TNT can't break the concrete, the lights, the panels, the doors or the conduit blocks, and neither can the wither or the ender dragon. The dragon can't break the emitters, the lifts or the light power receivers either, and endermen can't pick any of these up. An end crystal or a charged creeper blows a hole in the first layer of a wall, so build thick ones, and brings down a whole door. The glass is the weak spot: any of them breaks it.

### Gravity lift

A purple, Covenant-style pad with a beam that carries you up. Just brush against the beam: it pulls you to the center, lifts you and, at the top, throws you the way you are looking.

- Right-click the pad to choose the height (2 to 64 blocks), how many blocks ahead it drops you off (1 to 5) and how fast it carries you up (1 to 40 blocks per second, 7 by default). A server can set one speed for everyone.
- The height goes from the floor the pad stands on to the floor you want to reach. Leave a one-block hole in that floor, right above the pad.
- If a block is in the way you are looking, you come out on the free side closest to it, preferably one with a floor.
- Press jump on the way up to get off early, thrown just like at the top. A single lift can serve a tower with several floors, with a hole in each one.
- It works underwater too: use it to leave a sunken base or to lift someone out of the water and onto dry land.
- A redstone signal turns it on, and it turns off when the signal stops, just like the emitters.
- A solid block in the way cuts the beam: you get off right below it, even if you chose a greater height.
- It also lifts mobs, and falling into the beam does no damage. If there is no floor where it drops you off, you will fall.
- Dropped items ride it too, and land where a player would, on the side they were thrown towards. If a wall is in the way, they come out on a free side.
- Arrows, plasma bolts and any other projectile that crosses the beam bend slightly upwards, without losing damage, except those heading straight for the pad.
- **The pad is its weak spot.** A single charged plasma pistol shot, or 60 damage, leaves it about to fail: the beam flickers and the alarm sounds. The next hit that does any damage turns it off for 10 seconds, and whoever is riding falls. It heals after 6 seconds without hits.
- **Emergency brake.** If it is shot down but still gets a redstone signal, a faint halo surrounds the pad: anyone who falls on it, or within one block of it, slows down in mid-air and takes no damage. If the redstone is cut too, there is no brake. So dropping someone from up high means reaching the pad and cutting its power.

**On the ceiling.** Place it under a block and it hangs upside down, with the beam pointing down:

- The beam reaches the first solid block, or the bottom of the world, and carries whoever touches it up to the pad. It speeds up over long distances.
- Right-clicking only lets you choose how many blocks ahead it drops you off. It lets you go right below the pad: put the arrival floor two blocks below it.
- To shorten the beam, raise the floor or put a block in its way.
- If there is a floor lift running below, the floor lift rules as far as its beam reaches.
- It has no emergency brake when hanging: if it is shot down, you fall.

## Overloading the light

Bridges, barriers, soft light and domes take damage. Hit them hard enough and they overload: the light breaks apart, its emitter throws sparks for 10 seconds, and then it switches back on if it still has a redstone signal.

- **It is total damage.** Every projectile, melee hit and explosion adds up, whoever it comes from, so a group brings a light down faster. Each light takes 300 by default.
- **Explosions hurt by power and distance.** Up close, a creeper deals 22, TNT 40 and an end crystal 90, so eight TNT or four crystals bring a light down. Each explosion counts once per light, and solid blocks in between protect it.
- **Light does not burn.** Fire cannot be lit on top of it, not even by the plasma pistol's charged shot.
- **Joined emitters share it.** A wide bridge or a whole wall takes damage and falls as one. Of two linked domes, only the one that was hit falls, and the other closes on that side.
- **The emitter is the weak spot.** Hitting a lit emitter directly hurts about five times more: a single charged plasma pistol shot, or an end crystal next to it, leaves the light about to fall. One hit alone never brings it down from there, but the next one that deals any damage does, even an arrow, on the emitter or on the light. By default it takes 60, and it can be changed in the settings.
- **It heals.** After 6 seconds without a hit, all the damage is gone.
- **You can see it.** Every hit sends a ripple across the light from the point of impact, and when it is about to fall it flickers, small bolts crawl over it and its emitter sounds an alarm. Once it falls, the emitter hums with static until it has recharged. The central beam of a dome crackles too. With Minecraft's "Hide Lightning Flashes" option on, the flicker becomes a slow pulse.
- **With Halo Weapons installed**, four charged plasma pistol shots, or four plasma rifle bursts in a row up to overheating, bring down a light. Neither mod needs the other.

## How the light behaves

- **Redstone-controlled.** Emitters switch on with a redstone signal and retract their light when it stops.
- **Any direction.** Emitters can face any of the six directions, so light can also run vertically.
- **Obstacles stop the light without destroying them.** Light only fills empty space: air, water, lava and replaceable plants such as grass. It stops at anything else, and grows back on its own once the way is clear.
- **Stronger light cuts weaker light.** Hard light (bridges and hard barriers) cuts through soft light barriers and light power beams. When the stronger light switches off, the one it cut grows back. Lights of equal strength block each other. Soft light barriers and light power beams don't get in each other's way: the beam goes in one side and comes out the other, and the barrier keeps holding back fluids.
- **Water-friendly.** Bridges, hard barriers and light power beams keep the water in the space they occupy, so placing or removing them underwater never leaves air pockets. Soft barriers push water out; that's their job. The dome emitter and the gravity lift's pad also hold water when you place them in it.
- **Visible from inside.** Soft barriers and light power beams are drawn on both sides, so you can still see them while standing inside one.
- **Glowing and permanent.** All lights glow, and every few seconds a pulse of energy runs along bridges, barriers and domes. Bridges and barriers shimmer where they leave the emitter and where they hit a block; if they end in mid-air, the last 5 blocks fade into a rippling edge, but only the look changes: they work all the way to the end. They can't be mined: switch the emitter off to remove them. Light power is the exception: place a block in its path and the beam is cut, just like blocking real light. Emitters and receivers are mined with a pickaxe.

## Configuration

The first time you run the mod it creates `config/forerunner_bridges_and_barriers.properties` in your game folder:

```properties
max_light_length=40
bridge_health=300
barrier_health=300
soft_barrier_health=300
dome_health=300
emitter_health=60
lift_health=60
lift_speed=0
explosion_damage=100
heal_seconds=6
recharge_seconds=10
light_transparency=80
projectile_damage=halo_weapons:plasma_pistol_charged_bolt=x2
```

`max_light_length` is the maximum length, in blocks, of light bridges, light barriers and light power beams. It accepts values from 1 to 128; anything outside that range is clamped and a warning is written to the log.

- `bridge_health`, `barrier_health`, `soft_barrier_health` and `dome_health`: damage each light takes before it overloads. With 0 it can't be overloaded.
- `emitter_health`: damage a lit emitter takes when hit directly before its light is about to fall. With 0, hitting it is like hitting its light.
- `lift_health`: damage the pad of a gravity lift takes before it is about to fail. With 0 it never fails.
- `lift_speed`: blocks per second at which every gravity lift carries players up, from 1 to 40. Once set, players can't change it in the lift's screen, so everyone in a PVP match rises at the same speed. With 0, each lift uses the speed chosen in its screen.
- `explosion_damage`: how much explosions hurt the lights, in percent. With 0 they don't.
- `heal_seconds`: seconds without a hit before a light heals.
- `recharge_seconds`: seconds an overloaded emitter stays off.
- `light_transparency`: how see-through bridges, barriers, soft light and domes look, in percent, from 45 (more solid) to 90 (barely there). It is personal: it only changes what you see.
- `projectile_damage`: how much specific projectiles hurt the lights, separated by commas. `mod:projectile=x2` doubles their normal damage and `mod:projectile=12` makes it always 12.

You can change everything except `projectile_damage` inside the game, with no restart: use the *Config* button in the mod list or the `/forerunner_config` command. The file itself is read once at startup, so restart the game or the server if you edit it by hand.

On a server, the server's own settings are the ones that count. The settings screen shows them, and only operators can change them. The exception is `light_transparency`, which every player chooses for themselves.

Longer beams are not free. Each activation places one block per step in a single tick, and a beam that reaches past the loaded chunks forces those chunks to load, or to be generated.

## Crafting

Use [JEI](https://github.com/mezz/JustEnoughItems) or a similar mod for the exact recipe shapes. Ingredients:

| Item | Yield | Ingredients |
|---|---|---|
| Hard light bridge emitter | 8 | Diamond, amethyst shard, glowstone, iron ingot, redstone, redstone repeater |
| Hard light barrier emitter | 1 | Hard light bridge emitter (the two emitters convert into each other) |
| Dome emitter | 1 | 4 hard light barrier emitters, amethyst shard, 2 glowstone, block of diamond, netherite ingot |
| Soft light barrier emitter | 3 | Prismarine, glass, amethyst shard, iron ingot, redstone, redstone repeater |
| Light power emitter | 2 | Glass, amethyst shard, gold ingot, iron ingot, redstone repeater |
| Light power receiver | 2 | Daylight detector, redstone comparator, gold ingot, iron ingot, redstone repeater |
| Forerunner conduit block | 16 | 7 chiseled stone bricks, redstone dust, glowstone dust |
| Forerunner block | 8 | 8 stone, iron ingot |
| Forerunner light | 8 | 8 Forerunner blocks, redstone lamp |
| Forerunner panel | 2 | 6 Forerunner blocks, amethyst shard, lever, redstone dust |
| Forerunner door | 1 | 6 Forerunner blocks, amethyst shard, iron door, redstone dust |
| Forerunner slab | 6 | 3 Forerunner blocks (2 per block in a stonecutter) |
| Forerunner stairs | 6 | 6 Forerunner blocks (2 per block in a stonecutter) |
| Forerunner glass | 8 | 8 glass, Forerunner block |
| Gravity lift | 1 | 2 amethyst shards, glowstone, ender pearl, 4 iron ingots, block of redstone |

All emitters, the receiver, the gravity lift and the Forerunner blocks are in the *Forerunner Tech* creative tab.

### Optional data pack: a cheaper dome emitter

The dome emitter is expensive on purpose, to keep PVP balanced on large servers and prevent domes from being overused. To enjoy the mod in single player or on LAN with friends, this data pack makes it cheaper: it swaps the netherite ingot for a **block of redstone**. The other ingredients stay the same.

**[Download the data pack](https://github.com/AEROGU/Forerunner-Tech/releases/download/v3.2.1-neoforge-1.21.1/forerunner-affordable-dome-datapack.zip)** (.zip, for version 3.2.1 on Minecraft 1.21.1). Data packs are made for a specific Minecraft version: the one for 26.4 is in its own release.

#### How to use it

A data pack is a small file that changes a world's rules or recipes. It goes in the world's folder, not in the `mods` folder. Download the .zip and **don't extract it**.

**In a world you already have (single player or LAN):**

1. Leave the world and go to *Singleplayer*.
2. Select the world, click *Edit* and then *Open World Folder*.
3. Open the `datapacks` folder and put the .zip inside.
4. Go back to the game and open the world. The data pack turns on by itself; no commands or cheats are needed.

**With Prism Launcher (the easiest way for a world you already have):**

1. Close the world, select your instance and click *Edit*.
2. Open *Worlds*, select the world and click *Data Packs*. Don't use *Resource Packs*: a data pack doesn't work there.
3. Click *Add File*, choose the .zip and close the window. In older versions of Prism, the button opens the `datapacks` folder instead: put the .zip there.
4. Open the world. The data pack turns on by itself.

**In a new world:**

1. In *Create New World*, open the *More* tab and click *Data Packs*.
2. Drag the .zip into the game window and accept.
3. Click its arrow to move it to *Selected*, click *Done* and create the world.

**On a server (the admin decides):**

1. Put the .zip in the `datapacks` folder inside the server's world folder, usually `world/datapacks`.
2. Restart the server, or run `/reload`.

The cheaper recipe then applies to everyone; without the data pack, the recipe uses netherite. Players don't need to install anything, and on LAN only the host needs it.

**To check that it works,** place the ingredients on a crafting table with a block of redstone where the netherite ingot would go: the dome emitter should appear.

**To go back to the original recipe,** close the world or stop the server, delete the .zip from `datapacks` and open it again. With commands enabled, you can also run `/datapack disable "file/forerunner-affordable-dome-datapack.zip"`.

## Gallery

![A hard light bridge spanning a river](docs/images/hard-light-bridge.png)
*A hard light bridge spanning a river.*

![Hard light barriers forming walls over the water](docs/images/hard-light-barriers.png)
*Hard light barriers forming walls.*

![Light power emitters sending a signal to a receiver that lights a redstone lamp](docs/images/light-power-receiver.png)
*Light power emitters, switched on with levers, send their signal to a receiver that powers a redstone lamp.*

![Light power beams running in several directions, including straight up](docs/images/light-power-network.png)
*Light power beams carrying redstone signals in several directions, including straight up.*

## Versions

| Minecraft | Mod loader | Status |
|---|---|---|
| 26.4 | Fabric | Current version (3.2.1) |
| 1.21.1 | NeoForge | Current version (3.2.1) |
| 26.2 | Fabric | Earlier release |
| 26.1.2 | Fabric, NeoForge | Earlier release |
| 1.19.2 | Forge | Earlier release |
| 1.18.2 | Forge | Earlier release |

The 1.19.2 release can also use IC2 Classic's *industrial diamonds* in recipes. IC2 Classic is only available up to Minecraft 1.19.2, so that compatibility is not part of the versions for 26.1.2 and later; it will come back if IC2 Classic is updated.

Languages: English and Spanish (Spain, Mexico and Argentina).

## For developers

The mod is made with [MCreator](https://mcreator.net). This branch (`NeoForge-1.21.1`) is different: it was ported by hand and must be built with Gradle (`gradlew build`), because MCreator would overwrite the ported code.

- **Range.** Every light block has a `lightpower` block state property (integer, 0 to 128, default 1), defined in MCreator in the block's custom properties. The emitter places the first light with `lightpower` set to the configured length and each light places the next one with one less, so the value is the remaining range.
- **Configuration.** `ForerunnerConfig` (`src/main/java/net/mcreator/fbab/config/`) is the single source of truth for the configured length. It is hand-written code, not generated by MCreator, and depends on neither NeoForge nor Fabric, so it is the same file on every branch. The procedures read it through a `java_code_get` block that calls `ForerunnerConfig.maxLightLength()`. The hard ceiling, `MAX_SUPPORTED_LIGHT_LENGTH`, must match the maximum of the `lightpower` property in the four light blocks; raising it means more block states (6 facings x values+1 per block).
- **Adding a new kind of light.** Give the block the `lightpower` property as above, and add it to the `LightRank` procedure with its strength. `OnEmitterBlockUpdate` and `OnEmittedBlockUpdate` use `LightRank` to decide what a light can cut.
- **Porting to Fabric.** The Fabric branches are kept with MCreator's Fabric generators. The step-by-step procedure, including the fixes the locked element needs on each loader, is in [docs/PORTING-FABRIC.es.md](docs/PORTING-FABRIC.es.md) (in Spanish).
- **Locked code.** Two elements keep locked code. `LightWire` has hand-written code, marked `CUSTOM`, that makes the beam solid where it crosses a dome; add it back when upgrading MCreator. `FluidBarrier` adds `.forceSolidOn()` to the block properties so fluids can't flow into or destroy the soft barrier, an option MCreator doesn't expose. When upgrading MCreator, unlock the element, regenerate, add `.forceSolidOn()` back right after `.noCollision()`, and lock it again.

## Credits

Created by Arturo Enrique Rosas Gutiérrez (**AEROGU**, RGMods).

Inspired by the *Light Bridges and Doors* mod and by the Forerunner technology of the Halo series.

Sounds from [Pixabay](https://pixabay.com/), adapted for the mod: the alarm of a light about to fall is [*AZ-5*](https://pixabay.com/es/sound-effects/pel%C3%ADculas-y-efectos-especiales-az-5-138707/), by u_b2qv5n9jao, and the recharge static is [*Static Idle Loop Finished*](https://pixabay.com/es/sound-effects/pel%C3%ADculas-y-efectos-especiales-static-idle-loop-finished-40043/), by xFromarge1 (Freesound).

## License

© 2022-2026 Arturo Enrique Rosas Gutiérrez (AEROGU).

- **You may** play with the mod, use it on servers and include it, unmodified, in modpacks. You may also show it in videos, streams and posts.
- **You may modify it:** change the source code, use parts of it in your projects and distribute your own modified version for free, under a different name.
- **Give credit:** modpacks, modified versions, videos and posts must mention the mod, its author (AEROGU) and a link to its page on [Modrinth](https://modrinth.com/mod/forerunner-bridges-and-barriers) or [GitHub](https://github.com/AEROGU/Forerunner-Tech).
- **You may not** upload the original mod to other download sites, or sell it, without permission. Modrinth and GitHub are its only official download pages.

The full terms are in the [LICENSE](LICENSE).

*Halo is a trademark of Microsoft. This mod is not affiliated with or endorsed by Microsoft or Halo Studios. Not an official Minecraft product; not approved by or associated with Mojang or Microsoft.*
