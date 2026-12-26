package net.mcreator.fbab.client;

import java.util.Arrays;
import java.util.Comparator;
import java.util.Random;

/**
 * Orden en que desaparecen los pixeles de una lamina de luz que se desintegra: primero los
 * cercanos a unos centros repartidos al azar y luego los demas, de modo que los agujeros
 * crecen. El dibujo se repite sin costuras cada SIZE pixeles.
 */
final class DissolvePattern {

	private static final int SIZE = 128, SPACING = 8;
	private static final float[] ORDER = build();

	private DissolvePattern() {
	}

	/** De 0 (el primero en desaparecer) a 1. */
	static float at(int x, int y) {
		return ORDER[Math.floorMod(y, SIZE) * SIZE + Math.floorMod(x, SIZE)];
	}

	private static float[] build() {
		Random random = new Random(117);
		int count = SIZE / SPACING;
		float[] cx = new float[count * count], cy = new float[count * count], delay = new float[count * count];
		for (int i = 0; i < cx.length; i++) {
			cx[i] = (i % count + random.nextFloat()) * SPACING;
			cy[i] = (i / count + random.nextFloat()) * SPACING;
			delay[i] = random.nextFloat() * SPACING * 0.5f;
		}
		float[] time = new float[SIZE * SIZE];
		Integer[] pixels = new Integer[time.length];
		for (int i = 0; i < time.length; i++) {
			float x = i % SIZE + 0.5f, y = i / SIZE + 0.5f, best = Float.MAX_VALUE;
			for (int c = 0; c < cx.length; c++) {
				float dx = Math.abs(x - cx[c]), dy = Math.abs(y - cy[c]);
				dx = Math.min(dx, SIZE - dx);
				dy = Math.min(dy, SIZE - dy);
				best = Math.min(best, (float) Math.sqrt(dx * dx + dy * dy) + delay[c]);
			}
			// Un poco de azar por pixel para que el borde quede rasgado y no redondo.
			time[i] = best + random.nextFloat() * 1.5f;
			pixels[i] = i;
		}
		// Se guarda la posicion en el orden: asi la superficie perdida crece a ritmo constante.
		Arrays.sort(pixels, Comparator.comparingDouble(i -> time[i]));
		float[] order = new float[time.length];
		for (int i = 0; i < pixels.length; i++)
			order[pixels[i]] = i / (float) pixels.length;
		return order;
	}
}
