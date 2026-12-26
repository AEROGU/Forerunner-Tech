package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.procedures.IsEmittedBlockProcedure;

/**
 * Los dos extremos de los puentes y las barreras encendidos, con los efectos de los domos.
 *
 * Donde la luz sale del emisor o choca con algo lleva un brillo que sube y baja, como en
 * DomeContact. Si acaba en el aire es que ha perdido la fuerza: los ultimos bloques se hacen
 * transparentes poco a poco y el borde ondula, como en DomeFade. Siguen siendo solidos, y los
 * dibuja LightSheetModel en la malla del chunk: asi el juego los ordena con el agua que tengan
 * detras. Aqui solo se dibuja el brillo.
 */
@Environment(EnvType.CLIENT)
final class LightEnds {
	enum End {
		/** Se encuentra con otra luz igual, o no se sabe que hay delante. */
		NONE, CONTACT, FADE
	}

	/** Bloques en que se desvanece, y la opacidad de la que parte el ultimo para llegar a cero. */
	private static final int LENGTH = 5;
	private static final float LAST_ALPHA = 0.25f;
	/** Grosor y brillo del borde que ondula. */
	private static final float EDGE = 1.4f, EDGE_ALPHA = 0.6f;
	/** Ticks en que aparecen los efectos al terminar de formarse la luz. */
	private static final float APPEAR_TICKS = 10;
	private static final double GLOW_RANGE = 80;

	/** Bloques que se estan desvaneciendo. Lo consultan los hilos que construyen los chunks. */
	private static final Map<Long, Fade> FADED = new ConcurrentHashMap<>();

	/** Cuanto le queda por avanzar a la luz al salir de un bloque, de los que tarda en desvanecerse. */
	record Fade(int remaining, int length) {
		/** Opacidad en un punto del bloque; z va de 0, por donde sale la luz, a 1. */
		float alpha(float z) {
			// Suave al empezar, para que no se vea donde empieza. El ultimo bloque se apaga bajo el borde.
			float left = Math.clamp(Math.max(1, remaining + z) / length, 0, 1), alpha = LAST_ALPHA + (1 - LAST_ALPHA) * left * left * (3 - 2 * left);
			return remaining == 0 ? alpha * z : alpha;
		}
	}

	private LightEnds() {
	}

	@Nullable
	static Fade fadeAt(BlockPos pos) {
		return FADED.get(pos.asLong());
	}

	static void clear() {
		FADED.clear();
	}

	/** Mira en que acaba la luz de un emisor. Se llama cada vez que se mide. */
	static void update(ClientLevel level, LightPulses.Beam beam) {
		BlockPos ahead = beam.emitter.relative(beam.facing, beam.total + 1);
		End end = End.NONE;
		if (beam.total > 0 && level.isLoaded(ahead)) {
			BlockState state = level.getBlockState(ahead);
			if (!state.is(beam.shape.light()))
				end = IsEmittedBlockProcedure.execute(state) || state.is(DomeContent.FIELD) || !state.getCollisionShape(level, ahead).isEmpty() ? End.CONTACT : End.FADE;
		}
		if (end == beam.end && beam.total == beam.endsAt)
			return;
		int oldFirst = beam.end == End.FADE ? firstFaded(beam.endsAt) : beam.endsAt, oldLast = beam.endsAt;
		forget(beam);
		beam.end = end;
		beam.endsAt = beam.total;
		if (end == End.FADE) {
			for (int cell = firstFaded(beam.total); cell < beam.total; cell++)
				FADED.put(beam.cell(cell).asLong(), new Fade(beam.total - cell - 1, Math.min(LENGTH, beam.total)));
			redraw(level, beam, firstFaded(beam.total), beam.total);
		}
		redraw(level, beam, oldFirst, oldLast);
	}

	private static int firstFaded(int total) {
		return Math.max(0, total - LENGTH);
	}

	static void forget(LightPulses.Beam beam) {
		if (beam.end == End.FADE) {
			for (int cell = firstFaded(beam.endsAt); cell < beam.endsAt; cell++)
				FADED.remove(beam.cell(cell).asLong());
		}
		beam.end = End.NONE;
	}

	private static void redraw(ClientLevel level, LightPulses.Beam beam, int first, int end) {
		if (first >= end)
			return;
		SectionPos a = SectionPos.of(beam.cell(first)), b = SectionPos.of(beam.cell(end - 1));
		level.setSectionRangeDirty(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z()), Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z()));
	}

	/** Un haz listo para dibujar: la luz avanza hacia -Z y su primera celda ocupa z = 0..1. */
	private record Drawn(LightPulses.Beam beam, PoseStack.Pose pose, int startStrips, int endStrips, float strength, float appeared) {
	}

	static void render(LevelSubmitContext context, ClientLevel level, Iterable<LightPulses.Beam> beams, Vec3 camera, double now) {
		PoseStack pose = context.poseStack();
		List<Drawn> glowing = new ArrayList<>(), clear = new ArrayList<>(), veiled = new ArrayList<>();
		for (LightPulses.Beam beam : beams) {
			if (beam.total == 0)
				continue;
			if (LightSheets.isHidden(beam.cell(beam.total - 1))) {
				beam.formed = -1;
				continue;
			}
			if (beam.formed < 0)
				beam.formed = now;
			double distance = Math.sqrt(beam.distanceSquared(camera));
			if (distance >= GLOW_RANGE)
				continue;
			pose.pushPose();
			pose.translate(beam.emitter.getX() - camera.x + 0.5, beam.emitter.getY() - camera.y + 0.5, beam.emitter.getZ() - camera.z + 0.5);
			pose.mulPose(new Matrix4f().rotation(beam.rotation));
			pose.translate(-0.5, -0.5, -1.5);
			Drawn drawn = new Drawn(beam, pose.last().copy(), stripsAt(beam, 0, camera), stripsAt(beam, beam.total, camera), (float) Math.clamp((GLOW_RANGE - distance) / 16, 0, 1), (float) Math.clamp((now - beam.formed) / APPEAR_TICKS, 0, 1));
			pose.popPose();
			glowing.add(drawn);
			if (beam.end == End.FADE)
				(LightSheets.isVeiled(level, camera, Vec3.atCenterOf(beam.cell(beam.total - 1)), null) ? veiled : clear).add(drawn);
		}
		if (glowing.isEmpty())
			return;
		// Todos juntos: hay un solo dibujo aunque haya cientos de emisores.
		context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), (p, buffer) -> {
			for (Drawn drawn : glowing)
				contacts(drawn.pose, buffer, drawn, now);
		});
		submitEdges(context, pose, clear, true, now);
		submitEdges(context, pose, veiled, false, now);
	}

	private static void submitEdges(LevelSubmitContext context, PoseStack pose, List<Drawn> beams, boolean afterWater, double now) {
		if (!beams.isEmpty())
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, afterWater, (p, buffer) -> {
				for (Drawn drawn : beams)
					edge(drawn.pose, buffer, drawn, now);
			});
	}

	/** En cuantas tiras se divide el borde: de lejos no se distingue la ondulacion. */
	private static int stripsAt(LightPulses.Beam beam, int cell, Vec3 camera) {
		double distance = Math.sqrt(beam.cell(cell).distToCenterSqr(camera));
		return distance < 20 ? 6 : distance < 48 ? 3 : 1;
	}

	private static float across(LightShape.Plane plane, int strip, int strips) {
		return plane.from() + (plane.to() - plane.from()) * strip / strips;
	}

	/** El brillo donde la luz sale del emisor y donde choca. */
	private static void contacts(PoseStack.Pose pose, VertexConsumer buffer, Drawn drawn, double now) {
		LightPulses.Beam beam = drawn.beam;
		float strength = drawn.strength * drawn.appeared;
		for (int i = 0; i < beam.hidden.length; i++) {
			LightShape.Plane plane = beam.shape.planes.get(i);
			if (plane.inner() || plane.edge())
				continue;
			boolean[] hidden = beam.hidden[i];
			if (hidden == null || hidden.length > 0 && !hidden[0]) {
				for (int strip = 0; strip < drawn.startStrips; strip++)
					contact(pose, buffer, beam, plane, across(plane, strip, drawn.startStrips), across(plane, strip + 1, drawn.startStrips), -beam.shape.emitterLight, 1, strength, now);
			}
			if (beam.end != End.CONTACT || endHidden(beam, hidden))
				continue;
			for (int strip = 0; strip < drawn.endStrips; strip++)
				contact(pose, buffer, beam, plane, across(plane, strip, drawn.endStrips), across(plane, strip + 1, drawn.endStrips), beam.total, -1, strength, now);
		}
	}

	/** El borde que ondula donde la luz se queda sin fuerza. */
	private static void edge(PoseStack.Pose pose, VertexConsumer buffer, Drawn drawn, double now) {
		LightPulses.Beam beam = drawn.beam;
		for (int i = 0; i < beam.hidden.length; i++) {
			LightShape.Plane plane = beam.shape.planes.get(i);
			if (plane.inner() || plane.edge() || endHidden(beam, beam.hidden[i]))
				continue;
			for (int strip = 0; strip < drawn.endStrips; strip++) {
				float s0 = across(plane, strip, drawn.endStrips), s1 = across(plane, strip + 1, drawn.endStrips);
				float end0 = beam.total - drawn.appeared * limitAt(beam, plane, s0, now), end1 = beam.total - drawn.appeared * limitAt(beam, plane, s1, now);
				band(pose, buffer, beam, plane, s0, s1, end0, end1, end0 - EDGE, end1 - EDGE, EDGE_ALPHA * drawn.strength * drawn.appeared, 0);
			}
		}
	}

	private static boolean endHidden(LightPulses.Beam beam, @Nullable boolean[] hidden) {
		return hidden != null && (hidden.length < beam.total || hidden[beam.total - 1]);
	}

	/** El brillo junto a un extremo, hasta la cresta; way es hacia donde se aleja de el. */
	private static void contact(PoseStack.Pose pose, VertexConsumer buffer, LightPulses.Beam beam, LightShape.Plane plane, float s0, float s1, float at, int way, float strength, double now) {
		float height0 = DomeContact.heightAt(beam.x(plane, s0), beam.y(plane, s0), now), height1 = DomeContact.heightAt(beam.x(plane, s1), beam.y(plane, s1), now);
		float half = DomeContact.CREST / 2, base = DomeContact.ALPHA * DomeContact.BASE * strength, crest = DomeContact.ALPHA * strength;
		float low0 = Math.max(0.02f, height0 - half), low1 = Math.max(0.02f, height1 - half);
		band(pose, buffer, beam, plane, s0, s1, at, at, at + way * low0, at + way * low1, base, crest);
		band(pose, buffer, beam, plane, s0, s1, at + way * low0, at + way * low1, at + way * (height0 + half), at + way * (height1 + half), crest, 0);
	}

	/** Una franja de brillo entre dos lineas que cruzan la cara, medidas en bloques desde el emisor. */
	private static void band(PoseStack.Pose pose, VertexConsumer buffer, LightPulses.Beam beam, LightShape.Plane plane, float s0, float s1, float a0, float a1, float b0, float b1, float alphaA, float alphaB) {
		// Las esquinas van de menor a mayor z, y la luz avanza hacia -Z.
		boolean swap = a0 + a1 < b0 + b1, flip = LightSheets.flipped(plane.face());
		float far0 = swap ? b0 : a0, far1 = swap ? b1 : a1, near0 = swap ? a0 : b0, near1 = swap ? a1 : b1, far = swap ? alphaB : alphaA, near = swap ? alphaA : alphaB;
		for (int turn = 0; turn < (beam.shape == LightShape.SOFT_BARRIER ? 2 : 1); turn++, flip = !flip) {
			for (int c = 0; c < 4; c++) {
				int corner = flip ? 3 - c : c;
				float along = corner == 0 ? far0 : corner == 1 ? near0 : corner == 2 ? near1 : far1;
				LightSheets.glowing(LightSheets.vertex(pose, buffer, plane, corner < 2 ? s0 : s1, LightSheets.GLOW_OFFSET, 1 - along), pose, corner == 1 || corner == 2 ? near : far);
			}
		}
	}

	/** Bloques que le faltan al borde para llegar al final: avanza a empujones, un poco mas alla, y retrocede. */
	private static float limitAt(LightPulses.Beam beam, LightShape.Plane plane, float s, double now) {
		double x = beam.x(plane, s), y = beam.y(plane, s);
		double waves = Math.sin(1.9 * x + 1.6 * y + now * 0.23) + Math.sin(2.3 * y - 2.7 * x - now * 0.17), push = 0.5 + 0.5 * Math.sin(now * 0.11 + 0.35 * (x - y));
		return (float) (0.1 - 0.3 * push * push + 0.15 * waves);
	}
}
