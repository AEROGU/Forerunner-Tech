package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientBlockEntityEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.BeaconBeamBlock;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.lift.LiftBlock;
import net.mcreator.fbab.lift.LiftBlockEntity;

/**
 * El haz de los elevadores gravitatorios: una columna violeta con vetas que suben en espiral, anillos
 * de luz y chispas. En los de techo cuelga de la base hasta el suelo. Dibuja tambien el freno de
 * emergencia. Es solo un dibujo del cliente; quien mueve a la gente es LiftBlockEntity.
 */
@Environment(EnvType.CLIENT)
public final class LiftRenderer {
	private static final int SHELL = 0x7A55FF, CORE = 0x93A6FF, RING = 0xC9B0FF, MOTE = 0xE6DCFF;
	private static final float RADIUS = (float) LiftBlockEntity.BEAM_RADIUS, CORE_RADIUS = 0.24f;
	/** Donde nace, sobre la base. */
	private static final float BASE = 0.26f;
	private static final float SHELL_ALPHA = 0.26f, CORE_ALPHA = 0.3f, RING_ALPHA = 0.6f, MOTE_ALPHA = 0.9f;
	/** Tramo de arriba en el que se desvanece. */
	private static final float FADE = 2.4f;
	private static final float RING_GAP = 2.6f, RING_SPEED = 0.16f, RING_HALF = 0.22f;
	/** Para saber que tiene delante: alto de cada tramo, cada cuantos ticks se mira y hasta que distancia. */
	private static final int SPAN = 2, LOOK_TICKS = 5;
	private static final double LOOK_DISTANCE = 64;
	private static final double NEAR = 14, FAR = 40, FARTHEST = 96, MAX_DISTANCE = 192;
	/** En los haces muy largos las chispas solo se dibujan alrededor de quien mira. */
	private static final float MOTE_WINDOW = 26;
	/** Freno de emergencia: ticks que dura, y radio de lo que protege. */
	private static final float CUSHION_TICKS = 26, CUSHION_RADIUS = 1.5f;
	/** Lo que tarda en llegar al suelo quien cae, desde que se le empieza a frenar. */
	private static final float CUSHION_LANDING = 10;

	private static final Map<LiftBlockEntity, View> VIEWS = new HashMap<>();
	private static double ticks;

	private static final class View {
		/** De 0, apagado, a 1, encendido del todo. */
		float power, lastPower, length, lastLength;
		boolean fresh = true;
		/** Por cada tramo de SPAN bloques, si tiene delante un bloque translucido. Se revisa cada pocos ticks. */
		boolean[] screened = {};
		LiftHum hum;
	}

	/** Un haz ya partido en tramos: donde se corta, con cuantos lados se dibuja cada uno y si se ve a traves de algo. */
	private record Beam(boolean hanging, float start, float tip, float fade, float[] cuts, int[] sides, boolean[] veiled) {
		int at(float height) {
			int low = 0, high = sides.length - 1;
			while (low < high) {
				int middle = (low + high + 1) >>> 1;
				if (cuts[middle] <= height)
					low = middle;
				else
					high = middle - 1;
			}
			return low;
		}

		/** Mas estrecho junto a la base. */
		float radius(float height) {
			return flare(hanging ? tip - height : height);
		}

		float fade(float height) {
			return hanging ? Math.clamp((height - start) / fade, 0, 1) : fadeOut(height, tip, fade);
		}

		/** Mas brillante junto a la base. */
		float glow(float height) {
			return 1 + 0.8f * Math.max(0, 1 - (hanging ? tip - height : height));
		}
	}

	private LiftRenderer() {
	}

	public static void register() {
		LiftBlock.screenOpener = pos -> {
			Minecraft minecraft = Minecraft.getInstance();
			if (minecraft.level != null && minecraft.level.getBlockEntity(pos) instanceof LiftBlockEntity lift)
				minecraft.gui.setScreen(new LiftScreen(lift));
		};
		ClientBlockEntityEvents.BLOCK_ENTITY_LOAD.register((entity, level) -> add(entity, false));
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> chunk.getBlockEntities().values().forEach(entity -> add(entity, true)));
		ClientTickEvents.END_LEVEL_TICK.register(LiftRenderer::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(LiftRenderer::render);
	}

	private static void add(BlockEntity entity, boolean withChunk) {
		if (entity instanceof LiftBlockEntity lift) {
			View view = VIEWS.computeIfAbsent(lift, key -> new View());
			// Los que ya estaban encendidos al cargar el mundo no vuelven a crecer.
			if (withChunk && view.fresh && lift.isActive())
				view.power = view.lastPower = 1;
		}
	}

	private static void tick(ClientLevel level) {
		ticks++;
		Minecraft minecraft = Minecraft.getInstance();
		for (Iterator<Map.Entry<LiftBlockEntity, View>> it = VIEWS.entrySet().iterator(); it.hasNext();) {
			Map.Entry<LiftBlockEntity, View> entry = it.next();
			LiftBlockEntity lift = entry.getKey();
			View view = entry.getValue();
			if (lift.isRemoved() || lift.getLevel() != level) {
				it.remove();
				continue;
			}
			lift.scan(level);
			view.lastPower = view.power;
			view.power = Math.clamp(view.power + (lift.isActive() ? 1 / 14f : -1 / 8f), 0, 1);
			view.lastLength = view.fresh ? (float) lift.beamLength() : view.length;
			view.length = view.fresh ? view.lastLength : Mth.lerp(0.3f, view.length, (float) lift.beamLength());
			view.fresh = false;
			if ((ticks + lift.getBlockPos().hashCode() % LOOK_TICKS) % LOOK_TICKS == 0)
				view.screened = screened(level, minecraft.gameRenderer.mainCamera().position(), lift.getBlockPos(), bottom(lift, view.length), view.length);
			if (lift.isActive() && minecraft.player != null && (view.hum == null || view.hum.isStopped()) && LiftHum.distance(lift, minecraft.player) < LiftHum.RANGE) {
				view.hum = new LiftHum(lift);
				minecraft.getSoundManager().play(view.hum);
			}
		}
	}

	/** Donde empieza por abajo un haz de ese largo. */
	private static double bottom(LiftBlockEntity lift, float length) {
		return lift.isHanging() ? lift.beamTop() - length : lift.getBlockPos().getY();
	}

	/** Que tramos del haz se ven a traves de cristal, agua u otra luz. */
	private static boolean[] screened(ClientLevel level, Vec3 eye, BlockPos pos, double bottom, float length) {
		if (eye.distanceToSqr(pos.getX() + 0.5, eye.y, pos.getZ() + 0.5) > LOOK_DISTANCE * LOOK_DISTANCE)
			return new boolean[0];
		boolean wet = !level.getFluidState(BlockPos.containing(eye)).isEmpty();
		boolean[] result = new boolean[Mth.ceil(length / SPAN)];
		for (int i = 0; i < result.length; i++) {
			Vec3 target = new Vec3(pos.getX() + 0.5, bottom + (i + 0.5) * SPAN, pos.getZ() + 0.5);
			if (Math.abs(target.y - eye.y) > LOOK_DISTANCE)
				continue;
			result[i] = BlockGetter.traverseBlocks(eye, target, level, (world, at) -> isScreen(world.getBlockState(at), wet) ? true : null, world -> false);
		}
		return result;
	}

	private static boolean isScreen(BlockState state, boolean wet) {
		return !state.isAir() && (LightShape.of(state) != null || state.getBlock() instanceof HalfTransparentBlock || state.getBlock() instanceof BeaconBeamBlock || state.getFluidState().isEmpty() == wet);
	}

	private static void render(LevelSubmitContext context) {
		if (VIEWS.isEmpty())
			return;
		float partial = context.levelState().worldPartialTicks;
		double now = ticks + partial;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		for (Map.Entry<LiftBlockEntity, View> entry : VIEWS.entrySet()) {
			View view = entry.getValue();
			LiftBlockEntity lift = entry.getKey();
			BlockPos pos = lift.getBlockPos();
			boolean hanging = lift.isHanging();
			float power = Mth.lerp(partial, view.lastPower, view.power), length = Mth.lerp(partial, view.lastLength, view.length), base = hanging ? 0 : BASE, full = length - base;
			double bottom = bottom(lift, length), x = pos.getX() + 0.5 - camera.x, y = bottom + base - camera.y, z = pos.getZ() + 0.5 - camera.z, far = Math.hypot(x, z);
			if (far > MAX_DISTANCE)
				continue;
			PoseStack pose = new PoseStack();
			pose.translate(x, y, z);
			Vector3f eye = new Vector3f((float) -x, (float) -y, (float) -z);
			double age = lift.getLevel() == null ? CUSHION_TICKS : lift.getLevel().getGameTime() - lift.cushioned() + partial;
			if (lift.isReserve() || age < CUSHION_TICKS) {
				boolean clear = !LightSheets.isVeiled(Minecraft.getInstance().level, camera, new Vec3(pos.getX() + 0.5, pos.getY() + 0.6, pos.getZ() + 0.5), null);
				boolean reserve = lift.isReserve();
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, clear, (p, buffer) -> drawCushion(p, buffer, eye, (float) age, reserve, now));
			}
			if (power <= 0 || full <= 0.2f)
				continue;
			// A punto de fallar, parpadea.
			LightSparks.Unrest unrest = LightSparks.unsteady().get(pos);
			// Al encenderse crece desde la base; al apagarse solo se desvanece.
			float eased = lift.isActive() ? 1 - Mth.square(1 - power) : 1, strength = Math.min(1, power * 1.6f) * (unrest == null ? 1 : unrest.opacity(now));
			int seed = pos.hashCode();
			Beam beam = hanging ? cut(true, full * (1 - eased), full, 0.5f, eye, far) : cut(false, 0, full * eased, full > lift.height() ? FADE : 0.3f, eye, far);
			// Lo que se ve a traves de un domo, de agua o de cristal va antes que ellos, o lo taparian. El resto,
			// despues, para que el agua que tiene detras no se pinte encima.
			int count = 0;
			for (int i = 0; i < beam.veiled.length; i++) {
				float middle = (beam.cuts[i] + beam.cuts[i + 1]) / 2;
				int span = (int) ((middle + base) / SPAN);
				beam.veiled[i] = span < view.screened.length && view.screened[span] || DomeRenderer.separates(camera, new Vec3(pos.getX() + 0.5, bottom + base + middle, pos.getZ() + 0.5), null);
				if (beam.veiled[i])
					count++;
			}
			if (count > 0)
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, false, (p, buffer) -> draw(p, buffer, eye, beam, strength, now, seed, true));
			if (count < beam.veiled.length)
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, true, (p, buffer) -> draw(p, buffer, eye, beam, strength, now, seed, false));
		}
	}

	/** Los de suelo se dibujan enteros con el mismo detalle; los de techo, que pueden ser muy largos, con menos cuanto mas lejos cae cada tramo. */
	private static Beam cut(boolean hanging, float start, float tip, float fade, Vector3f eye, double far) {
		List<Float> cuts = new ArrayList<>();
		List<Integer> sides = new ArrayList<>();
		cuts.add(start);
		for (float from = start; from < tip || sides.isEmpty();) {
			double distance = hanging ? Math.hypot(far, Math.max(0, Math.abs(from - eye.y) - 2)) : far;
			float step = distance > FARTHEST && hanging ? 6.4f : distance > FAR ? 2.4f : distance > NEAR ? 1.6f : 0.8f;
			// Los tramos empiezan siempre a la misma altura, para que no bailen al crecer.
			float to = hanging ? ((float) Math.floor(from / step + 1e-3) + 1) * step : from + step;
			sides.add(distance > FARTHEST && hanging ? 6 : distance > FAR ? 8 : distance > NEAR ? 12 : 20);
			from = Math.max(start, Math.min(tip, to));
			cuts.add(from);
		}
		float[] all = new float[cuts.size()];
		int[] count = new int[sides.size()];
		for (int i = 0; i < all.length; i++)
			all[i] = cuts.get(i);
		for (int i = 0; i < count.length; i++)
			count[i] = sides.get(i);
		return new Beam(hanging, start, tip, fade, all, count, new boolean[count.length]);
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, Beam beam, float strength, double now, int seed, boolean behind) {
		float turn = (float) (now * 0.06 % Mth.TWO_PI), climb = (float) (now * 0.22 % (Mth.TWO_PI * 10)), tip = beam.tip;
		for (int i = 0; i < beam.sides.length; i++) {
			if (beam.veiled[i] != behind)
				continue;
			float from = beam.cuts[i], to = beam.cuts[i + 1];
			// Se abre un poco al salir de la base.
			tube(pose, buffer, eye, from, to, beam.radius(from), beam.radius(to), beam.sides[i], SHELL, (height, angle) -> {
				float vein = 0.55f + 0.3f * Mth.sin(angle * 3 + turn - height * 0.9f) + 0.25f * Mth.sin(angle * 2 - turn * 2 + height * 1.7f - climb);
				return strength * SHELL_ALPHA * vein * beam.glow(height) * beam.fade(height);
			});
			tube(pose, buffer, eye, from, to, CORE_RADIUS, CORE_RADIUS, beam.sides[i] / 2, CORE, (height, angle) -> strength * CORE_ALPHA * (0.8f + 0.2f * Mth.sin(height * 2.3f - climb)) * beam.fade(height));
		}
		float offset = (float) (now * RING_SPEED % RING_GAP);
		for (float height = offset + (float) Math.ceil((beam.start - offset) / RING_GAP) * RING_GAP; height < tip; height += RING_GAP) {
			int piece = beam.at(height), sides = beam.sides[piece];
			float middle = height, alpha = strength * RING_ALPHA * beam.fade(height) * Math.min(1, (height - beam.start) * 2), radius = beam.radius(height) * 1.03f;
			if (alpha <= 0.01f || beam.veiled[piece] != behind)
				continue;
			tube(pose, buffer, eye, height - RING_HALF, height, radius, radius, sides, RING, (h, angle) -> h < middle - RING_HALF / 2 ? 0 : alpha);
			if (sides >= 12)
				tube(pose, buffer, eye, height, height + RING_HALF / 3, radius, radius, sides, RING, (h, angle) -> h > middle + 0.01f ? 0 : alpha);
		}
		// Chispas alargadas que suben por dentro, siempre de cara a quien mira.
		boolean windowed = beam.hanging && tip > MOTE_WINDOW;
		float window = windowed ? MOTE_WINDOW : tip, low = windowed ? Math.clamp(eye.y - MOTE_WINDOW / 2, 0, tip - MOTE_WINDOW) : 0;
		int detail = beam.sides[beam.at(Math.clamp(eye.y, beam.start, tip))], motes = Math.min(detail < 12 ? 10 : detail < 20 ? 30 : 90, Math.round(window * 3.5f));
		for (int i = 0; i < motes; i++) {
			float a = Mth.frac(Mth.sin(seed % 977 + i * 12.9898f) * 437.585f), b = Mth.frac(Mth.sin(seed % 613 + i * 78.233f) * 269.313f);
			double travelled = b * window + now * (0.22 + 0.2 * a);
			float height = low + (float) (windowed ? Mth.positiveModulo(travelled - low, window) : travelled % window), radius = RADIUS * (0.2f + 0.72f * b), angle = a * Mth.TWO_PI + turn * (0.5f + a);
			float x = Mth.cos(angle) * radius, z = Mth.sin(angle) * radius, dx = eye.x - x, dz = eye.z - z, length = Math.max(1e-3f, Mth.sqrt(dx * dx + dz * dz));
			float half = 0.018f, sideX = -dz / length * half, sideZ = dx / length * half, tall = 0.18f + 0.22f * a, alpha = strength * MOTE_ALPHA * beam.fade(height) * Math.min(1, (height - beam.start) * 3);
			if (windowed)
				alpha *= Math.min(1, Math.min(height - low, low + window - height) / 3);
			if (alpha <= 0.01f || beam.veiled[beam.at(height)] != behind)
				continue;
			vertex(pose, buffer, x + sideX, height - tall, z + sideZ, MOTE, 0);
			vertex(pose, buffer, x - sideX, height - tall, z - sideZ, MOTE, 0);
			vertex(pose, buffer, x - sideX, height, z - sideZ, MOTE, alpha);
			vertex(pose, buffer, x + sideX, height, z + sideZ, MOTE, alpha);
			vertex(pose, buffer, x + sideX, height, z + sideZ, MOTE, alpha);
			vertex(pose, buffer, x - sideX, height, z - sideZ, MOTE, alpha);
			vertex(pose, buffer, x - sideX, height - tall, z - sideZ, MOTE, 0);
			vertex(pose, buffer, x + sideX, height - tall, z + sideZ, MOTE, 0);
		}
	}

	/** Mientras le queda reserva, un halo tenue alrededor de la base; al frenar a alguien, un colchon de luz que se aplasta y una onda por el suelo. */
	private static void drawCushion(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, float age, boolean reserve, double now) {
		int sides = 28;
		if (reserve) {
			float alpha = 0.3f + 0.12f * Mth.sin((float) (now * 0.16 % Mth.TWO_PI));
			tube(pose, buffer, eye, -0.22f, 0.25f, CUSHION_RADIUS, CUSHION_RADIUS, sides, SHELL, (height, angle) -> height > 0 ? 0 : alpha);
		}
		if (age >= CUSHION_TICKS)
			return;
		// El colchon: un cilindro que se hunde con quien cae, se ensancha y se desvanece al llegar, con tres anillos.
		float sunk = Math.min(1, age / CUSHION_LANDING), after = Math.max(0, age - CUSHION_LANDING) / (CUSHION_TICKS - CUSHION_LANDING), left = Math.min(1, age / 2 + 0.3f) * (1 - Math.min(1, after * 1.8f));
		float tall = 0.35f + 4 * (1 - sunk) * (1 - sunk), wide = 0.9f + 0.6f * sunk;
		tube(pose, buffer, eye, -0.2f, tall, wide * 1.1f, wide, sides, CORE, (height, angle) -> height > 0 ? 0 : 0.6f * left);
		for (int ring = 1; ring <= 3; ring++) {
			float at = tall * ring / 3;
			tube(pose, buffer, eye, at - 0.12f, at + 0.02f, wide, wide, sides, RING, (height, angle) -> height < at - 0.05f ? 0 : 0.85f * left);
		}
		// La onda, a ras de suelo, por fuera de lo que protege.
		for (int wave = 0; wave < 2; wave++) {
			float since = age - CUSHION_LANDING + 1 - wave * 4;
			if (since <= 0)
				continue;
			float spread = 1 - (float) Math.pow(1 - Math.min(1, since / (CUSHION_TICKS - CUSHION_LANDING - 3)), 2), radius = 0.5f + 2.9f * spread, alpha = 0.9f * (1 - spread);
			flat(pose, buffer, radius - 0.45f, radius, sides, RING, alpha, eye.y > -0.2f);
		}
		if (after <= 0)
			return;
		for (int i = 0; i < 26; i++) {
			float a = Mth.frac(Mth.sin(i * 12.9898f + 3) * 437.585f), b = Mth.frac(Mth.sin(i * 78.233f + 5) * 269.313f), angle = a * Mth.TWO_PI, radius = 0.5f + (1.2f + 1.3f * b) * after, up = 2.6f * b * after * (1.6f - after), fading = 1 - after;
			float x = Mth.cos(angle) * radius, z = Mth.sin(angle) * radius, dx = eye.x - x, dz = eye.z - z, length = Math.max(1e-3f, Mth.sqrt(dx * dx + dz * dz)), sideX = -dz / length * 0.022f, sideZ = dx / length * 0.022f;
			vertex(pose, buffer, x + sideX, up - 0.25f, z + sideZ, MOTE, 0);
			vertex(pose, buffer, x - sideX, up - 0.25f, z - sideZ, MOTE, 0);
			vertex(pose, buffer, x - sideX, up, z - sideZ, MOTE, fading);
			vertex(pose, buffer, x + sideX, up, z + sideZ, MOTE, fading);
			vertex(pose, buffer, x + sideX, up, z + sideZ, MOTE, fading);
			vertex(pose, buffer, x - sideX, up, z - sideZ, MOTE, fading);
			vertex(pose, buffer, x - sideX, up - 0.25f, z - sideZ, MOTE, 0);
			vertex(pose, buffer, x + sideX, up - 0.25f, z + sideZ, MOTE, 0);
		}
	}

	/** Un anillo tumbado que brilla por el borde de fuera. */
	private static void flat(PoseStack.Pose pose, VertexConsumer buffer, float inner, float outer, int sides, int color, float alpha, boolean fromAbove) {
		float in = Math.max(0, inner), y = -0.2f;
		for (int side = 0; side < sides; side++) {
			float a = Mth.TWO_PI * (fromAbove ? side + 1 : side) / sides, b = Mth.TWO_PI * (fromAbove ? side : side + 1) / sides;
			vertex(pose, buffer, Mth.cos(a) * in, y, Mth.sin(a) * in, color, 0);
			vertex(pose, buffer, Mth.cos(a) * outer, y, Mth.sin(a) * outer, color, alpha);
			vertex(pose, buffer, Mth.cos(b) * outer, y, Mth.sin(b) * outer, color, alpha);
			vertex(pose, buffer, Mth.cos(b) * in, y, Mth.sin(b) * in, color, 0);
		}
	}

	private static float flare(float height) {
		return Mth.lerp(Math.min(1, height / 0.8f), 0.4f, RADIUS);
	}

	private static float fadeOut(float height, float tip, float fade) {
		return Math.clamp((tip - height) / fade, 0, 1);
	}

	@FunctionalInterface
	private interface Alpha {
		float at(float height, float angle);
	}

	/** Un tramo de tubo. Cada cara se dibuja de cara a quien mira, por dentro o por fuera. */
	private static void tube(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, float y0, float y1, float radius0, float radius1, int sides, int color, Alpha alpha) {
		float radius = (radius0 + radius1) / 2;
		float ax = 1, az = 0, a0 = alpha.at(y0, 0), a1 = alpha.at(y1, 0), bx, bz, b0, b1;
		for (int side = 0; side < sides; side++, ax = bx, az = bz, a0 = b0, a1 = b1) {
			float b = Mth.TWO_PI * (side + 1) / sides;
			bx = Mth.cos(b);
			bz = Mth.sin(b);
			b0 = alpha.at(y0, b);
			b1 = alpha.at(y1, b);
			// La normal de la cara, sin normalizar: solo importa de que lado queda el ojo.
			float nx = ax + bx, nz = az + bz;
			boolean outside = (eye.x - nx / 2 * radius) * nx + (eye.z - nz / 2 * radius) * nz > 0;
			if (outside) {
				vertex(pose, buffer, ax * radius1, y1, az * radius1, color, a1);
				vertex(pose, buffer, bx * radius1, y1, bz * radius1, color, b1);
				vertex(pose, buffer, bx * radius0, y0, bz * radius0, color, b0);
				vertex(pose, buffer, ax * radius0, y0, az * radius0, color, a0);
			} else {
				vertex(pose, buffer, ax * radius0, y0, az * radius0, color, a0);
				vertex(pose, buffer, bx * radius0, y0, bz * radius0, color, b0);
				vertex(pose, buffer, bx * radius1, y1, bz * radius1, color, b1);
				vertex(pose, buffer, ax * radius1, y1, az * radius1, color, a1);
			}
		}
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, float x, float y, float z, int color, float alpha) {
		buffer.addVertex(pose, x, y, z).setColor(color >> 16 & 255, color >> 8 & 255, color & 255, Math.clamp(Math.round(255 * alpha), 0, 255)).setUv(0.5f, 0.5f).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightSheets.FULL_BRIGHT).setNormal(pose, 0, 1, 0);
	}
}
