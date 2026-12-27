package net.mcreator.fbab.client;

import it.unimi.dsi.fastutil.longs.Long2FloatMap;
import it.unimi.dsi.fastutil.longs.Long2FloatOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.core.BlockPos;

import net.mcreator.fbab.dome.DomeReach;

/**
 * Los lados por los que el campo se corta de golpe: junto a ellos hay sitio libre al que no llega,
 * como bajo un techo. Los bloques forman ahi una escalera; esto dice a que distancia esta de cada
 * punto un borde suave que pasa por el medio de los escalones.
 */
@Environment(EnvType.CLIENT)
final class DomeBorder {
	/** Cuantas veces se suaviza, y desde que distancia el campo se ve entero, en bloques. */
	private static final int PASSES = 3;
	static final float REACH = 2.2f;
	static final float MAX = 5;
	private static final float OUTSIDE = 1.4f;
	private static final float PER_LOGIT = 0.9f;
	/** Por debajo de THIN, el campo es una tira de uno o dos bloques, que al suavizarla desapareceria. */
	private static final float THIN = 0.85f, THIN_RANGE = 0.3f, THIN_INSIDE = 2, THIN_OUTSIDE = -1.7f;

	private final DomeReach reach;
	/** Distancia al borde desde el centro de cada posicion, positiva donde hay campo. */
	final Long2FloatOpenHashMap distances = new Long2FloatOpenHashMap();

	DomeBorder(DomeReach reach) {
		this.reach = reach;
		distances.defaultReturnValue(Float.NaN);
		LongSet near = new LongOpenHashSet();
		for (long cell : reach.energy().keySet()) {
			if (!isReached(cell))
				continue;
			for (int side = 0; side < 27; side++) {
				long other = neighbor(cell, side);
				if (isEmpty(other)) {
					near.add(cell);
					near.add(other);
				}
			}
		}
		if (near.isEmpty())
			return;
		LongSet last = near;
		for (int i = 0; i < PASSES; i++) {
			LongSet next = new LongOpenHashSet();
			for (long cell : last) {
				for (int side = 0; side < 27; side++) {
					long other = neighbor(cell, side);
					if (isFree(other) && !near.contains(other))
						next.add(other);
				}
			}
			near.addAll(next);
			last = next;
		}
		// Parte de campo que hay alrededor. El terreno no cuenta, ni deja que se mezcle lo de sus dos lados.
		Long2FloatOpenHashMap share = new Long2FloatOpenHashMap(near.size());
		for (long cell : near)
			share.put(cell, isReached(cell) ? 1 : 0);
		for (int i = 0; i < PASSES; i++) {
			Long2FloatOpenHashMap next = new Long2FloatOpenHashMap(near.size());
			for (long cell : near) {
				float sum = 0;
				int count = 0;
				for (int side = 0; side < 27; side++) {
					long other = neighbor(cell, side);
					if (share.containsKey(other)) {
						sum += share.get(other);
						count++;
					} else if (isFree(other)) {
						sum += isReached(other) ? 1 : 0;
						count++;
					}
				}
				next.put(cell, sum / count);
			}
			share = next;
		}
		Long2FloatOpenHashMap widest = share;
		for (int i = 0; i < 2; i++) {
			Long2FloatOpenHashMap next = new Long2FloatOpenHashMap(near.size());
			for (long cell : near) {
				float most = 0;
				for (int side = 0; side < 27; side++)
					most = Math.max(most, widest.get(neighbor(cell, side)));
				next.put(cell, most);
			}
			widest = next;
		}
		for (Long2FloatMap.Entry entry : share.long2FloatEntrySet()) {
			long cell = entry.getLongKey();
			float part = entry.getFloatValue(), thin = Math.clamp((THIN - widest.get(cell)) / THIN_RANGE, 0, 1);
			float smooth = part <= 0 ? -MAX : part >= 1 ? MAX : Math.clamp(PER_LOGIT * (float) Math.log(part / (1 - part)), -MAX, MAX);
			distances.put(cell, smooth + ((isReached(cell) ? THIN_INSIDE : THIN_OUTSIDE) - smooth) * thin);
		}
	}

	private static long neighbor(long cell, int side) {
		return BlockPos.offset(cell, side % 3 - 1, side / 3 % 3 - 1, side / 9 - 1);
	}

	private boolean isReached(long cell) {
		return reach.energy().get(cell) >= DomeReach.FLOOR;
	}

	private boolean isFree(long cell) {
		return reach.isShell(cell) && !reach.isSolid(cell);
	}

	private boolean isEmpty(long cell) {
		return isFree(cell) && !isReached(cell);
	}

	/** Las posiciones con un borde tan cerca que lo dibuja DomeFade. */
	void addCells(LongSet cells) {
		for (Long2FloatMap.Entry entry : distances.long2FloatEntrySet()) {
			if (entry.getFloatValue() < REACH && entry.getFloatValue() > -REACH)
				cells.add(entry.getLongKey());
		}
	}

	/** Si esa posicion esta a menos de dos bloques de donde acaba el campo. */
	boolean isNear(long cell) {
		return distances.get(cell) > -2;
	}

	/** Distancia de un punto de la superficie al borde: positiva dentro del campo, MAX si no se corta en ningun sitio y NaN si ahi no se sabe. */
	float at(BlockPos center, DomeFade.Around near, DomeMesh.Vertex p) {
		if (distances.isEmpty())
			return MAX;
		int x = Math.round(p.x()), y = Math.round(p.y()), z = Math.round(p.z());
		float sum = 0, total = 0;
		for (int side = 0; side < 27; side++) {
			int cx = x + side % 3 - 1, cy = y + side / 3 % 3 - 1, cz = z + side / 9 - 1;
			float weight = 1.6f - (float) Math.sqrt((cx - p.x()) * (cx - p.x()) + (cy - p.y()) * (cy - p.y()) + (cz - p.z()) * (cz - p.z()));
			if (weight <= 0)
				continue;
			float distance = near.at(cx, cy, cz);
			// Lo que haya encima de un techo no cuenta.
			if (Float.isNaN(distance) || cy > y && reach.isSolid(BlockPos.asLong(center.getX() + cx, center.getY() + y, center.getZ() + cz)))
				continue;
			// Fuera del campo cae mas deprisa, para que la onda se acabe antes de donde dejan de dibujarse los trozos.
			sum += (distance < 0 ? distance * OUTSIDE : distance) * weight;
			total += weight;
		}
		return total == 0 ? Float.NaN : sum / total;
	}
}
