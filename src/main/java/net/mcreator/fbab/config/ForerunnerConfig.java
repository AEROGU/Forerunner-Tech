package net.mcreator.fbab.config;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Configuracion del mod. Unica fuente de verdad para los valores ajustables.
 *
 * El archivo se crea en la carpeta "config" del juego la primera vez que se lee,
 * con los valores por defecto. Se lee una sola vez por ejecucion: para aplicar un
 * cambio hay que reiniciar el juego o el servidor.
 *
 * Esta clase no la genera MCreator. Es codigo propio y no depende de NeoForge ni
 * de Fabric, para que sea identica en todas las ramas del mod.
 */
public final class ForerunnerConfig {

	/** Longitud maxima que admite la propiedad de bloque "lightpower". No se puede superar sin recompilar. */
	public static final int MAX_SUPPORTED_LIGHT_LENGTH = 128;

	/** Valor por defecto, el historico del mod. */
	public static final int DEFAULT_MAX_LIGHT_LENGTH = 40;

	private static final String FILE_NAME = "forerunner_bridges_and_barriers.properties";
	private static final String KEY_MAX_LIGHT_LENGTH = "max_light_length";
	private static final Logger LOGGER = LoggerFactory.getLogger("forerunner_bridges_and_barriers");

	private static volatile int maxLightLength = -1;

	private ForerunnerConfig() {
	}

	/**
	 * Longitud maxima, en bloques, de puentes, barreras y cables de energia.
	 * Lo llaman los procedimientos del mod.
	 */
	public static int maxLightLength() {
		int value = maxLightLength;
		if (value < 0) {
			synchronized (ForerunnerConfig.class) {
				if (maxLightLength < 0)
					maxLightLength = load();
				value = maxLightLength;
			}
		}
		return value;
	}

	/** Vuelve a leer el archivo de configuracion. */
	public static void reload() {
		synchronized (ForerunnerConfig.class) {
			maxLightLength = load();
		}
	}

	private static int load() {
		Path file = configDir().resolve(FILE_NAME);
		Properties properties = new Properties();
		if (Files.isRegularFile(file)) {
			try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
				properties.load(reader);
			} catch (IOException | IllegalArgumentException e) {
				LOGGER.warn("No se pudo leer {}, se usan los valores por defecto: {}", file, e.toString());
				return DEFAULT_MAX_LIGHT_LENGTH;
			}
		} else {
			write(file);
			return DEFAULT_MAX_LIGHT_LENGTH;
		}
		return readLength(properties, file);
	}

	private static int readLength(Properties properties, Path file) {
		String raw = properties.getProperty(KEY_MAX_LIGHT_LENGTH);
		if (raw == null)
			return DEFAULT_MAX_LIGHT_LENGTH;
		int value;
		try {
			value = Integer.parseInt(raw.trim());
		} catch (NumberFormatException e) {
			LOGGER.warn("{}: {} no es un numero entero, se usa {}", file, KEY_MAX_LIGHT_LENGTH, DEFAULT_MAX_LIGHT_LENGTH);
			return DEFAULT_MAX_LIGHT_LENGTH;
		}
		int clamped = Math.max(1, Math.min(MAX_SUPPORTED_LIGHT_LENGTH, value));
		if (clamped != value)
			LOGGER.warn("{}: {} = {} esta fuera del rango 1-{}, se usa {}", file, KEY_MAX_LIGHT_LENGTH, value, MAX_SUPPORTED_LIGHT_LENGTH, clamped);
		return clamped;
	}

	private static void write(Path file) {
		try {
			Path parent = file.getParent();
			if (parent != null)
				Files.createDirectories(parent);
			try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
				writer.write("# Forerunner Bridges and Barriers\n");
				writer.write("#\n");
				writer.write("# " + KEY_MAX_LIGHT_LENGTH + ": maximum length, in blocks, of light bridges, light barriers\n");
				writer.write("# and light power beams. Range 1-" + MAX_SUPPORTED_LIGHT_LENGTH + ", default " + DEFAULT_MAX_LIGHT_LENGTH + ".\n");
				writer.write("# Longitud maxima, en bloques, de puentes de luz, barreras de luz y haces de\n");
				writer.write("# energia luminosa. Rango 1-" + MAX_SUPPORTED_LIGHT_LENGTH + ", por defecto " + DEFAULT_MAX_LIGHT_LENGTH + ".\n");
				writer.write("#\n");
				writer.write("# Long beams load far away chunks and cost more per activation.\n");
				writer.write("# Los haces largos cargan chunks lejanos y cuestan mas por activacion.\n");
				writer.write(KEY_MAX_LIGHT_LENGTH + "=" + DEFAULT_MAX_LIGHT_LENGTH + "\n");
			}
		} catch (IOException e) {
			LOGGER.warn("No se pudo crear {}: {}", file, e.toString());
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
