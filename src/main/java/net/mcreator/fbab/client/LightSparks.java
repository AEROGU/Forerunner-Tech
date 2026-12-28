package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Vector3f;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.lift.LiftBlock;
import net.mcreator.fbab.lift.LiftBlockEntity;
import net.mcreator.fbab.lift.LiftContent;
import net.mcreator.fbab.shield.LightKind;
import net.mcreator.fbab.shield.LightStressPayload;
import net.mcreator.fbab.shield.ShieldContent;

/**
 * Rayos de las luces danadas: unos pocos, en el emisor y sobre la luz, cuando le queda poco para
 * sobrecargarse, y muchos en el emisor, con chispas, mientras se recupera.
 */
@Environment(EnvType.CLIENT)
public final class LightSparks {
	/** Dano, de 0 a 1, a partir del que salen rayos. */
	private static final float WARNING = LightStressPayload.WARNING;
	/** Rayos por tick: al empezar a avisar y justo antes de caer, en el emisor y en la luz. */
	private static final float EMITTER_FIRST = 0.04f, EMITTER_LAST = 0.16f, LIGHT_FIRST = 0.07f, LIGHT_LAST = 0.3f;
	/** Rayos por tick de cada emisor sobrecargado, y en total. */
	private static final float OVERLOADED = 0.65f, MOST = 7;
	/** El servidor lo repite cada 20 ticks. */
	private static final int FORGET_TICKS = 50;
	private static final double VIEW_DISTANCE = 64;
	/** Volumen de la alarma y de la estatica de la recarga. */
	private static final float WARNING_VOLUME = 0.9f, RECHARGE_VOLUME = 1;

	private static final List<Group> GROUPS = new ArrayList<>();
	private static final List<Bolt> BOLTS = new ArrayList<>();
	private static final List<EmitterSound> SOUNDS = new ArrayList<>();
	private static final RandomSource RANDOM = RandomSource.create();
	private static long ticks;
	@Nullable
	private static Vec3 lastHit;

	/** Luces a punto de caer, por emisor. Las de un mismo grupo parpadean a la vez. */
	private static final Map<BlockPos, Unrest> UNSTEADY = new HashMap<>();

	/** @param amount de 0, recien debilitada, a 1, justo antes de caer */
	record Unrest(float amount, int seed) {
		/** Lo que se ve de la luz en ese momento: baja a saltos rapidos e irregulares, pero nunca desaparece. */
		float opacity(double now) {
			if (Minecraft.getInstance().options.hideLightningFlash().get())
				return 0.72f + 0.1f * Mth.sin((float) (now * 0.12 % Mth.TWO_PI));
			// A ratos solo tiembla y a ratos casi se corta.
			float deep = random(1, (long) Math.floor(now / 7)) < 0.45f + 0.35f * amount ? 0.62f : 0.25f;
			double step = now / 1.6;
			long shape = (long) Math.floor(step);
			float blend = Math.clamp((float) (step - shape) * 1.8f - 0.4f, 0, 1);
			return 1 - (0.12f + deep * (0.8f + 0.2f * amount)) * Mth.lerp(blend, random(2, shape), random(2, shape + 1));
		}

		private float random(int which, long step) {
			return (DomeArcs.noise(seed, which, step).x + 1) / 2;
		}
	}

	private record Group(List<BlockPos> emitters, float stress, long seen) {
	}

	/** Un rayo corto. Si va pegado a una luz, sigue su superficie: plana (normal) o la de un domo (dome). */
	private record Bolt(Vec3 from, Vector3f span, int seed, long start, int life, float width, @Nullable Vector3f normal, @Nullable Vec3 dome) {
	}

	private LightSparks() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(LightStressPayload.TYPE, (payload, context) -> {
			GROUPS.removeIf(group -> !Collections.disjoint(group.emitters, payload.emitters()));
			if (payload.stress() >= WARNING && !payload.emitters().isEmpty())
				GROUPS.add(new Group(payload.emitters(), payload.stress(), ticks));
		});
		ClientTickEvents.END_LEVEL_TICK.register(LightSparks::tick);
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> {
			GROUPS.clear();
			BOLTS.clear();
			UNSTEADY.clear();
			SOUNDS.clear();
			lastHit = null;
		});
		LevelRenderEvents.COLLECT_SUBMITS.register(LightSparks::render);
	}

	static void onHit(Vec3 point) {
		lastHit = point;
	}

	private static void tick(ClientLevel level) {
		ticks++;
		BOLTS.removeIf(bolt -> ticks - bolt.start >= bolt.life);
		GROUPS.removeIf(group -> ticks - group.seen > FORGET_TICKS);
		UNSTEADY.clear();
		for (Group group : GROUPS) {
			if (group.stress > 1)
				continue;
			Unrest unrest = new Unrest((group.stress - WARNING) / (1 - WARNING), group.emitters.getFirst().hashCode());
			for (BlockPos emitter : group.emitters)
				UNSTEADY.put(emitter, unrest);
		}
		DomeHeat.tick(level, UNSTEADY);
		SOUNDS.removeIf(EmitterSound::isStopped);
		for (Group group : GROUPS) {
			sound(level, group);
			int count = group.emitters.size();
			if (group.stress > 1) {
				for (int i = times(Math.min(MOST, count * OVERLOADED)); i > 0; i--)
					onEmitter(level, group.emitters.get(RANDOM.nextInt(count)), true);
				continue;
			}
			float near = (group.stress - WARNING) / (1 - WARNING), many = Math.min(3, 1 + count / 6f);
			for (int i = times(many * (EMITTER_FIRST + (EMITTER_LAST - EMITTER_FIRST) * near)); i > 0; i--)
				onEmitter(level, group.emitters.get(RANDOM.nextInt(count)), false);
			for (int i = times(many * (LIGHT_FIRST + (LIGHT_LAST - LIGHT_FIRST) * near)); i > 0; i--)
				onLight(level, group.emitters.get(RANDOM.nextInt(count)));
		}
	}

	/** Mantiene el sonido del grupo en su emisor mas cercano: uno solo, aunque haya muchos. */
	private static void sound(ClientLevel level, Group group) {
		Vec3 ears = Minecraft.getInstance().gameRenderer.mainCamera().position();
		BlockPos nearest = group.emitters.stream().filter(pos -> LightKind.ofEmitter(level.getBlockState(pos)) != null).min(Comparator.comparingDouble(pos -> pos.distToCenterSqr(ears))).orElse(null);
		if (nearest == null || nearest.distToCenterSqr(ears) > EmitterSound.RANGE * EmitterSound.RANGE)
			return;
		SoundEvent event = group.stress > 1 ? ShieldContent.RECHARGE : ShieldContent.WARNING;
		for (EmitterSound sound : SOUNDS) {
			if (sound.event == event && group.emitters.contains(sound.emitter)) {
				sound.moveTo(nearest);
				return;
			}
		}
		EmitterSound sound = new EmitterSound(event, nearest, group.stress > 1 ? RECHARGE_VOLUME : WARNING_VOLUME);
		SOUNDS.add(sound);
		Minecraft.getInstance().getSoundManager().play(sound);
	}

	/** Las luces a punto de caer, por emisor. */
	static Map<BlockPos, Unrest> unsteady() {
		return UNSTEADY;
	}

	/** Rayos en un emisor y en su luz, los que toquen de media en este tick. */
	static void strike(ClientLevel level, BlockPos emitter, float onEmitter, float onLight) {
		for (int i = times(onEmitter); i > 0; i--)
			onEmitter(level, emitter, true);
		for (int i = times(onLight); i > 0; i--)
			onLight(level, emitter);
	}

	/** Un numero entero de veces que, de media, da ese. */
	private static int times(float average) {
		return (int) (average + RANDOM.nextFloat());
	}

	private static boolean isFar(Vec3 point) {
		return Minecraft.getInstance().gameRenderer.mainCamera().position().distanceToSqr(point) > VIEW_DISTANCE * VIEW_DISTANCE;
	}

	private static Vector3f direction() {
		Vector3f direction = new Vector3f((float) RANDOM.nextGaussian(), (float) RANDOM.nextGaussian(), (float) RANDOM.nextGaussian());
		return direction.lengthSquared() < 1e-4f ? direction.set(0, 1, 0) : direction.normalize();
	}

	/** Del borde del emisor hacia fuera. */
	private static void onEmitter(ClientLevel level, BlockPos pos, boolean strong) {
		if (isFar(Vec3.atCenterOf(pos)))
			return;
		BlockState state = level.getBlockState(pos);
		for (LightShape shape : LightShape.VALUES) {
			// Encendido, su forma incluye la luz.
			if (state.is(shape.emitter(true)))
				state = shape.emitter(false).defaultBlockState().setValue(DirectionalBlock.FACING, state.getValue(DirectionalBlock.FACING));
		}
		if (state.isAir() || state.getShape(level, pos).isEmpty())
			return;
		AABB box = state.getShape(level, pos).bounds();
		Vector3f way = direction();
		if (state.is(DomeContent.EMITTER) || state.is(LiftContent.LIFT))
			way.y = state.is(LiftContent.LIFT) && state.getValue(LiftBlock.HANGING) ? -Math.abs(way.y) : Math.abs(way.y);
		double edge = Math.min(box.getXsize() / 2 / Math.max(1e-3, Math.abs(way.x)), Math.min(box.getYsize() / 2 / Math.max(1e-3, Math.abs(way.y)), box.getZsize() / 2 / Math.max(1e-3, Math.abs(way.z))));
		Vec3 from = box.getCenter().add(pos.getX() + way.x * edge, pos.getY() + way.y * edge, pos.getZ() + way.z * edge);
		float length = strong ? 0.5f + 0.9f * RANDOM.nextFloat() : 0.3f + 0.4f * RANDOM.nextFloat();
		Vector3f span = new Vector3f(way).add(direction().mul(0.7f)).normalize().mul(length);
		add(from, span, strong ? 1.3f : 0.9f, null, null);
		if (strong || RANDOM.nextInt(3) == 0)
			level.addParticle(ParticleTypes.ELECTRIC_SPARK, from.x + span.x, from.y + span.y, from.z + span.z, way.x * 0.6, way.y * 0.6, way.z * 0.6);
	}

	/** Sobre la luz de ese emisor. La mitad, cerca de donde la acaban de golpear. */
	private static void onLight(ClientLevel level, BlockPos emitter) {
		BlockState state = level.getBlockState(emitter);
		if (state.is(DomeContent.EMITTER)) {
			Vector3f normal = new Vector3f();
			Vec3 onWall = TunnelRenderer.pointOn(emitter, RANDOM, RANDOM.nextBoolean() ? lastHit : null, normal);
			if (onWall != null && !isFar(onWall))
				add(onWall, direction().mul(0.5f + 0.8f * RANDOM.nextFloat()), 1, normal, null);
			if (TunnelRenderer.isTunnel(emitter))
				return;
			Vec3 from = DomeRenderer.pointOn(level, emitter, RANDOM, RANDOM.nextBoolean() ? lastHit : null);
			if (from != null && !isFar(from))
				add(from, direction().mul(0.8f + 1.4f * RANDOM.nextFloat()), 1.1f, null, Vec3.atCenterOf(emitter));
			return;
		}
		if (level.getBlockEntity(emitter) instanceof LiftBlockEntity lift) {
			// Trepan por la superficie del haz.
			float angle = RANDOM.nextFloat() * Mth.TWO_PI, length = 0.8f + 1.4f * RANDOM.nextFloat(), turn = RANDOM.nextFloat() - 0.5f, radius = (float) LiftBlockEntity.BEAM_RADIUS;
			double low = lift.beamBottom() + 0.4, high = Math.max(low, lift.beamTop() - length - 0.6);
			if (lift.isHanging()) {
				// Puede ser larguisimo: los que se ven son los de cerca.
				double eye = Minecraft.getInstance().gameRenderer.mainCamera().position().y;
				double middle = Math.clamp(eye, low, high);
				low = Math.max(low, middle - 10);
				high = Math.min(high, middle + 10);
			}
			double height = low + RANDOM.nextFloat() * (high - low);
			Vec3 from = new Vec3(emitter.getX() + 0.5 + Mth.cos(angle) * radius, height, emitter.getZ() + 0.5 + Mth.sin(angle) * radius);
			if (!isFar(from))
				add(from, new Vector3f((Mth.cos(angle + turn) - Mth.cos(angle)) * radius, length, (Mth.sin(angle + turn) - Mth.sin(angle)) * radius), 1, null, null);
			return;
		}
		LightPulses.Beam beam = LightPulses.beam(emitter);
		if (beam == null || beam.length == 0)
			return;
		BlockPos cell = beam.cell(RANDOM.nextInt(beam.length));
		if (lastHit != null && RANDOM.nextBoolean()) {
			double along = lastHit.subtract(Vec3.atCenterOf(emitter)).dot(Vec3.atLowerCornerOf(beam.facing.getUnitVec3i()));
			cell = beam.cell(Math.clamp((int) Math.round(along - 1 + RANDOM.nextGaussian() * 2), 0, beam.length - 1));
		}
		if (isFar(Vec3.atCenterOf(cell)))
			return;
		Direction side = Direction.getRandom(RANDOM);
		if (beam.shape == LightShape.SOFT_BARRIER && (side.getAxis() == beam.facing.getAxis() || level.getBlockState(cell.relative(side)).is(beam.shape.light())))
			return;
		LightHits.Plane plane = LightHits.Plane.of(level, cell, beam.shape, beam.facing, side);
		Vector3f from = plane.point(RANDOM.nextFloat(), RANDOM.nextFloat(), (plane.low() + plane.high()) / 2);
		float angle = RANDOM.nextFloat() * 6.2832f, length = 0.7f + 1.3f * RANDOM.nextFloat();
		Vector3f span = plane.point((float) Math.cos(angle) * length, (float) Math.sin(angle) * length, 0);
		BlockState end = level.getBlockState(BlockPos.containing(cell.getX() + from.x + span.x - side.getStepX() * 0.01, cell.getY() + from.y + span.y - side.getStepY() * 0.01, cell.getZ() + from.z + span.z - side.getStepZ() * 0.01));
		// Que no se salga por el borde de la luz.
		if (!end.is(beam.shape.light()))
			return;
		add(Vec3.atLowerCornerOf(cell).add(from.x, from.y, from.z), span, 1, plane.point(0, 0, (plane.high() - plane.low()) / 2 + 0.02f), null);
	}

	private static void add(Vec3 from, Vector3f span, float width, @Nullable Vector3f normal, @Nullable Vec3 dome) {
		BOLTS.add(new Bolt(from, span, RANDOM.nextInt(), ticks, 3 + RANDOM.nextInt(4), width, normal, dome));
	}

	private static void render(LevelSubmitContext context) {
		if (BOLTS.isEmpty())
			return;
		double now = ticks + context.levelState().worldPartialTicks;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack pose = context.poseStack();
		for (Bolt bolt : BOLTS) {
			float strength = (float) (1 - (now - bolt.start) / bolt.life);
			if (strength <= 0)
				continue;
			pose.pushPose();
			pose.translate(bolt.from.x - camera.x, bolt.from.y - camera.y, bolt.from.z - camera.z);
			Vector3f eye = camera.subtract(bolt.from).toVector3f();
			boolean clear = !LightSheets.isVeiled(Minecraft.getInstance().level, camera, camera.lerp(bolt.from, 0.99), null);
			LightSheets.submit(context, pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), 3, clear, (p, buffer) -> draw(p, buffer, bolt, eye, strength, now));
			pose.popPose();
		}
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, Bolt bolt, Vector3f eye, float strength, double now) {
		float length = bolt.span.length();
		int pieces = Math.max(4, Math.round(length * 6));
		// Cambia de forma una vez a medio camino, para que chisporrotee.
		long shape = (long) ((now - bolt.start) / 2);
		Vector3f before = null;
		for (int i = 0; i <= pieces; i++) {
			float t = i / (float) pieces, loose = Math.min(1, Math.min(t * 4, (1 - t) * 4 + 0.4f));
			Vector3f point = new Vector3f(bolt.span).mul(t).add(DomeArcs.noise(bolt.seed, i, shape).mul(0.16f * loose * (0.5f + length / 2)));
			hug(bolt, eye, point);
			if (before != null) {
				float width = bolt.width * (1 - 0.6f * t);
				DomeArcs.ribbon(pose, buffer, eye, before, point, 0.09f * width, 0.09f * width, 0.35f * strength, 0.35f * strength, true, false);
				DomeArcs.ribbon(pose, buffer, eye, before, point, 0.014f * width, 0.014f * width, 0.95f * strength, 0.95f * strength, false, true);
			}
			before = point;
		}
	}

	/** Pega un punto a la superficie de la luz, por el lado de quien mira. */
	private static void hug(Bolt bolt, Vector3f eye, Vector3f point) {
		if (bolt.normal != null) {
			Vector3f unit = new Vector3f(bolt.normal).normalize();
			point.sub(new Vector3f(unit).mul(point.dot(unit)));
			if (eye.dot(unit) > 0) {
				point.add(bolt.normal);
			} else {
				point.sub(bolt.normal);
			}
		} else if (bolt.dome != null) {
			Vector3f center = bolt.dome.subtract(bolt.from).toVector3f();
			float radius = center.length();
			radius += eye.distance(center) > radius ? 0.03f : -0.03f;
			point.sub(center).normalize().mul(radius).add(center);
		}
	}
}
