## Forerunner Bridges and Barriers 3.0.0 — Fabric 26.4

**Requires:** Minecraft 26.4 · Fabric Loader 0.20.1 or newer · [Fabric API](https://modrinth.com/mod/fabric-api) · Java 25
**Optional:** [Mod Menu](https://modrinth.com/mod/modmenu)

### What's new
- **Hard light domes.** A dome emitter shelters everything within 4 to 32 blocks. Domes that touch merge into one, and an arc of energy links their emitters.
- **Gravity lifts.** Brush against the beam and it carries you up and throws you the way you are looking. They work on the floor and on the ceiling, carry mobs and items, and bend projectiles.
- **Forerunner conduit blocks.** Give redstone to one and the whole structure lights up and passes the signal on.
- **Lights can be brought down.** Bridges, barriers, soft light, domes and lifts take damage from projectiles, melee hits and explosions. They overload, go out for 10 seconds and come back. Damage from every attacker adds up, and emitters are the weak spot.
- **New look.** Lights grow out of their emitter and break apart when they switch off, with pulses of energy and rippling edges.
- **In-game settings.** Change the strength of each light, healing, recharge, explosion damage and more with `/forerunner_config` or Mod Menu. Each player chooses how see-through the lights look.

### Changes
- Emitters placed side by side work as a group: one redstone signal turns them all on.
- Light power beams now pass through soft light barriers.
- Soft light barriers now stop projectiles.
- The hard light bridge emitter recipe now gives 8 instead of 4.
- Fire can no longer be lit on top of the lights.

### Fixes
- Inner edges no longer show through bridges and barriers.
- Breaking or copying a lit soft light or light power emitter gives you the normal one, and placing it no longer plays the switch-off sound.
- Items that showed up in English when playing in Spanish are now translated.

### Notes
- To go back to lights that can't be destroyed, set their strength to 0 in the settings.
- Not tested with Sodium or shader packs.

---

## Español

**Requiere:** Minecraft 26.4 · Fabric Loader 0.20.1 o superior · [Fabric API](https://modrinth.com/mod/fabric-api) · Java 25
**Opcional:** [Mod Menu](https://modrinth.com/mod/modmenu)

### Novedades
- **Domos de luz dura.** Un emisor de domo protege todo lo que haya de 4 a 32 bloques a la redonda. Los domos que se tocan se funden en uno, y un arco de energía une sus emisores.
- **Elevadores gravitatorios.** Roza el haz y te sube y te lanza hacia donde miras. Funcionan en el suelo y en el techo, llevan criaturas y objetos, y desvían los proyectiles.
- **Bloques conductores Forerunner.** Dale redstone a uno y toda la estructura se ilumina y transmite la señal.
- **La luz se puede derribar.** Los puentes, las barreras, la luz blanda, los domos y los elevadores reciben daño de proyectiles, golpes y explosiones. Se sobrecargan, se apagan 10 segundos y vuelven. El daño de todos los atacantes se suma, y los emisores son el punto débil.
- **Nuevo aspecto.** Las luces crecen desde su emisor y se deshacen al apagarse, con pulsos de energía y bordes que ondulan.
- **Configuración dentro del juego.** Cambia la resistencia de cada luz, la curación, la recarga, el daño de las explosiones y más con `/forerunner_config` o Mod Menu. Cada jugador elige lo transparentes que ve las luces.

### Cambios
- Los emisores colocados uno junto a otro funcionan en grupo: una sola señal de redstone los enciende todos.
- Los haces de energía luminosa ahora atraviesan las barreras de luz blanda.
- Las barreras de luz blanda ahora detienen los proyectiles.
- La receta del emisor de puente de luz dura ahora da 8 en vez de 4.
- Ya no se puede prender fuego sobre las luces.

### Correcciones
- Ya no se ven los bordes internos a través de los puentes y las barreras.
- Romper o copiar un emisor encendido de luz blanda o de energía luminosa te da el normal, y al colocarlo ya no suena como si se apagara.
- Los objetos que salían en inglés al jugar en español ya están traducidos.

### Notas
- Si prefieres luces indestructibles, como antes, pon su resistencia en 0 en la configuración.
- No se ha probado con Sodium ni con shaders.
