package net.mcreator.fbab.compat;

import net.minecraft.util.TriState;

/** Cara que se puede cambiar antes de dibujarla. NeoForge solo tiene un brillo propio por cara, no uno por esquina. */
public interface MutableQuadView {
	float posByIndex(int vertex, int axis);

	float u(int vertex);

	float v(int vertex);

	int color(int vertex);

	MutableQuadView uv(int vertex, float u, float v);

	MutableQuadView color(int vertex, int color);

	/** Luz propia de esa esquina, o 0 si solo recibe la del mundo. */
	int lightmap(int vertex);

	boolean emissive();

	TriState ambientOcclusion();

	MutableQuadView ambientOcclusion(TriState shade);
}
