package net.mcreator.fbab.client;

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
 * de luz y chispas. Es solo un dibujo del cliente; quien mueve a la gente es LiftBlockEntity.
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
	private static final double NEAR = 14, FAR = 40, MAX_DISTANCE = 192;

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
				view.screened = screened(level, minecraft.gameRenderer.mainCamera().position(), lift.getBlockPos(), view.length);
			if (lift.isActive() && minecraft.player != null && (view.hum == null || view.hum.isStopped()) && LiftHum.distance(lift, minecraft.player) < LiftHum.RANGE) {
				view.hum = new LiftHum(lift);
				minecraft.getSoundManager().play(view.hum);
			}
		}
	}

	/** Que tramos del haz se ven a traves de cristal, agua u otra luz. */
	private static boolean[] screened(ClientLevel level, Vec3 eye, BlockPos pos, float length) {
		if (eye.distanceToSqr(pos.getX() + 0.5, eye.y, pos.getZ() + 0.5) > LOOK_DISTANCE * LOOK_DISTANCE)
			return new boolean[0];
		boolean wet = !level.getFluidState(BlockPos.containing(eye)).isEmpty();
		boolean[] result = new boolean[Mth.ceil(length / SPAN)];
		for (int i = 0; i < result.length; i++) {
			Vec3 target = new Vec3(pos.getX() + 0.5, pos.getY() + (i + 0.5) * SPAN, pos.getZ() + 0.5);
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
			BlockPos pos = entry.getKey().getBlockPos();
			float power = Mth.lerp(partial, view.lastPower, view.power), full = Mth.lerp(partial, view.lastLength, view.length) - BASE;
			double x = pos.getX() + 0.5 - camera.x, y = pos.getY() + BASE - camera.y, z = pos.getZ() + 0.5 - camera.z, far = Math.hypot(x, z);
			if (power <= 0 || full <= 0.2f || far > MAX_DISTANCE)
				continue;
			// A punto de fallar, parpadea.
			LightSparks.Unrest unrest = LightSparks.unsteady().get(pos);
			// Al encenderse sube desde la base; al apagarse solo se desvanece.
			float eased = 1 - Mth.square(1 - power), tip = entry.getKey().isActive() ? full * eased : full, strength = Math.min(1, power * 1.6f) * (unrest == null ? 1 : unrest.opacity(now));
			PoseStack pose = new PoseStack();
			pose.translate(x, y, z);
			Vector3f eye = new Vector3f((float) -x, (float) -y, (float) -z);
			int sides = far > FAR ? 8 : far > NEAR ? 12 : 20, seed = pos.hashCode();
			boolean open = full > entry.getKey().height();
			// Lo que se ve a traves de un domo, de agua o de cristal va antes que ellos, o lo taparian. El resto,
			// despues, para que el agua que tiene detras no se pinte encima.
			float step = sides < 12 ? 2.4f : sides < 20 ? 1.6f : 0.8f;
			boolean[] veiled = new boolean[Mth.ceil(tip / step) + 1];
			int count = 0;
			for (int i = 0; i < veiled.length; i++) {
				float middle = (i + 0.5f) * step;
				int span = (int) ((middle + BASE) / SPAN);
				veiled[i] = span < view.screened.length && view.screened[span] || DomeRenderer.separates(camera, new Vec3(pos.getX() + 0.5, pos.getY() + BASE + middle, pos.getZ() + 0.5), null);
				if (veiled[i])
					count++;
			}
			if (count > 0)
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, false, (p, buffer) -> draw(p, buffer, eye, tip, open ? FADE : 0.3f, strength, now, sides, seed, step, veiled, true));
			if (count < veiled.length)
				LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 1, true, (p, buffer) -> draw(p, buffer, eye, tip, open ? FADE : 0.3f, strength, now, sides, seed, step, veiled, false));
		}
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Vector3f eye, float tip, float fade, float strength, double now, int sides, int seed, float step, boolean[] veiled, boolean behind) {
		float turn = (float) (now * 0.06 % Mth.TWO_PI), climb = (float) (now * 0.22 % (Mth.TWO_PI * 10));
		for (int i = 0; i * step < tip; i++) {
			if (veiled[i] != behind)
				continue;
			float from = i * step, to = Math.min(tip, from + step);
			// Se abre un poco al salir de la base.
			tube(pose, buffer, eye, from, to, flare(from), flare(to), sides, SHELL, (height, angle) -> {
				float vein = 0.55f + 0.3f * Mth.sin(angle * 3 + turn - height * 0.9f) + 0.25f * Mth.sin(angle * 2 - turn * 2 + height * 1.7f - climb);
				return strength * SHELL_ALPHA * vein * (1 + 0.8f * Math.max(0, 1 - height)) * fadeOut(height, tip, fade);
			});
			tube(pose, buffer, eye, from, to, CORE_RADIUS, CORE_RADIUS, sides / 2, CORE, (height, angle) -> strength * CORE_ALPHA * (0.8f + 0.2f * Mth.sin(height * 2.3f - climb)) * fadeOut(height, tip, fade));
		}
		float offset = (float) (now * RING_SPEED % RING_GAP);
		for (float height = offset; height < tip; height += RING_GAP) {
			float middle = height, alpha = strength * RING_ALPHA * fadeOut(height, tip, fade) * Math.min(1, height * 2), radius = flare(height) * 1.03f;
			if (alpha <= 0.01f || veiled[(int) (height / step)] != behind)
				continue;
			tube(pose, buffer, eye, height - RING_HALF, height, radius, radius, sides, RING, (h, angle) -> h < middle - RING_HALF / 2 ? 0 : alpha);
			if (sides >= 12)
				tube(pose, buffer, eye, height, height + RING_HALF / 3, radius, radius, sides, RING, (h, angle) -> h > middle + 0.01f ? 0 : alpha);
		}
		// Chispas alargadas que suben por dentro, siempre de cara a quien mira.
		int motes = Math.min(sides < 12 ? 10 : sides < 20 ? 30 : 90, Math.round(tip * 3.5f));
		for (int i = 0; i < motes; i++) {
			float a = Mth.frac(Mth.sin(seed % 977 + i * 12.9898f) * 437.585f), b = Mth.frac(Mth.sin(seed % 613 + i * 78.233f) * 269.313f);
			float height = (float) ((b * tip + now * (0.22 + 0.2 * a)) % tip), radius = RADIUS * (0.2f + 0.72f * b), angle = a * Mth.TWO_PI + turn * (0.5f + a);
			float x = Mth.cos(angle) * radius, z = Mth.sin(angle) * radius, dx = eye.x - x, dz = eye.z - z, length = Math.max(1e-3f, Mth.sqrt(dx * dx + dz * dz));
			float half = 0.018f, sideX = -dz / length * half, sideZ = dx / length * half, tall = 0.18f + 0.22f * a, alpha = strength * MOTE_ALPHA * fadeOut(height, tip, fade) * Math.min(1, height * 3);
			if (alpha <= 0.01f || veiled[(int) (height / step)] != behind)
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
