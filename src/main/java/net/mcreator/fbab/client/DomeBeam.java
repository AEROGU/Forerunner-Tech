package net.mcreator.fbab.client;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.mcreator.fbab.dome.Dome;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.Mth;

/**
 * El haz que alimenta un domo: sube recto desde el emisor y, cerca de la cima, se abre como un
 * embudo hasta posarse en la cupula, donde se desvanece. Es solo un dibujo: no choca ni ocupa
 * bloques. Las distancias se miden a lo largo del haz, desde el emisor.
 */
final class DomeBeam {
	/** Angulo, desde la cima, al que el embudo toca la cupula. */
	static final double RIM_ANGLE = Math.toRadians(27);
	/** Donde empieza, desde el centro del bloque emisor, y su grosor ahi. En los domos grandes engorda al subir. */
	private static final float BASE = 0.3f, BASE_WIDTH = 0.15f, WIDTH_PER_BLOCK = 0.009f;
	/** Parte del radio a la que empieza a abrirse. */
	private static final float THROAT = 0.56f;
	/** Parte del embudo hasta la que llega la tira de detras, y del tramo recto a la que empieza a afinarse. */
	private static final float BACKING = 0.14f, BACKING_TAPER = 0.55f;
	private static final float CORE_ALPHA = 0.7f, HALO_ALPHA = 0.16f, FUNNEL_ALPHA = 0.3f, PULSE_LENGTH = 1.5f;

	/** Rayos que lo recorren cuando el domo esta a punto de caer, y cada cuantos ticks cambia cada uno de sitio. */
	private static final int BOLTS = 5;
	private static final float BOLT_TICKS = 8;

	/** Longitud del tramo recto y de todo el recorrido. */
	final float straight, length;
	private final float width, throat, control, rimRadius, rimHeight;

	/** @param rim angulo al que toca la cupula: 0 es un haz recto hasta la cima, y RIM_ANGLE, el embudo abierto */
	DomeBeam(int radius, double rim) {
		width = BASE_WIDTH + radius * WIDTH_PER_BLOCK;
		throat = radius * THROAT;
		// El borde llega casi paralelo a la cupula, sin salirse de ella.
		control = radius * 0.97f;
		rimRadius = Math.max(width, (float) (radius * Math.sin(rim)));
		rimHeight = (float) (radius * Math.cos(rim)) * 0.995f;
		straight = throat - BASE;
		float funnel = 0;
		for (int i = 0; i < 16; i++) {
			float a = i / 16f, b = (i + 1) / 16f;
			funnel += Mth.sqrt(Mth.square(curve(width, width, rimRadius, b) - curve(width, width, rimRadius, a)) + Mth.square(curve(throat, control, rimHeight, b) - curve(throat, control, rimHeight, a)));
		}
		length = straight + funnel;
	}

	/** El de un tunel: choca con el techo y se abre un poco contra el. */
	DomeBeam(float height) {
		width = BASE_WIDTH + 0.05f;
		throat = Math.max(BASE + 0.1f, height - 0.9f);
		control = height - 0.05f;
		rimRadius = 0.85f;
		rimHeight = height - 0.03f;
		straight = throat - BASE;
		length = straight + 1.3f;
	}

	private static float curve(float from, float control, float to, float t) {
		return (1 - t) * (1 - t) * from + 2 * t * (1 - t) * control + t * t * to;
	}

	/** Cuanto se ha abierto a esa distancia: 0 en el tramo recto y 1 en el borde del embudo. */
	private float opening(float distance) {
		return Math.clamp((distance - straight) / (length - straight), 0, 1);
	}

	private float radiusAt(float distance) {
		return distance < straight ? Mth.lerp(Math.min(1, distance / 2), BASE_WIDTH, width) : curve(width, width, rimRadius, opening(distance));
	}

	private float heightAt(float distance) {
		return distance < straight ? BASE + distance : curve(throat, control, rimHeight, opening(distance));
	}

	/** A que distancia del emisor llega a esa altura, contada desde el centro del domo. */
	private float distanceAt(float height) {
		if (height <= BASE)
			return 0;
		if (height <= throat)
			return height - BASE;
		float distance = straight;
		while (distance < length && heightAt(distance) < height)
			distance += 0.25f;
		return Math.min(distance, length);
	}

	/** Dibuja un tramo. clear es si no tiene nada translucido delante. */
	@FunctionalInterface
	interface Part {
		void draw(float from, float to, boolean clear);
	}

	/**
	 * Lo parte por la superficie del agua: al otro lado de donde estan los ojos se ve a traves de ella.
	 *
	 * @param surface  altura del agua que cubre el emisor, desde el centro del domo, o negativo infinito si no la hay
	 * @param screened si hay otra cosa translucida delante de todo el haz
	 */
	void split(float surface, boolean eyeWet, boolean screened, Part part) {
		float wet = distanceAt(surface);
		if (screened || wet <= 0 || wet >= length) {
			part.draw(0, length, !screened && wet > 0 == eyeWet);
		} else {
			part.draw(0, wet, eyeWet);
			part.draw(wet, length, !eyeWet);
		}
	}

	/** Brillo segun la distancia recorrida. */
	@FunctionalInterface
	private interface Alpha {
		float at(float distance);
	}

	/**
	 * @param tip      hasta donde llega
	 * @param strength 1 encendido; al bajar a 0 se afina y se apaga
	 * @param pulse    distancia a la que va la onda de energia, o negativo si no hay
	 * @param front    brillo de la punta mientras avanza, de 0 a 1
	 * @param clear    si no hay nada translucido delante
	 */
	void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, float tip, float strength, float pulse, double now, float front, boolean clear) {
		submit(context, pose, eye, 0, length, tip, strength, pulse, now, front, clear);
	}

	/** Solo el tramo entre esas dos distancias. */
	void submit(LevelSubmitContext context, PoseStack pose, Vector3f eye, float from, float to, float tip, float strength, float pulse, double now, float front, boolean clear) {
		float end = Math.min(tip, to);
		if (end <= from || strength <= 0)
			return;
		TextureAtlasSprite sprite = LightSheets.sprite("light_section_animated");
		// Antes que la cupula, para que se vea a traves de ella, y sin escribir profundidad, para no taparla.
		// Si no tiene nada delante, despues de todo: si no, el agua que hay detras se pintaria encima.
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(TextureAtlas.LOCATION_BLOCKS, true), clear ? 2 : -2, clear,
				(p, buffer) -> tube(p, buffer, sprite, eye, from, end, strength, distance -> strength * (1 - Mth.square(opening(distance)))));
		Alpha extra = distance -> {
			float light = pulse < 0 ? 0 : 0.6f * Math.max(0, 1 - Math.abs(distance - pulse) / PULSE_LENGTH);
			return Math.max(light, front * LightSheets.GLOW_ALPHA * Math.max(0, 1 - (tip - distance) / LightSheets.GLOW_LENGTH));
		};
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), clear ? 3 : -1, clear, (p, buffer) -> {
			tube(p, buffer, null, eye, from, Math.min(end, straight + (length - straight) * 0.4f), 0.4f * strength, distance -> strength * CORE_ALPHA * Math.max(0, 1 - opening(distance) * 2.5f));
			tube(p, buffer, null, eye, from, end, 1.9f * strength, distance -> {
				float flicker = 0.75f + 0.25f * Mth.sin((float) (now * 0.35 % Mth.TWO_PI) - distance * 1.3f);
				float open = opening(distance), funnel = FUNNEL_ALPHA * open * (1 - open) * 4;
				return Math.min(1, strength * ((HALO_ALPHA * flicker + funnel) * (1 - open) + extra.at(distance) * (1 - 0.6f * open)));
			});
		});
	}

	/** Que el nucleo tape el agua que tenga detras, si se ve a traves de otra. */
	void submitDepth(LevelSubmitContext context, PoseStack pose, Vector3f eye, float tip, float strength) {
		LightSheets.submitDepth(context, pose, (p, buffer) -> tube(p, buffer, null, eye, 0, Math.min(tip, straight + (length - straight) * 0.4f), 0.9f * strength, distance -> 1));
	}

	/** Rayos como los de los arcos entre domos, que suben por el haz y se abren con el embudo. */
	void submitBolts(LevelSubmitContext context, PoseStack pose, Vector3f eye, LightSparks.Unrest unrest, double now, boolean clear) {
		submitBolts(context, pose, eye, 0, length, unrest, now, clear);
	}

	/** Solo el tramo entre esas dos distancias. */
	void submitBolts(LevelSubmitContext context, PoseStack pose, Vector3f eye, float from, float to, LightSparks.Unrest unrest, double now, boolean clear) {
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), clear ? 3 : -1, clear, (p, buffer) -> {
			for (int bolt = 0; bolt < BOLTS; bolt++) {
				int seed = unrest.seed() + bolt * 7919;
				double turn = now / BOLT_TICKS + bolt * 0.37;
				long place = (long) Math.floor(turn);
				Vector3f chance = DomeArcs.noise(seed, -1, place);
				// No estan todos a la vez, salvo cuando ya casi cae.
				if (chance.y > 0.2f + 0.8f * unrest.amount())
					continue;
				float age = (float) (turn - place), light = Math.min(1, Math.min(age * 6, (1 - age) * 3));
				bolt(p, buffer, eye, from, to, seed, chance.x * Mth.PI, light, 0.8f + 0.5f * unrest.amount(), now);
			}
		});
	}

	private void bolt(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, float from, float to, int seed, float angle, float light, float wild, double now) {
		float scale = width / (BASE_WIDTH + Dome.DEFAULT_RADIUS * WIDTH_PER_BLOCK), distance = eye.distance(0, Math.clamp(eye.y, BASE, rimHeight), 0);
		int pieces = Mth.ceil(length / (distance < 24 ? 0.4f : distance < 64 ? 0.7f : 1.2f));
		Vector3f before = null;
		float alphaBefore = 0;
		for (int i = 0; i <= pieces; i++) {
			float along = length * i / pieces, open = opening(along), radius = open > 0 ? radiusAt(along) : width * 0.8f;
			Vector3f point = new Vector3f(Mth.cos(angle) * radius, heightAt(along), Mth.sin(angle) * radius);
			point.add(DomeArcs.crackle(seed, i, now).mul(Math.min(1, along / 1.5f) * scale * wild * (1 + open)));
			// Sin salirse de la cupula.
			float limit = control;
			if (point.length() > limit)
				point.normalize(limit);
			float alpha = light * (1 - open * open);
			float middle = length * (i - 0.5f) / pieces;
			if (before != null && middle >= from && middle < to) {
				DomeArcs.ribbon(pose, buffer, eye, before, point, 0.15f * scale, 0.15f * scale, 0.3f * alphaBefore, 0.3f * alpha, true, false);
				DomeArcs.ribbon(pose, buffer, eye, before, point, 0.024f * scale, 0.024f * scale, 0.95f * alphaBefore, 0.95f * alpha, false, true);
			}
			before = point;
			alphaBefore = alpha;
		}
	}

	/**
	 * Lo mismo, pero solo una tira por detras del tramo recto: el agua que hay detras no se pinta encima,
	 * y el haz conserva todo su brillo y no deja un hueco al mirarlo desde arriba.
	 */
	void submitBacking(LevelSubmitContext context, PoseStack pose, Vector3f eye, float start, float limit, float tip, float strength) {
		float across = Mth.sqrt(eye.x * eye.x + eye.z * eye.z);
		if (across < 0.01f || strength <= 0 || tip <= 0)
			return;
		float awayX = -eye.x / across, awayZ = -eye.z / across, top = straight + (length - straight) * BACKING, end = Math.min(Math.min(tip, limit), top);
		if (end <= start)
			return;
		LightSheets.submitDepth(context, pose, (p, buffer) -> {
			for (float from = start; from < end;) {
				float to = Math.min(end, from + 0.25f), y0 = heightAt(from), y1 = heightAt(to);
				float r0 = Math.min(width, radiusAt(from)) * strength * backing(from, top), r1 = Math.min(width, radiusAt(to)) * strength * backing(to, top);
				float x0 = awayX * r0, z0 = awayZ * r0, x1 = awayX * r1, z1 = awayZ * r1;
				vertex(p, buffer, null, x0 - z0, y0, z0 + x0, 0, 0, 1);
				vertex(p, buffer, null, x0 + z0, y0, z0 - x0, 0, 0, 1);
				vertex(p, buffer, null, x1 + z1, y1, z1 - x1, 0, 0, 1);
				vertex(p, buffer, null, x1 - z1, y1, z1 + x1, 0, 0, 1);
				vertex(p, buffer, null, x1 - z1, y1, z1 + x1, 0, 0, 1);
				vertex(p, buffer, null, x1 + z1, y1, z1 - x1, 0, 0, 1);
				vertex(p, buffer, null, x0 + z0, y0, z0 - x0, 0, 0, 1);
				vertex(p, buffer, null, x0 - z0, y0, z0 + x0, 0, 0, 1);
				from = to;
			}
		});
	}

	/** Acaba en punta: mas arriba el haz es tan tenue que sin nada detras se veria oscuro. */
	private float backing(float distance, float top) {
		float taper = straight * BACKING_TAPER;
		return Mth.sqrt(Math.clamp((top - distance) / (top - taper), 0, 1));
	}

	/** Un tubo que sigue el haz. El grosor solo cambia el tramo recto: el embudo siempre acaba en la cupula. */
	private void tube(PoseStack.Pose pose, VertexConsumer buffer, TextureAtlasSprite sprite, Vector3f eye, float start, float tip, float thickness, Alpha alpha) {
		for (float from = start; from < tip;) {
			// Los cortes caen siempre en los mismos sitios, para que la textura no se salga de su sprite.
			float to = Math.min(tip, (float) Math.floor(from * 2 + 1e-3) / 2 + 0.5f);
			float radius0 = radiusAt(from) * Mth.lerp(opening(from), thickness, 1), radius1 = radiusAt(to) * Mth.lerp(opening(to), thickness, 1), y0 = heightAt(from), y1 = heightAt(to);
			// Un sprite por bloque de contorno, para que los pixeles no se estiren al abrirse.
			int tiles = 1 << Math.clamp(Math.round(Math.log(Mth.TWO_PI * (radius0 + radius1) / 2) / Math.log(2)), 0, 5), sides = tiles * Math.max(2, 16 / tiles);
			float v0 = 1 - from / 2 % 1, v1 = v0 - (to - from) / 2, alpha0 = alpha.at(from), alpha1 = alpha.at(to);
			for (int side = 0; side < sides && (alpha0 > 0 || alpha1 > 0); side++) {
				float a = Mth.TWO_PI * side / sides, b = Mth.TWO_PI * (side + 1) / sides;
				float ax = Mth.cos(a), az = Mth.sin(a), bx = Mth.cos(b), bz = Mth.sin(b);
				int perTile = sides / tiles;
				float u0 = side % perTile / (float) perTile, u1 = u0 + 1f / perTile;
				// De cara a quien mira, por dentro o por fuera.
				float nx = (ax + bx) / 2, nz = (az + bz) / 2;
				float mx = nx * (radius0 + radius1) / 2, my = (y0 + y1) / 2, mz = nz * (radius0 + radius1) / 2;
				boolean outside = ((eye.x - mx) * nx + (eye.z - mz) * nz) * (y1 - y0) - (eye.y - my) * (radius1 - radius0) > 0;
				if (outside) {
					vertex(pose, buffer, sprite, ax * radius1, y1, az * radius1, u0, v1, alpha1);
					vertex(pose, buffer, sprite, bx * radius1, y1, bz * radius1, u1, v1, alpha1);
					vertex(pose, buffer, sprite, bx * radius0, y0, bz * radius0, u1, v0, alpha0);
					vertex(pose, buffer, sprite, ax * radius0, y0, az * radius0, u0, v0, alpha0);
				} else {
					vertex(pose, buffer, sprite, ax * radius0, y0, az * radius0, u0, v0, alpha0);
					vertex(pose, buffer, sprite, bx * radius0, y0, bz * radius0, u1, v0, alpha0);
					vertex(pose, buffer, sprite, bx * radius1, y1, bz * radius1, u1, v1, alpha1);
					vertex(pose, buffer, sprite, ax * radius1, y1, az * radius1, u0, v1, alpha1);
				}
			}
			from = to;
		}
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, TextureAtlasSprite sprite, float x, float y, float z, float u, float v, float alpha) {
		VertexConsumer vertex = buffer.addVertex(pose, x, y, z);
		if (sprite == null) {
			LightSheets.glowing(vertex, pose, alpha);
		} else {
			vertex.setColor(255, 255, 255, Math.round(255 * alpha)).setUv(sprite.getU(u), sprite.getV(v)).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightSheets.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
		}
	}
}
