package net.mcreator.fbab.client;

import java.util.HashMap;
import java.util.Map;

import org.jetbrains.annotations.Nullable;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelSubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Ondas de energia que recorren cada cierto tiempo los puentes y las barreras encendidos, como
 * las de los domos.
 *
 * Solo se dibuja la franja que brilla, no la luz entera, y solo cerca de la camara. Lo unico que
 * hay que recordar es donde estan los emisores encendidos y hasta donde llega cada haz.
 */
@Environment(EnvType.CLIENT)
final class LightPulses {
	/** Bloques por tick y bloques entre una onda y la siguiente: pasa una cada 4,5 segundos. */
	private static final double SPEED = 0.6, SPACING = 54;
	/** Brillo y media longitud, en bloques. */
	private static final float ALPHA = 0.42f, HALF_LENGTH = 1.8f;
	private static final double RANGE = 80;
	private static final int LONGEST = 128, REFRESH_TICKS = 5;

	private static final Map<BlockPos, Beam> BEAMS = new HashMap<>();
	private static long ticks;

	/** Luz de un emisor encendido. */
	private static final class Beam {
		final LightShape shape;
		final BlockPos emitter;
		final Direction facing;
		final Quaternionf rotation;
		/** Los emisores en linea comparten desfase, para que la onda cruce entera un puente ancho. */
		final double offset;
		int length;
		/** Por cada cara de la forma, celdas que tapa un vecino; null si no la tapa ninguno. */
		boolean[][] hidden = new boolean[0][];

		Beam(LightShape shape, BlockPos emitter, Direction facing) {
			this.shape = shape;
			this.emitter = emitter;
			this.facing = facing;
			rotation = shape.rotation(facing);
			int along = LightSheets.along(emitter, facing);
			offset = Math.floorMod((along * 31 + facing.ordinal()) * 31 + shape.ordinal(), 97) / 97.0 * SPACING;
		}

		/** Distancia de la camara al punto mas cercano de la luz, al cuadrado. */
		double distanceSquared(Vec3 camera) {
			double x = camera.x - emitter.getX() - 0.5, y = camera.y - emitter.getY() - 0.5, z = camera.z - emitter.getZ() - 0.5;
			double along = Math.clamp(x * facing.getStepX() + y * facing.getStepY() + z * facing.getStepZ(), 0, length);
			x -= along * facing.getStepX();
			y -= along * facing.getStepY();
			z -= along * facing.getStepZ();
			return x * x + y * y + z * z;
		}

		void refresh(ClientLevel level) {
			BlockState state = shape.light().defaultBlockState().setValue(DirectionalBlock.FACING, facing);
			BlockPos.MutableBlockPos pos = emitter.mutable();
			length = 0;
			while (length < LONGEST) {
				BlockState light = level.getBlockState(pos.move(facing));
				if (!light.is(shape.light()) || light.getValue(DirectionalBlock.FACING) != facing || LightSheets.isHidden(pos))
					break;
				length++;
			}
			hidden = new boolean[shape.planes.size()][];
			for (int i = 0; i < hidden.length; i++) {
				LightShape.Plane plane = shape.planes.get(i);
				if (plane.cull() == null || plane.inner() || plane.edge())
					continue;
				Direction side = LightSheets.toWorld(rotation, plane.cull());
				boolean[] cells = hidden[i] = new boolean[length];
				pos.set(emitter).move(side);
				for (int cell = 0; cell < length; cell++)
					cells[cell] = !Block.shouldRenderFace(state, level.getBlockState(pos.move(facing)), side);
			}
		}
	}

	private LightPulses() {
	}

	static void register() {
		ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
			forget(chunk.getPos());
			chunk.findBlocks(state -> emitterOf(state) != null, (pos, state) -> add(pos.immutable(), state));
		});
		ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> forget(chunk.getPos()));
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> BEAMS.clear());
		ClientTickEvents.END_LEVEL_TICK.register(LightPulses::tick);
		LevelRenderEvents.COLLECT_SUBMITS.register(LightPulses::render);
	}

	static void onBlockChanged(BlockPos pos, BlockState oldState, BlockState newState) {
		if (emitterOf(oldState) != null)
			BEAMS.remove(pos);
		if (emitterOf(newState) != null)
			add(pos.immutable(), newState);
	}

	private static void add(BlockPos pos, BlockState state) {
		BEAMS.put(pos, new Beam(emitterOf(state), pos, state.getValue(DirectionalBlock.FACING)));
	}

	private static void forget(ChunkPos chunk) {
		BEAMS.keySet().removeIf(pos -> ChunkPos.containing(pos).equals(chunk));
	}

	/** Forma de la luz de un emisor encendido, o null si el bloque es otra cosa. */
	@Nullable
	private static LightShape emitterOf(BlockState state) {
		for (LightShape shape : LightShape.VALUES) {
			if (state.is(shape.emitter(true)))
				return shape;
		}
		return null;
	}

	private static void tick(ClientLevel level) {
		ticks++;
		Vec3 camera = Minecraft.getInstance().gameRenderer.mainCamera().position();
		// Se reparte entre varios ticks: medir la luz es lo mas caro, y casi nunca cambia.
		int index = 0;
		for (Beam beam : BEAMS.values()) {
			if ((index++ + ticks) % REFRESH_TICKS != 0)
				continue;
			double reach = RANGE + (beam.length == 0 ? LONGEST : 0);
			if (beam.distanceSquared(camera) < reach * reach)
				beam.refresh(level);
		}
	}

	private static void render(LevelSubmitContext context) {
		if (BEAMS.isEmpty())
			return;
		double now = (ticks + context.levelState().worldPartialTicks) * SPEED;
		Vec3 camera = context.levelState().cameraRenderState.pos;
		PoseStack pose = context.poseStack();
		for (Beam beam : BEAMS.values()) {
			float first = (float) ((now + beam.offset) % SPACING);
			if (beam.length == 0 || first - HALF_LENGTH >= beam.length && first - SPACING + HALF_LENGTH <= 0 || beam.distanceSquared(camera) > RANGE * RANGE)
				continue;
			pose.pushPose();
			pose.translate(beam.emitter.getX() - camera.x + 0.5, beam.emitter.getY() - camera.y + 0.5, beam.emitter.getZ() - camera.z + 0.5);
			pose.mulPose(new Matrix4f().rotation(beam.rotation));
			// La luz avanza hacia -Z y su primera celda ocupa z = 0..1.
			pose.translate(-0.5, -0.5, -1.5);
			int length = beam.length;
			boolean[][] hidden = beam.hidden;
			context.submitNodeCollector().order(1).submitCustomGeometry(pose, RenderTypes.beaconBeam(LightSheets.GLOW_TEXTURE, true), (p, buffer) -> {
				for (float middle = first - (float) SPACING; middle - HALF_LENGTH < length; middle += (float) SPACING) {
					for (int i = 0; i < hidden.length; i++) {
						LightShape.Plane plane = beam.shape.planes.get(i);
						if (plane.inner() || plane.edge())
							continue;
						band(p, buffer, beam.shape, plane, hidden[i], length, middle, middle - HALF_LENGTH, middle);
						band(p, buffer, beam.shape, plane, hidden[i], length, middle, middle, middle + HALF_LENGTH);
					}
				}
			});
			pose.popPose();
		}
	}

	/** Media onda sobre una cara: de una punta, donde no brilla, al centro, o al reves. */
	private static void band(PoseStack.Pose pose, VertexConsumer buffer, LightShape shape, LightShape.Plane plane, @Nullable boolean[] hidden, int length, float middle, float from, float to) {
		from = Math.max(from, 0);
		to = Math.min(to, length);
		while (from < to) {
			// Por celdas solo si algun vecino puede tapar la cara.
			float end = hidden == null ? to : Math.min(to, (int) from + 1);
			if (hidden == null || !hidden[(int) from])
				LightSheets.glow(pose, buffer, plane, plane.from(), plane.to(), 1 - end, 1 - from, alpha(end, middle), alpha(from, middle), shape == LightShape.SOFT_BARRIER);
			from = end;
		}
	}

	private static float alpha(float at, float middle) {
		return ALPHA * Math.max(0, 1 - Math.abs(at - middle) / HALF_LENGTH);
	}
}
