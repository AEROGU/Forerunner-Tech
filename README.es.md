# Forerunner Bridges and Barriers

[English](README.md) | **Español**

> Tecnología de luz dura inspirada en Halo para Minecraft: puentes de luz controlados con redstone, barreras que detienen el agua pero no a ti, y haces de luz que transportan señales de redstone, incluso bajo el agua.

[![Video de presentación de Forerunner Bridges and Barriers](docs/images/video-thumbnail-es.jpg)](https://youtu.be/H16Mkj5AITY)

*▶ Haz clic en la imagen para ver la presentación en YouTube.*

## Qué agrega

Forerunner Bridges and Barriers retoma las ideas del clásico mod *Light Bridges and Doors* y va más allá, con dispositivos inspirados en la tecnología Forerunner de la saga Halo. Cada dispositivo es un **emisor**: aliméntalo con redstone y proyectará luz hasta **40 bloques** (configurable) en la dirección hacia la que apunta. Corta la señal y la luz se retrae.

### Luz dura

- **Puente de luz dura.** Una plataforma delgada de luz sólida sobre la que puedes caminar, proyectada por el *Emisor de puente de luz dura*.
- **Barrera de luz dura.** Una pared delgada de luz sólida que detiene a jugadores y criaturas, proyectada por el *Emisor de barrera de luz dura*.

### Domo de luz dura

Alimenta un *Emisor de domo* y lanzará un haz hacia arriba que se abre como un embudo y derrama un domo de luz sólida sobre todo lo que tiene alrededor. Haz clic derecho en el emisor para elegir el radio, de **4 a 32 bloques**: el más grande cubre una aldea pequeña.

- Se adapta al terreno y, como las demás luces, no atraviesa los bloques sólidos: las cuevas y los túneles que haya debajo quedan abiertos, así que se puede entrar excavando. Eso sí, deja techo en el túnel: si lo abres hasta el campo, este cae por el agujero y cierra lo que haya justo debajo.
- El campo se debilita lejos del aire libre: por un agujero de un bloque se desvanece a los 3 bloques, más o menos, con un borde que ondula, y cuanto más ancha es la abertura, más lejos llega. Un emisor al borde de un acantilado se cierra contra la roca, pero sobre una plataforma delgada el domo deja un hueco por debajo.
- Deja pasar la luz del sol e ilumina como las demás luces.
- Los domos cuyos campos se tocan se unen en uno más grande, con paso libre entre ellos. Un arco de energía conecta sus emisores, aunque cada uno sigue necesitando su propia señal de redstone.
- La lluvia y la nieve se detienen en el domo, así que dentro no llueve.
- **Construye bajo el mar.** Guarda hasta un stack de polvo de blaze en la interfaz del emisor y pulsa *Evaporar el agua*, que gasta 4: el domo se sobrecalienta, suelta rayos y, en un destello, elimina toda el agua de dentro. Tarda unos 3 segundos. Los domos unidos se secan a la vez, los bloques anegados pierden su agua, y las cuevas cerradas y los acuíferos adonde no llega el campo conservan la suya. El resto se queda en el emisor, así que si el domo cae y vuelve a entrar el agua, cualquiera que esté dentro puede secarlo otra vez cuando se recupere. El polvo no se gasta si no hay agua, pero esos 4 se pierden si el domo se apaga a mitad.
- **Cierra un túnel.** Si enciendes un emisor de domo dentro de un túnel, no se forma un domo: el haz llega al techo, se divide en corrientes de energía que siguen el túnel por sus curvas y ramas, y una pared de luz cierra cada extremo. El botón *Evaporar el agua* seca entonces solo el interior del túnel. Funciona en túneles excavados de hasta 9 bloques de ancho, claramente más largos que anchos, con el techo a 8 bloques del emisor como máximo. En cuevas y grietas naturales de cualquier forma, con al menos 3 bloques de roca encima y el techo a 16 bloques como máximo, la luz toma la forma de cada abertura y busca la menor superficie que la cierra. También vale un refugio hecho a mano, aunque el techo sea de un solo bloque, si su entrada es casi tan grande como el interior. En una casa con puertas normales, en una caverna demasiado grande para cerrarla o al aire libre sale el domo de siempre, y los túneles excavados bajo un domo siguen dejando pasar.
- Un puente o una barrera de luz que se encienda después se detiene en el domo; si ya estaba encendido, lo atraviesa. Los haces de energía luminosa pasan siempre, sin abrir un hueco para nada más.

### Barrera de luz blanda

El *Emisor de barrera de luz blanda* proyecta una barrera de fase inteligente: jugadores y criaturas la atraviesan sin problema, pero el agua, la lava y cualquier otro fluido no. Úsala para túneles bajo el agua, para contener lava o para sellar una piscina por la que puedes entrar y salir caminando. Los proyectiles tampoco pasan: flechas, tridentes, bolas de nieve y plasma se detienen en ella.

### Redstone a larga distancia

Alimenta un *Emisor de energía luminosa* con redstone y proyectará un haz de energía luminosa. Mientras el haz toque un *Receptor de energía luminosa*, el receptor emitirá una señal de redstone a máxima potencia (15). Funciona bajo el agua y sin polvo de redstone de por medio, y el haz atraviesa las barreras de luz blanda y los domos.

### Bloque conductor Forerunner

Cemento gris Forerunner, pensado para construir los pilares que sostienen tus emisores. Dale redstone a un bloque y todos los bloques conductores pegados a él, directamente o a través de otros, encienden a la vez sus líneas de circuito y pasan la señal a los emisores, lámparas, cable o cualquier otra cosa que tengan al lado.

- Sus líneas grandes solo se unen a otros bloques conductores, así que puedes trazar hileras, columnas y esquinas. Un bloque solo las muestra por todos lados.
- La señal conserva su fuerza en toda la estructura, por grande que sea.
- Al entrar desde polvo de redstone pierde un nivel, igual que al avanzar un paso más por el cable.
- Nunca carga chunks: la señal llega hasta donde el mundo está cargado, y el resto se pone al día cuando se carga. Para activar una máquina lejana sin nadie cerca, mantén cargado todo el recorrido, por ejemplo con `/forceload`.

### Bloques Forerunner

Bloques de construcción con el mismo cemento gris y la misma circuitería tenue, para que tus paredes combinen con los bloques conductores. El *Bloque Forerunner* es el liso, y la *Luz Forerunner* alumbra como una antorcha mientras recibe redstone, por ejemplo de un bloque conductor. Su panel se alarga desde el bloque en el que la apoyas, así que en las paredes puede ir acostado o de pie; en el suelo y el techo, sigue la dirección en la que miras. Las *Losas* y *Escaleras Forerunner* combinan con ellos. El *Vidrio Forerunner* es un vidrio oscuro para suelos con vista a las profundidades: los que se ponen juntos comparten un solo marco.

El *Panel Forerunner* es un interruptor con un holograma flotando delante. Haz clic en el holograma para encenderlo o apagarlo: como una palanca, da energía a lo que tiene alrededor y al bloque de detrás. Si pones uno encima de otro, se unen en un solo panel alto con un holograma más grande, y al pulsar cualquiera de los dos cambian ambos. Solo responde por delante, así que nadie puede pulsarlo desde detrás de la pared.

Agáchate y haz clic en el holograma para abrir su menú y elegir cómo funciona. Como **palanca**, se queda encendido hasta que lo pulses otra vez. Como **botón**, se apaga solo después de 1 a 60 segundos: el holograma se vuelve ámbar y sus barras muestran cuánto falta. Si lo pulsas otra vez, la cuenta vuelve a empezar. También puedes elegir el estado base del botón: si es *encendido*, al pulsarlo se apaga, y vuelve a encenderse cuando termina la cuenta.

La *Puerta Forerunner* mide 3 bloques de ancho y se coloca como un solo objeto: haz clic en el suelo, en el centro del hueco. Si cabe, mide 4 de alto; si no, 3, con su propio diseño. Se abre mientras cualquiera de sus partes reciba redstone y se cierra al cortar la señal, así que nadie puede abrirla con la mano. Sus dos hojas se esconden en el marco, y no necesitas dejar espacio libre en las paredes. Para los mobs, cerrada es una pared y abierta es un paso libre. El agua nunca pasa, ni con la puerta abierta.

Ni los creepers ni la TNT rompen el cemento, las luces, los paneles, las puertas o los bloques conductores, y el wither y la dragona del End tampoco. La dragona tampoco rompe los emisores, los elevadores ni los receptores de energía luminosa, y los enderman no pueden llevarse nada de esto. Un cristal del End o un creeper eléctrico abren un hueco en la primera capa del muro, así que hazlos gruesos, y tiran una puerta entera. El vidrio es el punto débil: cualquiera de ellos lo rompe.

### Elevador gravitatorio

Una base violeta de estilo Covenant con un haz que te sube. Basta con rozar el haz: te lleva al centro, te eleva y, al llegar arriba, te lanza hacia donde estés mirando.

- Clic derecho en la base para elegir la altura (de 2 a 64 bloques), a cuántos bloques te deja (de 1 a 5) y a qué velocidad te sube (de 1 a 40 bloques por segundo; 7 por defecto). Un servidor puede fijar la misma velocidad para todos.
- La altura se cuenta desde el suelo donde está la base hasta el suelo al que quieres llegar. Deja un hueco de un bloque en ese piso, justo encima de la base.
- Si un bloque tapa hacia donde miras, sales por el lado libre más cercano a tu mirada, mejor si tiene suelo.
- Pulsa saltar mientras subes para salir antes, lanzado igual que arriba. Así un solo elevador sirve para una torre de varios pisos, con un hueco en cada uno.
- También funciona bajo el agua: úsalo para salir de una base sumergida o para sacar a alguien del agua y dejarlo en tierra firme.
- Se enciende con una señal de redstone y se apaga cuando la señal se corta, como los emisores.
- Un bloque sólido en el camino corta el haz: sales justo debajo, aunque hayas elegido más altura.
- También sube a las criaturas, y caer dentro del haz no hace daño. Si arriba no hay suelo donde te deja, caerás.
- También sube los objetos que tires dentro y los deja donde dejaría a un jugador, hacia el lado al que los tiraste. Si ahí hay una pared, salen por un lado libre.
- Las flechas, los disparos de plasma y cualquier otro proyectil que cruce el haz se desvían un poco hacia arriba, sin perder daño, salvo los que van directos a la base.
- **La base es su punto débil.** Un solo disparo cargado de la pistola de plasma, o 60 de daño, la deja a punto de fallar: el haz parpadea y suena la alarma. El siguiente golpe que haga daño la apaga 10 segundos, y quien esté subiendo se cae. Se cura tras 6 segundos sin golpes.
- **Freno de emergencia.** Si lo derriban a golpes pero sigue recibiendo redstone, un halo tenue rodea la base: quien caiga encima o a un bloque a la redonda frena en el aire y no se hace daño. Si además cortan la redstone, no hay freno. Así, para tirar a alguien desde lo alto hay que llegar hasta la base y cortar la energía.

**En el techo.** Ponlo bajo un bloque y quedará colgado, con el haz hacia abajo:

- Baja hasta el primer bloque sólido, o hasta el fondo del mundo, y sube a quien lo toque hasta la base. En los tramos largos acelera.
- Con clic derecho solo se elige a cuántos bloques te deja. Te suelta justo debajo de la base: pon el piso de llegada dos bloques por debajo de ella.
- Para acortar el haz, sube el suelo o pon un bloque en su camino.
- Si debajo hay un elevador de suelo encendido, manda el de suelo hasta donde llegue su haz.
- Colgado no tiene freno de emergencia: si lo derriban, caes.

## Sobrecargar la luz

Los puentes, las barreras, la luz blanda y los domos reciben daño. Si los golpeas lo suficiente se sobrecargan: la luz se deshace, su emisor suelta chispas durante 10 segundos y después se vuelve a encender si todavía recibe señal de redstone.

- **Cuenta el daño total.** Se suma cada proyectil, cada golpe cuerpo a cuerpo y cada explosión, venga de quien venga, así que un grupo derriba una luz más rápido. Cada luz aguanta 300 por defecto.
- **Las explosiones dañan según su potencia y su distancia.** De cerca, un creeper hace 22, la TNT 40 y un cristal del End 90, así que ocho de TNT o cuatro cristales derriban una luz. Cada explosión cuenta una vez por luz, y los bloques sólidos que haya en medio la protegen.
- **La luz no arde.** No se le puede prender fuego encima, ni siquiera con el disparo cargado de la pistola de plasma.
- **Los emisores unidos lo comparten.** Un puente ancho o una pared entera reciben el daño y caen a la vez. De dos domos unidos cae solo el que recibe los golpes, y el otro se cierra por ese lado.
- **El emisor es el punto débil.** Golpear de lleno un emisor encendido daña unas cinco veces más: un solo disparo cargado de la pistola de plasma, o un cristal del End pegado a él, deja la luz a punto de caer. Un único golpe nunca la derriba, pero el siguiente que haga algún daño sí, aunque sea una flecha, en el emisor o en la luz. Por defecto aguanta 60, y se puede cambiar en la configuración.
- **Se cura.** Tras 6 segundos sin recibir golpes desaparece todo el daño.
- **Se nota.** Cada golpe extiende una onda por la luz desde el punto del impacto, y cuando está a punto de caer parpadea, la recorren pequeños rayos y su emisor hace sonar una alarma. Cuando cae, el emisor zumba con estática hasta que se recarga. En los domos, el haz central también chisporrotea. Con la opción de Minecraft para ocultar los destellos de los relámpagos activada, el parpadeo pasa a ser una pulsación lenta.
- **Con Halo Weapons instalado**, cuatro disparos cargados de la pistola de plasma, o cuatro ráfagas seguidas del rifle de plasma hasta que se caliente, derriban una luz. Ningún mod necesita al otro.

## Cómo se comporta la luz

- **Controlada con redstone.** Los emisores se encienden con una señal de redstone y retraen su luz cuando la señal se corta.
- **En cualquier dirección.** Los emisores pueden apuntar en cualquiera de las seis direcciones, así que la luz también puede ir en vertical.
- **Los obstáculos detienen la luz sin destruirse.** La luz solo ocupa espacio vacío: aire, agua, lava y plantas reemplazables como el pasto. Se detiene ante cualquier otra cosa y vuelve a crecer sola cuando el camino queda libre.
- **La luz más fuerte corta a la más débil.** La luz dura (puentes y barreras duras) atraviesa las barreras de luz blanda y los haces de energía luminosa. Cuando la luz más fuerte se apaga, la que cortó vuelve a crecer. Las luces de igual fuerza se bloquean entre sí. Las barreras de luz blanda y los haces de energía luminosa no se estorban: el haz entra por un lado y sale por el otro, y la barrera sigue conteniendo los fluidos.
- **Amigable con el agua.** Los puentes, las barreras duras y los haces de energía luminosa conservan el agua del espacio que ocupan, así que colocarlos o quitarlos bajo el agua nunca deja bolsas de aire. Las barreras de luz blanda sacan el agua: para eso existen. El emisor de domo y la base del elevador también guardan el agua si los colocas en ella.
- **Visibles desde dentro.** Las barreras de luz blanda y los haces de energía luminosa se dibujan por ambos lados, así que se siguen viendo aunque estés dentro de uno.
- **Luminosas y permanentes.** Todas las luces iluminan, y cada pocos segundos un pulso de energía recorre los puentes, las barreras y los domos. Los puentes y las barreras brillan donde salen del emisor y donde chocan con un bloque; si acaban en el aire, los últimos 5 bloques se desvanecen con un borde que ondula, pero solo cambia el aspecto: funcionan igual hasta el final. No se pueden minar: apaga el emisor para quitarlas. La energía luminosa es la excepción: coloca un bloque en su camino y el haz se corta, igual que al tapar una luz real. Los emisores y el receptor se minan con pico.

## Configuración

La primera vez que ejecutas el mod se crea `config/forerunner_bridges_and_barriers.properties` en la carpeta del juego:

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

`max_light_length` es la longitud máxima, en bloques, de los puentes de luz, las barreras de luz y los haces de energía luminosa. Acepta valores de 1 a 128; fuera de ese rango se ajusta al límite y se escribe un aviso en el registro.

- `bridge_health`, `barrier_health`, `soft_barrier_health` y `dome_health`: daño que aguanta cada luz antes de sobrecargarse. Con 0 no se puede sobrecargar.
- `emitter_health`: daño que aguanta un emisor encendido golpeado de lleno antes de que su luz quede a punto de caer. Con 0 es como golpear su luz.
- `lift_health`: daño que aguanta la base de un elevador gravitatorio antes de quedar a punto de fallar. Con 0 nunca falla.
- `lift_speed`: bloques por segundo a los que suben todos los elevadores gravitatorios, de 1 a 40. Si se fija, los jugadores no la pueden cambiar en la interfaz del elevador, así que en un PVP todos suben a la misma velocidad. Con 0, cada elevador usa la elegida en su interfaz.
- `explosion_damage`: cuánto dañan las explosiones a las luces, en porcentaje. Con 0 no las dañan.
- `heal_seconds`: segundos sin golpes hasta que una luz se cura.
- `recharge_seconds`: segundos que un emisor sobrecargado sigue apagado.
- `light_transparency`: lo transparentes que se ven los puentes, las barreras, la luz blanda y los domos, en porcentaje, de 45 (más sólidos) a 90 (apenas se ven). Es personal: solo cambia lo que ves tú.
- `projectile_damage`: cuánto dañan a las luces algunos proyectiles, separados por comas. `mod:proyectil=x2` duplica su daño normal y `mod:proyectil=12` hace que siempre sea 12.

Todo menos `projectile_damage` se puede cambiar dentro del juego y sin reiniciar: con el botón *Configurar* de la lista de mods o con el comando `/forerunner_config`. El archivo se lee una sola vez al arrancar, así que reinicia el juego o el servidor si lo editas a mano.

En un servidor manda la configuración del servidor. La pantalla la muestra, y solo los operadores pueden cambiarla. La excepción es `light_transparency`, que cada jugador elige para sí.

Los haces largos no salen gratis. Cada activación coloca un bloque por paso dentro de un mismo tick, y un haz que llega más allá de los chunks cargados obliga a cargarlos, o a generarlos.

## Fabricación

Usa [JEI](https://github.com/mezz/JustEnoughItems) o un mod similar para ver la forma exacta de cada receta. Ingredientes:

| Objeto | Cantidad | Ingredientes |
|---|---|---|
| Emisor de puente de luz dura | 8 | Diamante, fragmento de amatista, piedra luminosa, lingote de hierro, polvo de redstone, repetidor de redstone |
| Emisor de barrera de luz dura | 1 | Emisor de puente de luz dura (los dos emisores se convierten entre sí) |
| Emisor de domo | 1 | 4 emisores de barrera de luz dura, fragmento de amatista, 2 bloques de piedra luminosa, bloque de diamante, lingote de netherite |
| Emisor de barrera de luz blanda | 3 | Prismarina, vidrio, fragmento de amatista, lingote de hierro, polvo de redstone, repetidor de redstone |
| Emisor de energía luminosa | 2 | Vidrio, fragmento de amatista, lingote de oro, lingote de hierro, repetidor de redstone |
| Receptor de energía luminosa | 2 | Sensor de luz solar, comparador de redstone, lingote de oro, lingote de hierro, repetidor de redstone |
| Bloque conductor Forerunner | 16 | 7 ladrillos de piedra cincelados, polvo de redstone, polvo de piedra luminosa |
| Bloque Forerunner | 8 | 8 de piedra, lingote de hierro |
| Luz Forerunner | 8 | 8 bloques Forerunner, lámpara de redstone |
| Panel Forerunner | 2 | 6 bloques Forerunner, fragmento de amatista, palanca, polvo de redstone |
| Puerta Forerunner | 1 | 6 bloques Forerunner, fragmento de amatista, puerta de hierro, polvo de redstone |
| Losa Forerunner | 6 | 3 bloques Forerunner (2 por bloque en el cortapiedras) |
| Escaleras Forerunner | 6 | 6 bloques Forerunner (2 por bloque en el cortapiedras) |
| Vidrio Forerunner | 8 | 8 de vidrio, bloque Forerunner |
| Elevador gravitatorio | 1 | 2 fragmentos de amatista, piedra luminosa, perla de ender, 4 lingotes de hierro, bloque de redstone |

Todos los emisores, el receptor, el elevador y los bloques Forerunner están en la pestaña creativa *Tecnología Forerunner*.

### Datapack opcional: emisor de domo más barato

El emisor de domo es caro a propósito, para equilibrar el PVP en servidores grandes y que no se abuse de él. Para disfrutar del mod en un jugador o en LAN con amigos, este datapack lo abarata: cambia el lingote de netherite por un **bloque de redstone**. Los demás ingredientes son los mismos.

**[Descargar el datapack](https://github.com/AEROGU/Forerunner-Tech/releases/download/v3.2.1-neoforge-1.21.1/forerunner-affordable-dome-datapack.zip)** (.zip, para la versión 3.2.1 en Minecraft 1.21.1). Cada datapack es para una versión de Minecraft: el de la 26.4 está en su propia versión.

#### Cómo usarlo

Un datapack es un archivo pequeño que cambia reglas o recetas de un mundo. Va en la carpeta del mundo, no en la carpeta `mods`. Descarga el .zip y **no lo descomprimas**.

**En un mundo que ya tienes (un jugador o LAN):**

1. Sal del mundo y entra en *Un jugador*.
2. Selecciona el mundo, pulsa *Editar* y luego *Abrir carpeta del mundo*.
3. Abre la carpeta `datapacks` y pon ahí el .zip.
4. Vuelve al juego y abre el mundo. El datapack se activa solo; no hacen falta comandos ni trucos.

**Con Prism Launcher (lo más fácil para un mundo que ya tienes):**

1. Cierra el mundo, selecciona tu instancia y pulsa *Editar*.
2. Abre *Mundos*, selecciona el mundo y pulsa *Data Packs*. No uses *Resource Packs* (paquetes de recursos): ahí un datapack no funciona.
3. Pulsa *Añadir archivo*, elige el .zip y cierra la ventana. En versiones antiguas de Prism, el botón abre la carpeta `datapacks`: pon ahí el .zip.
4. Abre el mundo. El datapack se activa solo.

**En un mundo nuevo:**

1. En *Crear un mundo nuevo*, abre la pestaña *Más* y pulsa *Paquetes de datos*.
2. Arrastra el .zip a la ventana del juego y acepta.
3. Pulsa su flecha para pasarlo a *Seleccionados*, pulsa *Aceptar* y crea el mundo.

**En un servidor (decide el admin):**

1. Pon el .zip en la carpeta `datapacks` dentro de la carpeta del mundo del servidor, que suele ser `world/datapacks`.
2. Reinicia el servidor o usa `/reload`.

Desde entonces, la receta barata vale para todos; sin el datapack, la receta usa netherite. Los jugadores no tienen que instalar nada, y en LAN solo lo necesita quien abre el mundo.

**Para comprobar que funciona,** pon los ingredientes en una mesa de trabajo con un bloque de redstone donde iría el lingote de netherite: debe aparecer el emisor de domo.

**Para volver a la receta original,** cierra el mundo o detén el servidor, borra el .zip de `datapacks` y vuelve a abrirlo. Con los comandos activados, también puedes usar `/datapack disable "file/forerunner-affordable-dome-datapack.zip"`.

## Galería

![Un puente de luz dura cruzando un río](docs/images/hard-light-bridge.png)
*Un puente de luz dura cruzando un río.*

![Barreras de luz dura formando paredes sobre el agua](docs/images/hard-light-barriers.png)
*Barreras de luz dura formando paredes.*

![Emisores de energía luminosa enviando una señal a un receptor que enciende una lámpara de redstone](docs/images/light-power-receiver.png)
*Emisores de energía luminosa, encendidos con palancas, envían su señal a un receptor que alimenta una lámpara de redstone.*

![Haces de energía luminosa en varias direcciones, incluso hacia arriba](docs/images/light-power-network.png)
*Haces de energía luminosa llevando señales de redstone en varias direcciones, incluso hacia arriba.*

## Versiones

| Minecraft | Cargador de mods | Estado |
|---|---|---|
| 26.4 | Fabric | Versión actual (3.2.1) |
| 1.21.1 | NeoForge | Versión actual (3.2.1) |
| 26.2 | Fabric | Versión anterior |
| 26.1.2 | Fabric, NeoForge | Versión anterior |
| 1.19.2 | Forge | Versión anterior |
| 1.18.2 | Forge | Versión anterior |

La versión para 1.19.2 también permite usar los *diamantes industriales* de IC2 Classic en las recetas. IC2 Classic solo está disponible hasta Minecraft 1.19.2, así que esa compatibilidad no forma parte de las versiones para 26.1.2 y posteriores; volverá si IC2 Classic se actualiza.

Idiomas: inglés y español (España, México y Argentina).

## Para desarrolladores

El mod está hecho con [MCreator](https://mcreator.net). Esta rama (`NeoForge-1.21.1`) es distinta: se portó a mano y se compila con Gradle (`gradlew build`), porque MCreator sobrescribiría el código portado.

- **Alcance.** Cada bloque de luz tiene la propiedad de estado `lightpower` (entero de 0 a 128, valor por defecto 1), definida en MCreator en las propiedades personalizadas del bloque. El emisor coloca la primera luz con `lightpower` igual a la longitud configurada y cada luz coloca la siguiente con uno menos, así que el valor es el alcance restante.
- **Configuración.** `ForerunnerConfig` (`src/main/java/net/mcreator/fbab/config/`) es la única fuente de verdad de la longitud configurada. Es código escrito a mano, no generado por MCreator, y no depende de NeoForge ni de Fabric, así que es el mismo archivo en todas las ramas. Los procedimientos lo leen con un bloque `java_code_get` que llama a `ForerunnerConfig.maxLightLength()`. El tope duro, `MAX_SUPPORTED_LIGHT_LENGTH`, debe coincidir con el máximo de la propiedad `lightpower` de los cuatro bloques de luz; subirlo significa más estados de bloque (6 direcciones x valores+1 por bloque).
- **Agregar un nuevo tipo de luz.** Dale al bloque la propiedad `lightpower` como se describe arriba y agrégalo al procedimiento `LightRank` con su fuerza. `OnEmitterBlockUpdate` y `OnEmittedBlockUpdate` usan `LightRank` para decidir qué puede cortar cada luz.
- **Portar a Fabric.** Las ramas de Fabric se mantienen con los generadores de Fabric de MCreator. El procedimiento paso a paso, con los arreglos que necesita el elemento bloqueado en cada cargador, está en [docs/PORTING-FABRIC.es.md](docs/PORTING-FABRIC.es.md).
- **Código bloqueado.** Dos elementos conservan código bloqueado. `LightWire` lleva escrito a mano, marcado con `CUSTOM`, lo que hace sólido el haz donde cruza un domo; al actualizar MCreator hay que volver a añadirlo. `FluidBarrier` agrega `.forceSolidOn()` a las propiedades del bloque para que los fluidos no puedan entrar ni destruir la barrera de luz blanda, una opción que MCreator no expone. Al actualizar MCreator, desbloquea el elemento, regenera el código, vuelve a agregar `.forceSolidOn()` justo después de `.noCollision()` y bloquéalo de nuevo.

## Créditos

Creado por Arturo Enrique Rosas Gutiérrez (**AEROGU**, RGMods).

Inspirado en el mod *Light Bridges and Doors* y en la tecnología Forerunner de la saga Halo.

Sonidos de [Pixabay](https://pixabay.com/), adaptados para el mod: la alarma de la luz a punto de caer es [*AZ-5*](https://pixabay.com/es/sound-effects/pel%C3%ADculas-y-efectos-especiales-az-5-138707/), de u_b2qv5n9jao, y la estática de la recarga es [*Static Idle Loop Finished*](https://pixabay.com/es/sound-effects/pel%C3%ADculas-y-efectos-especiales-static-idle-loop-finished-40043/), de xFromarge1 (Freesound).

## Licencia

© 2022-2026 Arturo Enrique Rosas Gutiérrez (AEROGU).

- **Puedes** jugar con el mod, usarlo en servidores e incluirlo, sin modificar, en modpacks. También puedes mostrarlo en videos, transmisiones y publicaciones.
- **Puedes modificarlo:** cambiar el código fuente, usar partes de él en tus proyectos y distribuir gratis tu propia versión modificada, con otro nombre.
- **Da crédito:** los modpacks, versiones modificadas, videos y publicaciones deben mencionar el mod, a su autor (AEROGU) y un enlace a su página en [Modrinth](https://modrinth.com/mod/forerunner-bridges-and-barriers) o [GitHub](https://github.com/AEROGU/Forerunner-Tech).
- **No puedes** subir el mod original a otros sitios de descarga ni venderlo sin permiso. Modrinth y GitHub son sus únicas páginas oficiales de descarga.

Los términos completos están en [LICENSE](LICENSE).

*Halo es una marca registrada de Microsoft. Este mod no está afiliado ni respaldado por Microsoft ni por Halo Studios. No es un producto oficial de Minecraft; no está aprobado por Mojang ni por Microsoft, ni asociado con ellos.*
