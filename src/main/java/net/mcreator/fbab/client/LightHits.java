package net.mcreator.fbab.client;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.shield.LightHitPayload;
import net.mcreator.fbab.shield.LightKind;
import net.mcreator.fbab.shield.StrikeLightPayload;

/**
 * Ondas que se extienden por una luz desde el punto en que la golpean.
 *
 * El servidor solo dice donde y con que fuerza. Aqui se dibuja un anillo de brillo sobre la
 * superficie, trozo a trozo, asi que no se sale de ella ni salta a otra que no la toque.
 */
@Environment(EnvType.CLIENT)
public final class LightHits {
	/** Bloques por tick, grosor del anillo y distancia al segundo anillo, mas debil. */
	private static final float SPEED = 0.5f, WIDTH = 0.9f, SECOND_RING = 2.2f;
	/** Hasta donde llega y cuanto brilla el golpe mas flojo, y lo que se suma con el mas fuerte. */
	private static final float RANGE = 4, STRONG_RANGE = 6, ALPHA = 0.62f, STRONG_ALPHA = 0.38f;
	private static final int MAX_RIPPLES = 32, REFRESH_TICKS = 5;
	private static final double VIEW_DISTANCE = 96;

	private static final List<Ripple> RIPPLES = new ArrayList<>();
	private static long ticks;

	/** Superficie plana de una luz: el eje perpendicular a ella y donde estan sus dos caras dentro del bloque. */
	record Plane(Direction.Axis axis, float low, float high) {
		/** La de esa luz por la que se le ha dado, o null si no es una luz recta. */
		@Nullable
		static Plane of(ClientLevel level, BlockPos pos, LightShape shape, Direction facing, Direction side) {
			if (shape == LightShape.SOFT_BARRIER) {
				float at = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
				return new Plane(side.getAxis(), at, at);
			}
			AABB box = shape.light().defaultBlockState().setValue(DirectionalBlock.FACING, facing).getShape(level, pos).bounds();
			Direction.Axis thin = Direction.Axis.X;
			for (Direction.Axis axis : Direction.Axis.values())
				thin = box.max(axis) - box.min(axis) < box.max(thin) - box.min(thin) ? axis : thin;
			return new Plane(thin, (float) box.min(thin), (float) box.max(thin));
		}

		/** Un punto de la superficie. a y b son las otras dos coordenadas, en el orden x, y, z. */
		Vector3f point(float a, float b, float at) {
			return switch (axis) {
				case X -> new Vector3f(at, a, b);
				case Y -> new Vector3f(a, at, b);
				case Z -> new Vector3f(a, b, at);
			};
		}

		float a(Vector3f point) {
			return axis == Direction.Axis.X ? point.y : point.x;
		}

		float b(Vector3f point) {
			return axis == Direction.Axis.Z ? point.y : point.z;
		}

		float across(Vector3f point) {
			return axis == Direction.Axis.X ? point.x : axis == Direction.Axis.Y ? point.y : point.z;
		}
	}

	private static final class Ripple {
		final BlockPos pos;
		final Vec3 point;
		final Direction side;
		final double start;
		final float range, alpha;
		@Nullable
		final LightShape shape;
		final Direction facing;
		@Nullable
		final Plane plane;
		/** Bloques de luz recta que alcanza, respecto a pos. */
		List<BlockPos> cells = List.of();
		/** Trozos de cupula que alcanza. */
		List<DomeRenderer.Area> areas = List.of();

		Ripple(ClientLevel level, LightHitPayload hit, @Nullable LightShape shape, Direction facing) {
			pos = hit.pos();
			point = hit.point();
			side = hit.side();
			start = ticks;
			range = RANGE + STRONG_RANGE * hit.strength();
			alpha = ALPHA + STRONG_ALPHA * hit.strength();
			this.shape = shape;
			this.facing = facing;
			plane = shape == null ? null : Plane.of(level, pos, shape, facing, side);
			refresh(level);
		}

		void refresh(ClientLevel level) {
			if (plane == null) {
				areas = DomeRenderer.around(level, point, range);
				return;
			}
			// Se avanza de bloque en bloque: la onda no salta de una luz a otra que no la toca.
			List<BlockPos> found = new ArrayList<>();
			Set<BlockPos> seen = new HashSet<>();
			Deque<BlockPos> pending = new ArrayDeque<>();
			seen.add(pos);
			pending.add(pos);
			while (!pending.isEmpty()) {
				BlockPos at = pending.remove();
				if (!isLight(level, at) || at.distToCenterSqr(point) > (range + 1) * (range + 1))
					continue;
				found.add(at.subtract(pos));
				for (Direction next : Direction.values()) {
					if (next.getAxis() != plane.axis && seen.add(at.relative(next)))
						pending.add(at.relative(next));
				}
			}
			cells = found;
		}

		private boolean isLight(ClientLevel level, BlockPos at) {
			BlockState state = level.getBlockState(at);
			if (!state.is(shape.light()) && (shape == LightShape.SOFT_BARRIER || !state.is(shape.emitter(true))) || state.getValue(DirectionalBlock.FACING) != facing)
				return false;
			// De una pared maciza solo brilla la cara que se ve.
			return shape != LightShape.SOFT_BARRIER || !level.getBlockState(at.relative(side)).is(shape.light());
		}

		/** Si brilla algo a esa distancia del golpe, con ese margen. */
		boolean touches(float distance, float margin, double now) {
			float front = (float) (now - start) * SPEED;
			return Math.abs(distance - front) < WIDTH + margin || Math.abs(distance - front + SECOND_RING) < WIDTH + margin || front < 1.5f && distance < 1.2f + margin;
		}

		/** Brillo a cierta distancia del golpe. */
		float at(float distance, double now) {
			float front = (float) (now - start) * SPEED, left = 1 - front / range;
			if (left <= 0)
				return 0;
			float ring = Math.max(0, 1 - Math.abs(distance - front) / WIDTH), second = Math.max(0, 1 - Math.abs(distance - front + SECOND_RING) / WIDTH);
			float flash = Math.max(0, 1 - front / 1.5f) * Math.max(0, 1 - distance / 1.2f);
			return Math.min(1, alpha * left * Math.max(ring, 0.45f * second) + flash);
		}
	}

	private LightHits() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(LightHitPayload.TYPE, (payload, context) -> add(payload));
		ClientTickEvents.END_LEVEL_TICK.register(level -> {
			ticks++;
			RIPPLES.removeIf(ripple -> (ticks - ripple.start) * SPEED >= ripple.range);
			for (Ripple ripple : RIPPLES) {
				if ((ticks - (long) ripple.start) % REFRESH_TICKS == 0)
					ripple.refresh(level);
			}
		});
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> RIPPLES.clear());
		LevelRenderEvents.COLLECT_SUBMITS.register(LightHits::render);
		// Un clic es un golpe. Se avisa aparte porque el juego no lo hace en modo aventura ni en creativo.
		ClientPreAttackCallback.EVENT.register((client, player, clicks) -> {
			if (clicks > 0 && !player.isSpectator() && client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK && LightKind.isTarget(player.level().getBlockState(hit.getBlockPos())) && ClientPlayNetworking.canSend(StrikeLightPayload.TYPE))
				ClientPlayNetworking.send(new StrikeLightPayload(hit));
			return false;
		});
	}

	private static void add(LightHitPayload hit) {
		ClientLevel level = Minecraft.getInstance().level;
		if (level == null)
			return;
		LightSparks.onHit(hit.point());
		BlockState state = level.getBlockState(hit.pos());
		if (LightKind.struckEmitter(level, state, hit.pos(), hit.point()) != null) {
			for (int i = 0; i < 6 + 10 * hit.strength(); i++)
				level.addParticle(ParticleTypes.ELECTRIC_SPARK, hit.point().x, hit.point().y, hit.point().z, level.getRandom().nextGaussian() * 0.6, level.getRandom().nextGaussian() * 0.6, level.getRandom().nextGaussian() * 0.6);
		}
		if (state.is(DomeContent.FIELD)) {
			push(new Ripple(level, hit, null, Direction.NORTH));
			return;
		}
		for (LightShape shape : LightShape.VALUES) {
			if (state.is(shape.light()) || shape != LightShape.SOFT_BARRIER && state.is(shape.emitter(true)))
				push(new Ripple(level, hit, shape, state.getValue(DirectionalBlock.FACING)));
		}
	}

	private static void push(Ripple ripple) {
		if (RIPPLES.size() >= MAX_RIPPLES)
			RIPPLES.remove(0);
		RIPPLES.add(ripple);
	}

	private static void render(LevelSubmitContext context) {
		if (RIPPLES.isEmpty())
			return;
		double now = ticks + context.levelState().worldPartialTicks;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		for (Ripple ripple : RIPPLES) {
			if (ripple.point.distanceToSqr(camera) > VIEW_DISTANCE * VIEW_DISTANCE)
				continue;
			if (ripple.plane == null) {
				TunnelRenderer.submitHit(context, Minecraft.getInstance().level, ripple.point, ripple.range, camera, distance -> ripple.at(distance, now));
				for (DomeRenderer.Area area : ripple.areas)
					DomeRenderer.submitArea(context, area, ripple.point, camera, distance -> ripple.at(distance, now), distance -> ripple.touches(distance, 1, now));
			} else {
				submitFlat(context, ripple, now, camera);
			}
		}
	}

	private static void submitFlat(LevelSubmitContext context, Ripple ripple, double now, Vec3 camera) {
		PoseStack pose = context.poseStack();
		pose.pushPose();
		Vec3 origin = Vec3.atLowerCornerOf(ripple.pos);
		pose.translate(origin.x - camera.x, origin.y - camera.y, origin.z - camera.z);
		Plane plane = ripple.plane;
		Vector3f eye = camera.subtract(origin).toVector3f(), hit = ripple.point.subtract(origin).toVector3f();
		// La cara que mira a la camara, un poco por delante de ella.
		boolean above = plane.across(eye) > (plane.low + plane.high) / 2;
		float at = above ? plane.high + 0.003f : plane.low - 0.003f;
		int pieces = ripple.point.distanceToSqr(camera) < 24 * 24 ? 4 : 2;
		boolean clear = !LightSheets.isVeiled(Minecraft.getInstance().level, camera, ripple.point.add(Vec3.atLowerCornerOf(ripple.side.getUnitVec3i()).scale(0.05)), null);
		List<BlockPos> cells = ripple.cells;
		LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 2, clear, (p, buffer) -> {
			float hitA = plane.a(hit), hitB = plane.b(hit);
			float[][] light = new float[pieces + 1][pieces + 1];
			// El orden de los vertices, para que mire a la camara.
			boolean turned = above != (plane.axis != Direction.Axis.Y);
			for (BlockPos cell : cells) {
				Vector3f corner = new Vector3f(cell.getX(), cell.getY(), cell.getZ());
				float a0 = plane.a(corner), b0 = plane.b(corner), level = plane.across(corner) + at;
				if (!ripple.touches((float) Math.hypot(a0 + 0.5f - hitA, b0 + 0.5f - hitB), 0.71f, now))
					continue;
				for (int i = 0; i <= pieces; i++) {
					for (int j = 0; j <= pieces; j++)
						light[i][j] = ripple.at((float) Math.hypot(a0 + i / (float) pieces - hitA, b0 + j / (float) pieces - hitB), now);
				}
				for (int i = 0; i < pieces; i++) {
					for (int j = 0; j < pieces; j++) {
						if (light[i][j] + light[i + 1][j] + light[i][j + 1] + light[i + 1][j + 1] <= 0)
							continue;
						vertex(p, buffer, plane, a0, b0, level, pieces, i, j, light);
						vertex(p, buffer, plane, a0, b0, level, pieces, turned ? i : i + 1, turned ? j + 1 : j, light);
						vertex(p, buffer, plane, a0, b0, level, pieces, i + 1, j + 1, light);
						vertex(p, buffer, plane, a0, b0, level, pieces, turned ? i + 1 : i, turned ? j : j + 1, light);
					}
				}
			}
		});
		pose.popPose();
	}

	private static void vertex(PoseStack.Pose pose, VertexConsumer buffer, Plane plane, float a, float b, float level, int pieces, int i, int j, float[][] light) {
		Vector3f point = plane.point(a + i / (float) pieces, b + j / (float) pieces, level);
		LightSheets.glowing(buffer.addVertex(pose, point.x, point.y, point.z), pose, light[i][j]);
	}
}
