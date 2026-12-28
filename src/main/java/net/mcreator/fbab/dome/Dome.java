package net.mcreator.fbab.dome;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;

import it.unimi.dsi.fastutil.longs.LongArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/**
 * Un domo encendido: una esfera de bloques alrededor de su emisor.
 *
 * Es la geometria que comparten el servidor, que coloca el campo, y el cliente, que lo
 * dibuja. Varios domos que se tocan forman uno solo: el campo es el borde de la union.
 */
public record Dome(BlockPos center, int radius) {
	/** 32 bloques de radio son 64 de lado a lado: una aldea pequena. */
	public static final int MIN_RADIUS = 4, MAX_RADIUS = 32, DEFAULT_RADIUS = 8;

	public static final Codec<Dome> CODEC = RecordCodecBuilder
			.create(instance -> instance.group(BlockPos.CODEC.fieldOf("center").forGetter(Dome::center), Codec.intRange(MIN_RADIUS, MAX_RADIUS).fieldOf("radius").forGetter(Dome::radius)).apply(instance, Dome::new));

	private static final Direction[] DIRECTIONS = Direction.values();
	private static final Map<Integer, long[]> SHELLS = new ConcurrentHashMap<>();

	public static int clampRadius(int radius) {
		return Math.clamp(radius, MIN_RADIUS, MAX_RADIUS);
	}

	/** Ticks que tarda el haz del emisor en llegar arriba. */
	public static int beamTicks(int radius) {
		return 5 + radius / 4;
	}

	/** Ticks que tarda en formarse entero: primero sube el haz y despues el campo baja desde la cima. */
	public static int formTicks(int radius) {
		return beamTicks(radius) + 14 + radius * 7 / 5;
	}

	/** Ticks que se sobrecalienta antes de evaporar el agua de dentro. */
	public static final int HEAT_TICKS = 60;

	/** Ticks que tarda en llegar del emisor a la cupula la onda que evapora el agua. */
	public static int burstTicks(int radius) {
		return 4 + radius / 6;
	}

	/** Hasta donde ha bajado el campo: angulo desde la cima, de 0 a PI. Va acelerando, como algo que se derrama. */
	public static double frontAngle(double age, int radius) {
		double progress = Math.clamp((age - beamTicks(radius)) / (formTicks(radius) - beamTicks(radius)), 0, 1);
		return Math.PI * progress * (0.6 + 0.4 * progress);
	}

	public boolean contains(int x, int y, int z) {
		return within(x - center.getX(), y - center.getY(), z - center.getZ(), radius);
	}

	/** Si sus campos se tocan, los dos domos se unen. */
	public boolean overlaps(Dome other) {
		double reach = radius + other.radius + 1;
		return center.distSqr(other.center) <= reach * reach;
	}

	private static boolean within(int dx, int dy, int dz, int radius) {
		// (radio + 0,5) al cuadrado, sin decimales.
		return dx * dx + dy * dy + dz * dz <= radius * radius + radius;
	}

	/** Posiciones del borde de una esfera suelta, relativas a su centro y ordenadas de arriba abajo. */
	public static long[] shell(int radius) {
		return SHELLS.computeIfAbsent(radius, r -> {
			LongArrayList cells = new LongArrayList();
			for (int dy = r; dy >= -r; dy--) {
				for (int dx = -r; dx <= r; dx++) {
					for (int dz = -r; dz <= r; dz++) {
						if (!within(dx, dy, dz, r))
							continue;
						for (Direction side : DIRECTIONS) {
							if (!within(dx + side.getStepX(), dy + side.getStepY(), dz + side.getStepZ(), r)) {
								cells.add(BlockPos.asLong(dx, dy, dz));
								break;
							}
						}
					}
				}
			}
			return cells.toLongArray();
		});
	}

	/** Si en esa posicion va campo: esta dentro de algun domo y pegada a una posicion que no esta en ninguno. */
	public static boolean isShell(Collection<Dome> domes, int x, int y, int z) {
		if (!containsAny(domes, x, y, z))
			return false;
		for (Direction side : DIRECTIONS) {
			if (!containsAny(domes, x + side.getStepX(), y + side.getStepY(), z + side.getStepZ()))
				return true;
		}
		return false;
	}

	private static boolean containsAny(Collection<Dome> domes, int x, int y, int z) {
		for (Dome dome : domes) {
			if (dome.contains(x, y, z))
				return true;
		}
		return false;
	}
}
