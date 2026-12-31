package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.Direction;

/** Construye caras de bloque con las mismas llamadas que el QuadEmitter de Fabric. */
public final class QuadEmitter {
	private static final int STRIDE = 8;

	private final List<BakedQuad> quads;
	private TextureAtlasSprite sprite;
	private int[] data = new int[STRIDE * 4];
	private Direction face = Direction.UP;
	private boolean shade, corners;
	private int tint = -1;

	public QuadEmitter(List<BakedQuad> quads, TextureAtlasSprite sprite) {
		this.quads = quads;
		this.sprite = sprite;
	}

	public QuadEmitter pos(int vertex, float x, float y, float z) {
		int at = vertex * STRIDE;
		data[at] = Float.floatToRawIntBits(x);
		data[at + 1] = Float.floatToRawIntBits(y);
		data[at + 2] = Float.floatToRawIntBits(z);
		return this;
	}

	/** @param argb el juego los guarda como ABGR */
	public QuadEmitter color(int vertex, int argb) {
		data[vertex * STRIDE + 3] = argb & 0xFF00FF00 | argb >> 16 & 0xFF | (argb & 0xFF) << 16;
		return this;
	}

	public QuadEmitter uv(int vertex, float u, float v) {
		data[vertex * STRIDE + 4] = Float.floatToRawIntBits(u);
		data[vertex * STRIDE + 5] = Float.floatToRawIntBits(v);
		return this;
	}

	public QuadEmitter lightmap(int vertex, int light) {
		data[vertex * STRIDE + 6] = light;
		return this;
	}

	public QuadEmitter nominalFace(Direction face) {
		this.face = face;
		return this;
	}

	public QuadEmitter emissive(boolean emissive) {
		return this;
	}

	/** Si se oscurece segun hacia donde mira. */
	public QuadEmitter shade(boolean shade) {
		this.shade = shade;
		return this;
	}

	/** Si recibe la sombra de las esquinas. */
	public QuadEmitter ambientOcclusion(boolean corners) {
		this.corners = corners;
		return this;
	}

	public QuadEmitter sprite(TextureAtlasSprite sprite) {
		this.sprite = sprite;
		return this;
	}

	public float posByIndex(int vertex, int axis) {
		return Float.intBitsToFloat(data[vertex * STRIDE + axis]);
	}

	public int color(int vertex) {
		int abgr = data[vertex * STRIDE + 3];
		return abgr & 0xFF00FF00 | abgr >> 16 & 0xFF | (abgr & 0xFF) << 16;
	}

	public float u(int vertex) {
		return Float.intBitsToFloat(data[vertex * STRIDE + 4]);
	}

	public float v(int vertex) {
		return Float.intBitsToFloat(data[vertex * STRIDE + 5]);
	}

	public void emit() {
		quads.add(new BakedQuad(data, tint, face, sprite, shade, corners));
		data = new int[STRIDE * 4];
	}

	/** Copia esas caras con un cambio. */
	public static List<BakedQuad> edit(List<BakedQuad> quads, Consumer<QuadEmitter> change) {
		List<BakedQuad> edited = new ArrayList<>(quads.size());
		for (BakedQuad quad : quads) {
			QuadEmitter emitter = new QuadEmitter(edited, quad.getSprite());
			emitter.data = quad.getVertices().clone();
			emitter.face = quad.getDirection();
			emitter.tint = quad.getTintIndex();
			emitter.shade = quad.isShade();
			emitter.corners = quad.hasAmbientOcclusion();
			change.accept(emitter);
			emitter.emit();
		}
		return edited;
	}
}
