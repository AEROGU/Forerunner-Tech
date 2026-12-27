package net.mcreator.fbab.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Configuracion del mod. Unica fuente de verdad para los valores ajustables.
 *
 * El archivo se crea en la carpeta "config" del juego la primera vez que se lee,
 * con los valores por defecto. Si es de una version anterior, se le anaden los valores
 * que le faltan sin tocar los demas. Se lee una sola vez por ejecucion, pero la pantalla
 * de configuracion aplica sus cambios al momento y los guarda aqui.
 *
 * Esta clase no la genera MCreator. Es codigo propio y no depende de NeoForge ni
 * de Fabric, para que sea identica en todas las ramas del mod.
 */
public final class ForerunnerConfig {

	/** Longitud maxima que admite la propiedad de bloque "lightpower". No se puede superar sin recompilar. */
	public static final int MAX_SUPPORTED_LIGHT_LENGTH = 128;

	/** Valor por defecto, el historico del mod. */
	public static final int DEFAULT_MAX_LIGHT_LENGTH = 40;

	/** Lo mas rapido que puede subir un elevador gravitatorio, en bloques por segundo. */
	public static final int MAX_LIFT_SPEED = 40;

	private static final String FILE_NAME = "forerunner_bridges_and_barriers.properties";
	private static final String KEY_DAMAGE = "projectile_damage";
	private static final String DEFAULT_DAMAGE = "halo_weapons:plasma_pistol_charged_bolt=x2";
	private static final Logger LOGGER = LoggerFactory.getLogger("forerunner_bridges_and_barriers");

	/** Un numero entero ajustable, con su rango y lo que se escribe en el archivo para explicarlo. */
	public enum Value {
		MAX_LIGHT_LENGTH(DEFAULT_MAX_LIGHT_LENGTH, 1, MAX_SUPPORTED_LIGHT_LENGTH, """
				maximum length, in blocks, of light bridges, light barriers
				and light power beams. Long beams load far away chunks and cost more per activation.
				Longitud maxima, en bloques, de puentes de luz, barreras de luz y haces de
				energia luminosa. Los haces largos cargan chunks lejanos y cuestan mas por activacion."""), //
		BRIDGE_HEALTH(300, 0, 100000, """
				damage a hard light bridge takes before it overloads. 0: it never does.
				Dano que aguanta un puente de luz dura antes de sobrecargarse. 0: nunca se sobrecarga."""), //
		BARRIER_HEALTH(300, 0, 100000, """
				the same for hard light barriers.
				Lo mismo para las barreras de luz dura."""), //
		SOFT_BARRIER_HEALTH(300, 0, 100000, """
				the same for soft light barriers.
				Lo mismo para las barreras de luz blanda."""), //
		DOME_HEALTH(300, 0, 100000, """
				the same for domes.
				Lo mismo para los domos."""), //
		EMITTER_HEALTH(60, 0, 100000, """
				damage a lit emitter takes when hit directly before its light is about to fall. Any
				other hit then overloads it. 0: hitting the emitter is like hitting its light.
				Dano que aguanta un emisor encendido golpeado de lleno antes de que su luz quede a
				punto de caer. Cualquier otro golpe la sobrecarga. 0: es como golpear su luz."""), //
		LIFT_HEALTH(60, 0, 100000, """
				damage the pad of a gravity lift takes before it is about to fail. Any other hit then
				turns it off for a while. 0: it never fails.
				Dano que aguanta la base de un elevador gravitatorio antes de quedar a punto de fallar.
				Cualquier otro golpe la apaga un rato. 0: nunca falla."""), //
		LIFT_SPEED(0, 0, MAX_LIFT_SPEED, """
				how fast every gravity lift carries players up, in blocks per second. Once set,
				players cannot change it, so everyone plays by the same rules. 0: each lift has its
				own speed, chosen in its screen (7 if nobody changes it).
				A cuantos bloques por segundo suben todos los elevadores gravitatorios. Si se fija,
				los jugadores no la pueden cambiar, para que sea igual para todos. 0: cada elevador
				tiene la suya, que se elige en su interfaz (7 si nadie la cambia)."""), //
		EXPLOSION_DAMAGE(100, 0, 10000, """
				how much explosions hurt the lights, in percent. Up close a creeper deals 22,
				TNT 40 and an end crystal 90. 0: explosions do not hurt them.
				Cuanto danan las explosiones a las luces, en porcentaje. De cerca un creeper hace 22,
				la TNT 40 y un cristal del End 90. 0: las explosiones no las danan."""), //
		HEAL_SECONDS(6, 1, 3600, """
				seconds without being hit after which a light recovers from all its damage.
				Segundos sin recibir golpes tras los que una luz se recupera de todo el dano."""), //
		RECHARGE_SECONDS(10, 1, 3600, """
				seconds an overloaded emitter stays off before it turns on again.
				Segundos que un emisor sobrecargado sigue apagado antes de volver a encenderse."""), //
		LIGHT_TRANSPARENCY(75, 45, 90, """
				how see-through bridges, barriers, soft light and domes look, in percent. It only
				changes what this player sees; a server does not use it.
				Lo transparentes que se ven los puentes, las barreras, la luz blanda y los domos, en
				porcentaje. Solo cambia lo que ve este jugador; un servidor no lo usa.""");

		public final int byDefault, min, max;
		private final String about;

		Value(int byDefault, int min, int max, String about) {
			this.byDefault = byDefault;
			this.min = min;
			this.max = max;
			this.about = about;
		}

		public String key() {
			return name().toLowerCase(Locale.ROOT);
		}

		/** Si es cosa de cada jugador y no del servidor. */
		public boolean isPersonal() {
			return this == LIGHT_TRANSPARENCY;
		}

		public int clamp(int value) {
			return Math.max(min, Math.min(max, value));
		}
	}

	/** Lo que hay en el archivo. No cambia: al ajustar algo se sustituye entero. */
	private record Settings(Map<Value, Integer> values, String damage, Map<String, String> damageById) {
	}

	private static volatile Settings settings;

	private ForerunnerConfig() {
	}

	/**
	 * Longitud maxima, en bloques, de puentes, barreras y cables de energia.
	 * Lo llaman los procedimientos del mod.
	 */
	public static int maxLightLength() {
		return get(Value.MAX_LIGHT_LENGTH);
	}

	/** Velocidad impuesta a todos los elevadores, en bloques por segundo, o 0 si cada uno tiene la suya. */
	public static int liftSpeed() {
		return get(Value.LIFT_SPEED);
	}

	public static int get(Value value) {
		return settings().values.get(value);
	}

	/**
	 * Dano que hace un proyectil a una luz, dado el que hace normalmente. El archivo puede
	 * multiplicarlo ("x2") o fijarlo ("12") para cada tipo de proyectil.
	 */
	public static float projectileDamage(String id, float normal) {
		String rule = settings().damageById.get(id);
		if (rule == null)
			return normal;
		return rule.startsWith("x") ? normal * Float.parseFloat(rule.substring(1)) : Float.parseFloat(rule);
	}

	/** Cambia valores y los guarda en el archivo. */
	public static void set(Map<Value, Integer> changes) {
		synchronized (ForerunnerConfig.class) {
			Settings old = settings();
			Map<Value, Integer> values = new EnumMap<>(old.values);
			changes.forEach((value, number) -> values.put(value, value.clamp(number)));
			settings = new Settings(values, old.damage, old.damageById);
			write(configDir().resolve(FILE_NAME), settings);
		}
	}

	/** Vuelve a leer el archivo de configuracion. */
	public static void reload() {
		synchronized (ForerunnerConfig.class) {
			settings = load();
		}
	}

	private static Settings settings() {
		if (settings == null) {
			synchronized (ForerunnerConfig.class) {
				if (settings == null)
					settings = load();
			}
		}
		return settings;
	}

	private static Settings load() {
		Path file = configDir().resolve(FILE_NAME);
		Properties properties = new Properties();
		boolean exists = Files.isRegularFile(file), readable = true;
		if (exists) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				properties.load(reader);
			} catch (IOException | IllegalArgumentException e) {
				LOGGER.warn("No se pudo leer {}, se usan los valores por defecto: {}", file, e.toString());
				readable = false;
			}
		}
		boolean complete = properties.containsKey(KEY_DAMAGE);
		Map<Value, Integer> values = new EnumMap<>(Value.class);
		for (Value value : Value.values()) {
			values.put(value, read(properties, value, file));
			complete &= properties.containsKey(value.key());
		}
		String damage = properties.getProperty(KEY_DAMAGE, DEFAULT_DAMAGE).trim();
		Settings loaded = new Settings(values, damage, readDamage(damage, file));
		// Un archivo que no se puede leer se deja como esta, para que se pueda corregir.
		if (readable && !complete)
			write(file, loaded);
		return loaded;
	}

	private static int read(Properties properties, Value value, Path file) {
		String raw = properties.getProperty(value.key());
		if (raw == null)
			return value.byDefault;
		int number;
		try {
			number = Integer.parseInt(raw.trim());
		} catch (NumberFormatException e) {
			LOGGER.warn("{}: {} no es un numero entero, se usa {}", file, value.key(), value.byDefault);
			return value.byDefault;
		}
		int clamped = value.clamp(number);
		if (clamped != number)
			LOGGER.warn("{}: {} = {} esta fuera del rango {}-{}, se usa {}", file, value.key(), number, value.min, value.max, clamped);
		return clamped;
	}

	private static Map<String, String> readDamage(String text, Path file) {
		Map<String, String> rules = new LinkedHashMap<>();
		for (String entry : text.split(",")) {
			if (entry.isBlank())
				continue;
			int equals = entry.indexOf('=');
			String rule = equals < 0 ? "" : entry.substring(equals + 1).trim().toLowerCase(Locale.ROOT);
			try {
				float number = Float.parseFloat(rule.startsWith("x") ? rule.substring(1) : rule);
				if (!(number >= 0) || Float.isInfinite(number))
					throw new NumberFormatException();
				rules.put(entry.substring(0, equals).trim(), rule);
			} catch (NumberFormatException e) {
				LOGGER.warn("{}: no se entiende \"{}\" en {}, se ignora", file, entry.trim(), KEY_DAMAGE);
			}
		}
		return Map.copyOf(rules);
	}

	private static void write(Path file, Settings settings) {
		try {
			Path parent = file.getParent();
			if (parent != null)
				Files.createDirectories(parent);
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				writer.write("# Forerunner Bridges and Barriers\n");
				for (Value value : Value.values()) {
					writer.write("\n# " + value.key() + ": " + value.about.replace("\n", "\n# ") + "\n");
					writer.write("# Range / Rango: " + value.min + "-" + value.max + ". Default / Por defecto: " + value.byDefault + ".\n");
					writer.write(value.key() + "=" + settings.values.get(value) + "\n");
				}
				writer.write("\n# " + KEY_DAMAGE + ": how much some projectiles hurt the lights, separated by commas.\n");
				writer.write("# \"mod:projectile=x2\" doubles its normal damage; \"mod:projectile=12\" makes it always 12.\n");
				writer.write("# Cuanto danan a las luces algunos proyectiles, separados por comas.\n");
				writer.write("# \"mod:proyectil=x2\" duplica su dano normal; \"mod:proyectil=12\" hace que siempre sea 12.\n");
				writer.write(KEY_DAMAGE + "=" + settings.damage + "\n");
			}
		} catch (IOException e) {
			LOGGER.warn("No se pudo guardar {}: {}", file, e.toString());
		}
	}

	/**
	 * Carpeta de configuracion del juego. Se pregunta al cargador por reflexion, para no
	 * depender de NeoForge ni de Fabric en tiempo de compilacion. Si no responde ninguno,
	 * se usa "config" relativa al directorio de trabajo, que es donde la ponen ambos.
	 */
	private static Path configDir() {
		Path dir = fabricConfigDir();
		if (dir == null)
			dir = neoForgeConfigDir();
		return dir != null ? dir : Paths.get("config");
	}

	private static Path fabricConfigDir() {
		try {
			Class<?> loader = Class.forName("net.fabricmc.loader.api.FabricLoader");
			Object instance = loader.getMethod("getInstance").invoke(null);
			return (Path) loader.getMethod("getConfigDir").invoke(instance);
		} catch (Throwable ignored) {
			return null;
		}
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static Path neoForgeConfigDir() {
		try {
			Class<?> paths = Class.forName("net.neoforged.fml.loading.FMLPaths");
			Object configDir = Enum.valueOf((Class<Enum>) paths.asSubclass(Enum.class), "CONFIGDIR");
			return (Path) paths.getMethod("get").invoke(configDir);
		} catch (Throwable ignored) {
			return null;
		}
	}
}
