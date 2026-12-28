package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.Dome;

/**
 * Arcos de energia entre los emisores de los domos que se unen. Al encenderse uno, el arco sale
 * de los que ya lo estaban, como si lo activaran ellos. Es solo un dibujo: cada emisor sigue
 * necesitando su senal.
 */
@Environment(EnvType.CLIENT)
final class DomeArcs {
	/** Ticks que tarda en llegar: unos fijos y otros por bloque. Va por delante del haz del domo que enciende. */
	private static final float GROW_TICKS = 3, GROW_TICKS_PER_BLOCK = 0.1f, FADE_TICKS = 7;
	/** Altura del arco por bloque de distancia, y la maxima. */
	private static final float RISE = 0.35f, MAX_RISE = 14;
	/** Donde nace, sobre el centro del bloque emisor. */
	private static final float BASE = 0.22f;
	private static final int STRANDS = 2;
	/** Cuanto mas atras va la tira que lo separa del agua. */
	private static final float BACKING = 0.05f;
	/** Cada cuantos ticks cambia de forma un rayo, y cuanto se aparta del centro. */
	private static final float CRACKLE_TICKS = 2.5f, CRACKLE = 0.32f;
	private static final float PULSE_SPEED = 0.9f, PULSE_GAP = 40, PULSE_LENGTH = 2;

	private static final List<Arc> ARCS = new ArrayList<>();

	/** Un domo encendido, tal como lo ve DomeRenderer. start es -1 si ya lo estaba al cargarlo; seen, cuando aparecio. */
	record End(Dome dome, double start, long seen) {
		boolean loadedNow(long ticks) {
			return start < 0 && seen == ticks;
		}
	}

	private static final class Arc {
		final End from, to;
		final double start;
		/** Los dos se encendieron a la vez: el arco sale de ambos y se cierra en medio. */
		final boolean mutual;
		final float length;
		/** Grosor: 1 en los domos normales y mas en los grandes, como el haz. */
		final float scale;
		final Vector3f span, rise;
		final int seed;
		double fading = -1;

		Arc(End from, End to, double start) {
			this.from = from;
			this.to = to;
			this.start = start;
			mutual = from.start == to.start && from.start >= 0;
			BlockPos a = from.dome.center(), b = to.dome.center();
			span = new Vector3f(b.getX() - a.getX(), b.getY() - a.getY(), b.getZ() - a.getZ());
			length = span.length();
			scale = Math.max(1, 1 + (Math.min(from.dome.radius(), to.dome.radius()) - Dome.DEFAULT_RADIUS) / 14f);
			Vector3f along = new Vector3f(span).normalize();
			// Hacia arriba, pero siempre de lado respecto al arco: dos emisores pueden estar uno encima del otro.
			rise = new Vector3f(0, 1, 0).sub(new Vector3f(along).mul(along.y));
			if (rise.length() < 0.3f)
				rise.set(1, 0, 0).sub(new Vector3f(along).mul(along.x));
			rise.normalize().mul(height(from.dome.radius(), to.dome.radius(), length));
			seed = a.hashCode() * 31 + b.hashCode();
		}

		boolean joins(End a, End b) {
			return from == a && to == b || from == b && to == a;
		}

		/** La cima queda justo por debajo de la cupula, en el hueco que comparten los dos domos. */
		private static float height(float a, float b, float distance) {
			float middle = (distance * distance + a * a - b * b) / (2 * distance), neck = a * a - middle * middle;
			float limit = distance <= Math.abs(a - b) ? Math.min(a, b) : Mth.sqrt(Math.max(0, neck));
			return Math.min(Math.min(distance * RISE, MAX_RISE), Math.max(0.6f, limit * 0.86f));
		}

		Vector3f at(float t) {
			float up = 4 * t * (1 - t);
			return new Vector3f(span.x * t + rise.x * up, span.y * t + rise.y * up + BASE, span.z * t + rise.z * up);
		}
	}

	private DomeArcs() {
	}

	static void clear() {
		ARCS.clear();
	}

	/** Pone al dia los arcos cuando cambia algun domo. Los que desaparecen con su chunk no se animan. */
	static void update(List<End> ends, long ticks) {
		Set<Arc> kept = new HashSet<>();
		for (int i = 0; i < ends.size(); i++) {
			for (int j = i + 1; j < ends.size(); j++) {
				End a = ends.get(i), b = ends.get(j);
				if (!linked(ends, a, b))
					continue;
				Arc arc = null;
				for (Arc old : ARCS) {
					if (old.fading < 0 && old.joins(a, b))
						arc = old;
				}
				if (arc == null) {
					boolean forward = a.start < b.start || a.start == b.start && a.dome.center().compareTo(b.dome.center()) < 0;
					arc = new Arc(forward ? a : b, forward ? b : a, a.loadedNow(ticks) || b.loadedNow(ticks) ? -1 : ticks);
					ARCS.add(arc);
				}
				kept.add(arc);
			}
		}
		for (Arc arc : ARCS) {
			if (arc.fading < 0 && !kept.contains(arc))
				arc.fading = ticks;
		}
	}

	/** Un domo que se descarga con su chunk se lleva sus arcos sin mas. */
	static void forget(Dome dome) {
		ARCS.removeIf(arc -> arc.from.dome.equals(dome) || arc.to.dome.equals(dome));
	}

	static void tick(long ticks) {
		ARCS.removeIf(arc -> arc.fading >= 0 && ticks - arc.fading >= FADE_TICKS);
	}

	/** Si sus campos se unen y no hay otro emisor a medio camino por el que ya pasa la energia. */
	private static boolean linked(List<End> ends, End a, End b) {
		if (!a.dome.overlaps(b.dome))
			return false;
		double distance = a.dome.center().distSqr(b.dome.center());
		for (End c : ends) {
			if (c != a && c != b && c.dome.overlaps(a.dome) && c.dome.overlaps(b.dome) && c.dome.center().distSqr(a.dome.center()) < distance && c.dome.center().distSqr(b.dome.center()) < distance)
				return false;
		}
		return true;
	}

	static void render(LevelSubmitContext context, double now, Vec3 camera) {
		PoseStack pose = context.poseStack();
		for (Arc arc : ARCS) {
			float grown = arc.start < 0 ? 1 : (float) Math.min(1, (now - arc.start) / (GROW_TICKS + arc.length * GROW_TICKS_PER_BLOCK));
			float strength = arc.fading < 0 ? 1 : (float) (1 - (now - arc.fading) / FADE_TICKS);
			if (grown <= 0 || strength <= 0)
				continue;
			BlockPos origin = arc.from.dome.center();
			double x = origin.getX() + 0.5 - camera.x, y = origin.getY() + 0.5 - camera.y, z = origin.getZ() + 0.5 - camera.z;
			Vector3f eye = new Vector3f((float) -x, (float) -y, (float) -z);
			pose.pushPose();
			pose.translate(x, y, z);
			// Como el haz: antes que la cupula, para que se vea a traves de ella, salvo desde dentro.
			Vector3f top = arc.at(0.5f);
			ClientLevel level = Minecraft.getInstance().level;
			boolean screened = LightSheets.isScreened(level, camera, Vec3.atCenterOf(origin).add(top.x, top.y, top.z), null), eyeWet = DomeRenderer.isEyeWet();
			// Lo que sale de un emisor sumergido, hasta la superficie, esta al otro lado de ella.
			BlockPos other = arc.to.dome.center();
			float near = DomeRenderer.waterOver(level, origin, MAX_RISE), far = DomeRenderer.waterOver(level, other, MAX_RISE) + other.getY() - origin.getY();
			for (boolean wet : new boolean[] {false, true}) {
				if (wet && near == Float.NEGATIVE_INFINITY && far == Float.NEGATIVE_INFINITY)
					continue;
				boolean clear = !screened && wet == eyeWet;
				Shown shown = (t, height) -> height < (t < 0.5f ? near : far) == wet;
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), clear ? 3 : -1, clear, (p, buffer) -> draw(p, buffer, arc, eye, grown, strength, now, false, shown));
				// Y como el haz, con una tira por detras para que el agua del fondo no lo apague.
				if (!clear)
					LightSheets.submitDepth(context, pose, (p, buffer) -> draw(p, buffer, arc, eye, grown, strength, now, true, shown));
			}
			pose.popPose();
		}
	}

	/** Que trozos tocan, segun por donde van, de 0 a 1, y su altura. */
	@FunctionalInterface
	private interface Shown {
		boolean test(float t, float height);
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Arc arc, Vector3f eye, float grown, float strength, double now, boolean backing, Shown shown) {
		if (arc.mutual && grown < 1) {
			draw(pose, buffer, arc, eye, 0, grown / 2, grown / 2, strength, now, backing, shown);
			draw(pose, buffer, arc, eye, 1 - grown / 2, 1, 1 - grown / 2, strength, now, backing, shown);
		} else {
			draw(pose, buffer, arc, eye, 0, grown, grown < 1 ? grown : -1, strength, now, backing, shown);
		}
	}

	/** Solo lo mas brillante, un poco por detras de donde se dibuja: es para la profundidad. */
	private static void back(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, Vector3f a, Vector3f b, float width) {
		Vector3f from = new Vector3f(a).sub(eye).normalize(BACKING).add(a), to = new Vector3f(b).sub(eye).normalize(BACKING).add(b);
		ribbon(pose, buffer, eye, from, to, width, width, 1, 1, false, true);
	}

	/** El tramo del arco entre dos puntos, de 0 a 1. front es donde va la punta que avanza, o negativo si ya ha llegado. */
	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Arc arc, Vector3f eye, float from, float to, float front, float strength, double now, boolean backing, Shown shown) {
		// De lejos no se distinguen los quiebros.
		float distance = Math.min(eye.distance(arc.at(0)), Math.min(eye.distance(arc.at(0.5f)), eye.distance(arc.at(1))));
		int pieces = Math.max(8, Math.min(120, (int) (arc.length * (distance < 24 ? 2.5f : distance < 64 ? 1.5f : 0.8f))));
		int first = (int) (from * pieces), last = Math.min(pieces, Mth.ceil(to * pieces));
		float pulse = arc.start < 0 || now - arc.start > 20 ? (float) (now * PULSE_SPEED % (arc.length + PULSE_GAP)) : -10;
		float time = (float) (now * 0.4 % Mth.TWO_PI);
		for (int strand = -1; strand < STRANDS; strand++) {
			Vector3f before = null;
			float lightBefore = 0;
			for (int i = first; i <= last; i++) {
				float t = Math.clamp(i / (float) pieces, from, to);
				Vector3f point = arc.at(t);
				float ends = Math.min(1, Math.min(t, 1 - t) * arc.length / 1.5f);
				if (strand >= 0)
					point.add(crackle(arc.seed + strand * 7919, i, now).mul(ends * arc.scale * (2 - strength)));
				float light = Math.max(0, 1 - Math.abs(t * arc.length - pulse) / PULSE_LENGTH);
				if (front >= 0)
					light = Math.max(light, Math.max(0, 1 - Math.abs(t - front) * arc.length / 2.5f));
				if (before != null && !shown.test(t, (before.y + point.y) / 2)) {
					before = point;
					lightBefore = light;
					continue;
				}
				if (before != null && backing) {
					back(pose, buffer, eye, before, point, strand < 0 ? arc.scale * 0.035f * strength : 0.016f * arc.scale);
				} else if (before != null) {
					if (strand < 0) {
						float flicker = 0.85f + 0.15f * Mth.sin(time + i * 0.9f);
						ribbon(pose, buffer, eye, before, point, arc.scale * (0.2f + 0.16f * lightBefore), arc.scale * (0.2f + 0.16f * light), strength * (0.26f * flicker + 0.5f * lightBefore), strength * (0.26f * flicker + 0.5f * light), true, false);
						ribbon(pose, buffer, eye, before, point, arc.scale * (0.035f + 0.035f * lightBefore) * strength, arc.scale * (0.035f + 0.035f * light) * strength, strength * 0.85f, strength * 0.85f, false, true);
					} else {
						ribbon(pose, buffer, eye, before, point, 0.016f * arc.scale, 0.016f * arc.scale, strength * (0.55f + 0.4f * lightBefore), strength * (0.55f + 0.4f * light), false, true);
					}
				}
				before = point;
				lightBefore = light;
			}
		}
	}

	/** Cuanto se aparta un rayo en ese quiebro. Salta de una forma a otra, pero sin parpadear del todo. */
	static Vector3f crackle(int seed, int joint, double now) {
		double step = now / CRACKLE_TICKS + (seed & 15) / 16.0;
		long shape = (long) Math.floor(step);
		float blend = Math.clamp((float) (step - shape) * 2 - 1, 0, 1);
		return noise(seed, joint, shape).lerp(noise(seed, joint, shape + 1), blend).mul(CRACKLE);
	}

	static Vector3f noise(int seed, int joint, long shape) {
		long bits = (seed * 341873128712L + joint * 132897987541L) ^ shape * 0x9E3779B97F4A7C15L;
		bits = (bits ^ bits >>> 30) * 0xBF58476D1CE4E5B9L;
		bits = (bits ^ bits >>> 27) * 0x94D049BB133111EBL;
		bits ^= bits >>> 31;
		return new Vector3f((bits & 1023) / 511.5f - 1, (bits >> 10 & 1023) / 511.5f - 1, (bits >> 20 & 1023) / 511.5f - 1);
	}

	/** Una cinta entre dos puntos, siempre de cara a quien mira. soft la desvanece hacia los bordes. */
	static void ribbon(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, Vector3f a, Vector3f b, float widthA, float widthB, float alphaA, float alphaB, boolean soft, boolean white) {
		Vector3f side = new Vector3f(eye).sub(a).cross(new Vector3f(b).sub(a));
		if (side.lengthSquared() < 1e-8f)
			return;
		side.normalize();
		if (soft) {
			quad(pose, buffer, a, b, side, 0, 0, widthA, widthB, alphaA, alphaB, 0, 0, white);
			quad(pose, buffer, a, b, side, -widthA, -widthB, 0, 0, 0, 0, alphaA, alphaB, white);
		} else {
			quad(pose, buffer, a, b, side, -widthA, -widthB, widthA, widthB, alphaA, alphaB, alphaA, alphaB, white);
		}
	}

	private static void quad(PoseStack.Pose pose, VertexConsumer buffer, Vector3f a, Vector3f b, Vector3f side, float a0, float b0, float a1, float b1, float alphaA0, float alphaB0, float alphaA1, float alphaB1, boolean white) {
		vertex(pose, buffer, a, side, a0, alphaA0, white);
		vertex(pose, buffer, b, side, b0, alphaB0, white);
		vertex(pose, buffer, b, side, b1, alphaB1, white);
		vertex(pose, buffer, a, side, a1, alphaA1, white);
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, Vector3f point, Vector3f side, float offset, float alpha, boolean white) {
		VertexConsumer vertex = buffer.addVertex(pose, point.x + side.x * offset, point.y + side.y * offset, point.z + side.z * offset);
		LightSheets.glowing(vertex, pose, Math.min(1, alpha));
		if (white)
			vertex.setColor(225, 255, 255, Math.round(255 * Math.min(1, alpha)));
	}
}
