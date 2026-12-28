## Forerunner Bridges and Barriers 3.1.2 — Fabric 26.4

**Requires:** Minecraft 26.4 · Fabric Loader 0.20.1 or newer · [Fabric API](https://modrinth.com/mod/fabric-api) · Java 25
**Optional:** [Mod Menu](https://modrinth.com/mod/modmenu)

### What's new
- **Build under the sea.** Store blaze powder in a dome emitter and press *Evaporate water*: the dome overheats and, in a flash, dries everything inside. Each use takes 4, and the emitter holds up to 64.
- **Seal tunnels and caves.** Turn on a dome emitter inside a tunnel, a natural cave or a shelter with a wide entrance, and the light closes only the openings. Currents of energy run along the ceiling of tunnels. Houses with ordinary doors still get a dome.
- **Forerunner building blocks.** Plain blocks, slabs, stairs, dark glass and lights that turn on with redstone, all matching the conduit block. Creepers, TNT and the wither can't break them, except for the glass. End crystals and charged creepers can blow a hole in the first layer.
- **Conduits that connect.** The big lines of the conduit block now join only the conduits next to it, so you can draw rows, columns and corners.
- **Choose the lift speed.** From 1 to 40 blocks per second in each lift's screen. A server can set one speed for everyone with `lift_speed`.
- **Rain and snow stop at the dome.**

### Changes
- Where a light power beam crosses a dome or a sealed opening, that block now stops arrows, players and water too. The energy still passes.
- The edges of a weakened dome are now smooth, glowing waves instead of steps.
- Items now ride gravity lifts at the same speed as players.
- Dome emitters and gravity lift pads can now hold water, so placing them underwater leaves no air pocket. Evaporating the water dries them too. Lifts also carry you underwater.
- The conduit block is now made with chiseled stone bricks instead of stone.
- Lights are a bit more see-through by default: 80% instead of 75%. If you already have a settings file, it keeps your value.
- **Stonecutter:** each Forerunner block now gives 2 stairs instead of 8, for balance.

### Fixes
- Domes, their central beam and their energy arcs look right against water, from inside and outside, and with a dry interior.
- The line where a dome crosses the water is smooth from above and below, and the central beam no longer looks cut at the surface.
- Water no longer flows toward the mod's blocks when you place them next to it.
- Lights no longer darken what is behind them with Distant Horizons.
- Domes no longer show pieces over gaps where there is no field.
- Jumping off a fast lift no longer skips floors.

### License
The new license lets you use the mod in modpacks, servers and videos, and publish your own modified versions, as long as you credit the original author and link to the official download page. Re-uploading the original mod is still not allowed. See the [full text](https://github.com/AEROGU/Forerunner-Tech/blob/Fabric-26.4/LICENSE).

### Notes
- This version replaces 3.1.0 and 3.1.1: same features, plus the water fixes and the new stair yield. If you already downloaded either one, get this file by hand, because your launcher may not offer the update.
- Update the server and all its players together: this version adds blocks.
- Tested with Sodium and Distant Horizons. Not tested with shader packs.

---

## Español

**Requiere:** Minecraft 26.4 · Fabric Loader 0.20.1 o superior · [Fabric API](https://modrinth.com/mod/fabric-api) · Java 25
**Opcional:** [Mod Menu](https://modrinth.com/mod/modmenu)

### Novedades
- **Construye bajo el mar.** Guarda polvo de blaze en un emisor de domo y pulsa *Evaporar el agua*: el domo se sobrecalienta y, en un destello, seca todo su interior. Cada uso gasta 4, y el emisor guarda hasta 64.
- **Cierra túneles y cuevas.** Enciende un emisor de domo dentro de un túnel, una cueva natural o un refugio de entrada ancha, y la luz cierra solo las aberturas. En los túneles, corrientes de energía recorren el techo. Las casas con puertas normales siguen formando un domo.
- **Bloques de construcción Forerunner.** Bloques lisos, losas, escaleras, vidrio oscuro y luces que se encienden con redstone, a juego con el bloque conductor. Ni los creepers, ni la TNT, ni el wither los rompen, salvo el vidrio. Los cristales del End y los creepers eléctricos pueden abrir un hueco en la primera capa.
- **Conductores que se conectan.** Las líneas grandes del bloque conductor ahora solo se unen a los conductores de al lado, así que puedes trazar filas, columnas y esquinas.
- **Elige la velocidad del elevador.** De 1 a 40 bloques por segundo en la interfaz de cada elevador. Un servidor puede fijar la misma para todos con `lift_speed`.
- **La lluvia y la nieve se detienen en el domo.**

### Cambios
- Donde un haz de energía luminosa cruza un domo o una abertura cerrada, ese bloque ahora también detiene flechas, jugadores y agua. La energía sigue pasando.
- Los bordes de un domo debilitado ahora son ondas suaves que brillan, en vez de escalones.
- Los objetos ahora suben por los elevadores a la misma velocidad que los jugadores.
- El emisor de domo y la base del elevador ahora pueden tener agua dentro, así que al colocarlos bajo el agua no dejan un hueco de aire. Al evaporar el agua también se secan. Los elevadores también te suben bajo el agua.
- El bloque conductor ahora se fabrica con ladrillos de piedra cincelados en vez de piedra.
- Las luces son un poco más transparentes por defecto: 80 % en vez de 75 %. Si ya tienes un archivo de configuración, conserva tu valor.
- **Cortapiedras:** cada bloque Forerunner da ahora 2 escaleras en lugar de 8, por equilibrio.

### Correcciones
- Los domos, su haz central y sus arcos de energía se ven bien contra el agua, desde dentro y desde fuera, y con el interior seco.
- La línea donde el domo cruza el agua se ve lisa desde arriba y desde abajo, y el haz central ya no parece cortado en la superficie.
- El agua ya no fluye hacia los bloques del mod al colocarlos junto a ella.
- Las luces ya no oscurecen lo que tienen detrás con Distant Horizons.
- Los domos ya no muestran trozos sobre huecos donde no hay campo.
- Al saltar de un elevador rápido ya no se pasan de largo pisos.

### Licencia
La licencia nueva permite usar el mod en modpacks, servidores y videos, y publicar tus propias versiones modificadas, siempre que menciones al autor original y enlaces a la página oficial de descarga. Volver a subir el mod original sigue sin estar permitido. Aquí está el [texto completo](https://github.com/AEROGU/Forerunner-Tech/blob/Fabric-26.4/LICENSE).

### Notas
- Esta versión reemplaza a la 3.1.0 y a la 3.1.1: tiene las mismas funciones, más las correcciones del agua y la nueva cantidad de escaleras. Si ya descargaste alguna de las dos, baja este archivo a mano, porque puede que tu launcher no te avise de la actualización.
- Actualiza a la vez el servidor y a todos sus jugadores: esta versión añade bloques.
- Probado con Sodium y Distant Horizons. No se ha probado con shaders.
