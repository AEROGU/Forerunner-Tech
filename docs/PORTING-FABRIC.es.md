# Portar el mod de NeoForge a Fabric

Procedimiento para llevar a las ramas de Fabric una función nueva hecha en la
versión de NeoForge. Escrito a partir de los ports de la 2.0.0 a Fabric 26.1.2 y
Fabric 26.2, para no volver a averiguar lo mismo.

Documento interno de desarrollo. Está en español a propósito; los README son los
documentos públicos.

## Mapa de ramas

| Rama | Generador de MCreator | Cargador | Notas |
|---|---|---|---|
| `master` | `neoforge-26.1.2` | NeoForge 26.1.2.95+ | Versión publicada. Fuente de verdad del contenido |
| `develop` | `neoforge-26.1.2` | NeoForge | Donde se desarrolla |
| `Fabric-26.1.2` | `fabric-26.1.2` | Fabric Loader 0.19.3+, Fabric API, Java 25 | Generador incluido en MCreator |
| `Fabric-26.2` | `fabric-26.2` | Fabric Loader 0.19.3+, Fabric API, Java 25 | Necesita el plugin https://mcreator.net/plugin/124497 |
| `Fabric-26.4` | `fabric-26.2` (sin generador de 26.4 todavía) | Fabric Loader 0.20.1+, Fabric API 0.169.4+26.4, Java 25 | Portada a mano; ver "Port a 26.4 sin generador" |

MCreator usado: 2026.2 (2026.2.33518).

Etiquetas: `v2.0` para NeoForge, `v2.0-fabric-26.1.2` y `v2.0-fabric-26.2` para
Fabric. Anotadas, firmadas con el nombre y correo de las etiquetas anteriores.

## Reglas que no se rompen

- **MCreator cerrado** antes de tocar `forerunner_bridges_and_barriers.mcreator`,
  cualquier archivo de `elements/` o de cambiar de rama. Si está abierto,
  sobrescribe los cambios al guardar.
- **Los push los hace Arturo.** Nunca `git push` automático.
- **Sin coautores en los commits.** Nada de `Co-Authored-By` ni enlaces de sesión.
- Los mensajes de commit siguen el estilo existente: una línea en español
  describiendo el port, línea en blanco, y viñetas con lo que cambió y por qué.

## Procedimiento

### 1. Terminar primero en NeoForge

La función se hace completa en `develop`, se compila y se prueba en el juego.
Las ramas de Fabric solo reciben trabajo ya terminado.

### 2. Traer los cambios a la rama de Fabric

Con MCreator cerrado:

```
git checkout Fabric-26.2
git merge develop          # o master, según de dónde venga la función
```

Al resolver conflictos, el criterio es **quién genera cada archivo**:

| Archivo | Qué lado gana |
|---|---|
| `elements/*.mod.json`, `models/`, `src/main/resources/assets/`, `src/main/resources/data/` | NeoForge (el contenido del mod es común) |
| Código escrito a mano que no genera MCreator, como `src/main/java/net/mcreator/fbab/config/` | NeoForge |
| `build.gradle`, `settings.gradle`, `gradle.properties`, `gradle/wrapper/*`, `gradlew*` | Fabric (los escribe el generador) |
| `forerunner_bridges_and_barriers.mcreator` | Mezcla: los elementos y las variables vienen de NeoForge; `currentGenerator` y la lista `metadata.files` se quedan como están en Fabric |
| `src/main/resources/fabric.mod.json`, `forerunner_bridges_and_barriers.mixins.json`, `META-INF/*.classtweaker` | Fabric (no existen en NeoForge) |
| Todo lo demás en `src/main/java/` | Da igual: MCreator lo regenera en el paso 3. Resuelve rápido y sigue |

`src/main/resources/META-INF/neoforge.mods.toml` solo existe en NeoForge; en las
ramas de Fabric se borra y lo sustituye `fabric.mod.json`.

### 3. Regenerar con MCreator

Abre el workspace. Debe decir el generador de la rama. Si cambiaste de generador,
MCreator pide regenerar el código: acepta. Después, Build.

Esto reescribe todo `src/main/java/net/mcreator/fbab/`, salvo los elementos
bloqueados. Desde MCreator 2025.2 la regeneración ya no borra archivos propios
dentro del paquete del mod, así que `config/ForerunnerConfig.java` sobrevive;
aun así conviene comprobar que sigue ahí después del primer Build.

### 4. Arreglar el elemento bloqueado `FluidBarrier`

Es el único elemento con código bloqueado, y es el único que falla en cada port,
porque MCreator no lo regenera. El archivo es
`src/main/java/net/mcreator/fbab/block/FluidBarrierBlock.java`.

Lo que hay que conservar siempre:

```java
super(properties.sound(SoundType.AMETHYST).strength(-1, 3600000)...forceSolidOn()...);
// CUSTOM: forceSolidOn() para que los fluidos no atraviesen ni destruyan la barrera
```

`forceSolidOn()` es la razón de que el elemento esté bloqueado: hace que los
fluidos no entren ni destruyan la barrera blanda. Sin eso, vuelve el bug del agua.

Diferencias ya encontradas:

| Síntoma | Causa | Arreglo |
|---|---|---|
| `cannot find symbol: method shouldDisplayFluidOverlay / getBeaconColorMultiplier / getBlockPathType` | Son extensiones de NeoForge, no existen en Fabric | Borrar los tres `@Override` y sus imports: `PathType`, `FluidState`, `LevelReader`, `BlockGetter`, `BlockAndLightGetter`, `Mob`, `ARGB` |
| `package javax.annotation does not exist` | Fabric no trae `javax.annotation.Nullable` | Cambiar el import por `org.jetbrains.annotations.Nullable` |
| `incompatible parameter types in lambda expression` en `emissiveRendering` (Fabric 26.2) | En 26.2 el predicado recibe solo el estado | `.emissiveRendering(bs -> true)` en vez de `.emissiveRendering((bs, br, bp) -> true)` |

El generador de Fabric no implementa en ningún bloque el tinte de baliza, el tipo
de ruta para la IA ni el overlay de fluido, así que quitarlos no deja al
FluidBarrier peor que al resto de los bloques del mod en esa rama.

### 5. Comprobar el bloqueado contra sus hermanos generados

Antes de dar por bueno el arreglo, compara el elemento bloqueado con un bloque que
MCreator **sí** acaba de generar en esa misma rama, por ejemplo `LightWireBlock` o
`LightBridgeBlock`:

```
grep -n "super(properties" src/main/java/net/mcreator/fbab/block/*.java
grep -n "public .*(\|^import" src/main/java/net/mcreator/fbab/block/LightWireBlock.java
```

Las firmas de `skipRendering`, `propagatesSkylightDown`, `getLightDampening`,
`onPlace` y `neighborChanged` deben coincidir, y cada import del bloqueado debe
existir también en los generados. Saltarse esta comprobación es lo que hizo que el
port a 26.1.2 fallara dos veces seguidas por el import de `Nullable`.

Para verificar una firma de Minecraft sin adivinar, las fuentes descompiladas
están en el workspace:

```
unzip -p .gradle/loom-cache/minecraftMaven/net/minecraft/minecraft-merged-*/<version>/minecraft-merged-*-sources.jar \
  net/minecraft/world/level/block/state/BlockBehaviour.java | less
```

### 6. Revisar los metadatos

En `src/main/resources/fabric.mod.json`:

- `version` igual que en NeoForge.
- `license`: `All Rights Reserved`.
- `depends.minecraft`: `~26.1.2` o `~26.2` según la rama.
- `depends`: `fabricloader >=0.19.3`, `java >=25`, `fabric-api *`.
- `authors` sale de los ajustes del workspace, donde está escrito
  "Arturo Enrique Rosas Gutiérrez (RGMods)". No es cosa del generador.

Aviso: al cambiar de generador, MCreator aplana los saltos de línea de la
descripción del workspace. Si importa, revísala después del port.

### 7. Probar en el juego

El compilador no detecta ninguno de estos; todos son bugs que ya ocurrieron:

- La barrera blanda no se destruye con agua ni con lava.
- Las caras internas de la barrera blanda y del cable se ven desde dentro, menos
  las dos de la dirección en la que fluye.
- Los emisores no destruyen bloques: solo ocupan aire, agua, lava y plantas
  reemplazables, y se detienen ante lo demás.
- Jerarquía: puente = barrera dura (3) > barrera blanda (2) > cable (1). La luz
  más fuerte corta a la más débil y la cortada vuelve a crecer al apagarse.
- Colocar y quitar luz bajo el agua no deja bolsas de aire.
- Al primer arranque se crea `config/forerunner_bridges_and_barriers.properties`
  con `max_light_length=40`, y cambiarlo altera la longitud tras reiniciar.

### 8. Commit y etiqueta

```
git -c core.autocrlf=input add -A
git -c core.autocrlf=input -c user.name=AEROGU -c user.email=darwin_aerg@hotmail.com \
    commit -F mensaje.txt
git tag -a v<X.Y>-fabric-<mcversion> -m "Forerunner Bridges and Barriers <X.Y.Z> - Fabric, Minecraft <mcversion>"
```

El `core.autocrlf=input` importa: el repositorio guarda LF y MCreator escribe
CRLF en Windows. Sin eso, un archivo tocado entra con CRLF y el diff sale como
"archivo entero cambiado" en vez de las líneas reales. Para comprobarlo:
`git diff --stat --ignore-cr-at-eol`.

Las etiquetas se firmaron con `Arturo Enrique Rosas Gutiérrez
<arturo.e.rosas91@gmail.com>`, igual que `v2.0`.

### 9. Publicar

Las releases de GitHub siguen el formato de `v2.0`: título
`<X.Y.Z> — Minecraft <version> (<cargador>)`, cuerpo en inglés y después en
español bajo `## Español`, con las secciones *What's new*, *Removed* y *Notes*,
los enlaces al README en `master` y a `LICENSE` en la etiqueta, y el `.jar` como
adjunto. Solo una release puede ser *Latest*: la de la versión de Minecraft más
nueva.

## Port a 26.4 sin generador

La rama `Fabric-26.4` salió de `Fabric-26.2` sin regenerar con MCreator: el
workspace sigue con `currentGenerator` en `fabric-26.2`. Si se abre en MCreator
con ese generador y se regenera, se pierden los arreglos de abajo. Cuando exista
un generador `fabric-26.4`, cambiarlo y comprobar que el código generado coincide.

Versiones (las del `fabric-example-mod` de 26.4): Minecraft `26.4`, Fabric Loader
`0.20.1`, Fabric API `0.169.4+26.4`, Loom `1.19-SNAPSHOT`, Gradle `9.8.2`.

Cambios de Minecraft 26.4 que rompieron el código:

| Síntoma | Causa | Arreglo |
|---|---|---|
| `cannot find symbol: SoundType` | Los sonidos de bloque pasan a ser datos: `Properties.sound()` recibe `ResourceKey<BlockSoundSet>` | `import net.minecraft.world.level.block.sounds.BlockSoundSets;` y `BlockSoundSets.METAL`, `GLASS`, `AMETHYST_CLUSTER`; `SoundType.AMETHYST` es `BlockSoundSets.AMETHYST_BLOCK` |
| `cannot find symbol: PushReaction.BLOCK / DESTROY` | Constantes renombradas | `NORMAL`→`PUSH_PULL`, `DESTROY`→`POPPED`, `BLOCK`→`IMMOVEABLE`, `IGNORE`→`IGNORE_ENTITY`, `PUSH_ONLY`→`PUSH` |
| `getSource in class FlowingFluid cannot be applied` | `getSource(boolean)` ya no tiene argumento | `Fluids.WATER.getSource()` |
| `boolean cannot be converted to Prediction` en `ServerPlayerMixin` | `drop(ItemStack, boolean randomly, boolean thrownFromHand)` pasa a `drop(ItemStack, boolean thrownFromHand, Prediction)` | Borrar el mixin y su línea en `mixins.json`: lo genera MCreator, repite lo que ya hace el juego y Q tira dos objetos (quitado en la 3.2.1) |

Y estos solo aparecen **al arrancar el juego** (el compilador no revisa los
objetivos de los mixins; `runServer` falla con `InvalidInjectionException`):

| Mixin | Firma nueva |
|---|---|
| `LivingEntityMixin.swing` | `swing(InteractionHand, SwingAnimation, boolean)` devuelve `boolean` → `CallbackInfoReturnable<Boolean>` |
| `LivingEntityMixin.applyItemBlocking` | Devuelve `Optional<Float>`; para cancelar, `cir.setReturnValue(Optional.empty())` (lo que vanilla devuelve cuando no bloquea) |
| `CommandsMixin.performCommand` | Ahora `static performCommand(CommandSourceStack, ParseBox.Result, String)`; el evento `MiscEvents.COMMAND_EXECUTE` recibe `(CommandSourceStack, ParseBox.Result)` |

Ninguno de estos tres eventos tiene suscriptores en el mod; solo tienen que
aplicarse para que el juego arranque.

Para comprobar todos los objetivos de mixin contra el jar de la versión nueva sin
arrancar el juego, `javap -s -p` sobre
`.gradle/loom-cache/minecraftMaven/net/minecraft/minecraft-merged-*/<version>/*.jar`
y comparar los descriptores con los `method = "..."` de `src/main/java/net/mcreator/fbab/mixin/`.

## Cosas del entorno que hacen perder tiempo

- **`.git/index.lock` atascado.** En este entorno git a veces no puede borrar sus
  propios archivos temporales en la carpeta del proyecto y el siguiente comando
  falla con "File exists". Hay que borrar el lock antes de seguir.
- **Las ramas de Fabric tienen el README de NeoForge.** Nadie lo ha adaptado
  todavía: menciona NeoForge en los requisitos y en la tabla de versiones.
- **`ForerunnerConfig` no se toca al portar.** No depende de ningún cargador: pide
  la carpeta de configuración por reflexión y, si no hay respuesta, usa `config/`
  relativa al directorio de trabajo. Es el mismo archivo en las cuatro ramas.
