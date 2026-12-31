package net.mcreator.fbab.client;

import net.mcreator.fbab.compat.QuadEmitter;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.ChunkRenderTypeSet;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.LevelRenderer;
import java.util.ArrayList;
import net.mcreator.fbab.compat.ClientEvents;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;

import net.mcreator.fbab.compat.SubmitContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.door.DoorContent;
import net.mcreator.fbab.door.ForerunnerDoorBlock;
import net.mcreator.fbab.door.ForerunnerDoorBlockEntity;

/**
 * Dibuja la puerta: el marco y las hojas cerradas, dentro de las mallas de los chunks, y las hojas aparte solo
 * mientras se mueven.
 */
public final class DoorRenderer {
	/** Al terminar de cerrarse se siguen dibujando hasta que la malla del chunk ya las tenga. */
	private static final int HANDOVER_TICKS = 6;
	/** Si el servidor va atrasado, lo que se espera como mucho a que diga que ya terminaron. */
	private static final int PATIENCE_TICKS = 100;
	private static final double MAX_DISTANCE = 192;
	/** Las luces del marco: ambar cerrada y celeste abierta. */
	private static final int CLOSED = 0xFFFFA63A, OPEN = 0xFF68E4FF;
	private static final int WHITE = 0xFFFFFFFF;

	/** Las que se mueven, con el tick en el que empezaron. */
	private static final Map<ForerunnerDoorBlockEntity, Long> MOVING = new HashMap<>();

	private DoorRenderer() {
	}

	public static void register() {
		ForerunnerDoorBlockEntity.moved = door -> MOVING.put(door, door.getLevel().getGameTime());
		ClientEvents.modifyModels(state -> state.is(DoorContent.DOOR), Model::new);
		ClientEvents.onRender(DoorRenderer::render);
	}

	private static TextureAtlasSprite sprite(DoorShape.Skin skin, BlockState state) {
		boolean tall = state.getValue(ForerunnerDoorBlock.TALL);
		return LightSheets.sprite(switch (skin) {
			case FRONT -> tall ? "forerunner_door_front" : "forerunner_door_short_front";
			case STONE -> "forerunner_block";
			case GLOW -> tall ? "forerunner_door_glow" : "forerunner_door_short_glow";
		});
	}

	private static void render(SubmitContext context) {
		if (MOVING.isEmpty())
			return;
		ClientLevel level = Minecraft.getInstance().level;
		float partial = context.partial();
		Vec3 camera = context.camera();
		for (Iterator<Map.Entry<ForerunnerDoorBlockEntity, Long>> it = MOVING.entrySet().iterator(); it.hasNext();) {
			Map.Entry<ForerunnerDoorBlockEntity, Long> entry = it.next();
			ForerunnerDoorBlockEntity door = entry.getKey();
			BlockState state = door.getBlockState();
			float age = level == null ? 0 : level.getGameTime() - entry.getValue() + partial;
			boolean open = state.getValue(ForerunnerDoorBlock.OPEN);
			if (level == null || door.getLevel() != level || door.isRemoved() || age > PATIENCE_TICKS || !state.getValue(ForerunnerDoorBlock.MOVING) && age > ForerunnerDoorBlock.TICKS + (open ? 0 : HANDOVER_TICKS)) {
				it.remove();
				continue;
			}
			BlockPos pos = door.getBlockPos();
			if (camera.distanceToSqr(Vec3.atCenterOf(pos)) > MAX_DISTANCE * MAX_DISTANCE)
				continue;
			float t = Math.clamp(age / ForerunnerDoorBlock.TICKS, 0, 1), eased = t * t * (3 - 2 * t), shift = DoorShape.TRAVEL * (open ? eased : 1 - eased);
			PoseStack pose = new PoseStack();
			pose.translate(pos.getX() - camera.x, pos.getY() - camera.y, pos.getZ() - camera.z);
			context.submit(0, false, pose, RenderType.cutout(), (p, buffer) -> draw(p, buffer, level, pos, state, shift, false));
			context.submit(1, false, pose, RenderType.translucentMovingBlock(), (p, buffer) -> draw(p, buffer, level, pos, state, shift, true));
		}
	}

	private static void draw(PoseStack.Pose pose, VertexConsumer buffer, ClientLevel level, BlockPos base, BlockState state, float shift, boolean glow) {
		Direction facing = state.getValue(ForerunnerDoorBlock.FACING);
		DoorShape shape = DoorShape.of(state);
		for (boolean right : new boolean[] {false, true})
			for (DoorShape.Face face : right ? shape.right : shape.left) {
				if (glow != (face.skin() == DoorShape.Skin.GLOW))
					continue;
				Direction side = face.side(facing);
				TextureAtlasSprite sprite = sprite(face.skin(), state);
				// La misma luz y la misma sombra que tienen dentro de la malla, para que no se note el cambio.
				int light = glow ? LightSheets.FULL_BRIGHT : LevelRenderer.getLightColor(level, base.relative(ForerunnerDoorBlock.right(facing), face.column() - 1).above(face.row()));
				int shade = glow ? 255 : Math.round(255 * level.getShade(side, true));
				DoorShape.quads(face, right ? shift : -shift, (a, b, c, d) -> {
					for (float[] v : new float[][] {a, b, c, d})
						buffer.addVertex(pose, DoorShape.x(facing, v), v[1], DoorShape.z(facing, v)).setColor(shade, shade, shade, 255).setUv(sprite.getU(v[3]), sprite.getV(v[4])).setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, side.getStepX(), side.getStepY(), side.getStepZ());
				});
			}
	}

	/** Cada bloque pone en la malla del chunk los trozos que le tocan. Hay un modelo por estado. */
	private static final class Model extends BakedModelWrapper<BakedModel> {
		@Nullable
		private List<BakedQuad> solid, glowing;

		Model(BakedModel model) {
			super(model);
		}

		@Override
		public ChunkRenderTypeSet getRenderTypes(BlockState state, RandomSource random, ModelData data) {
			return ChunkRenderTypeSet.of(RenderType.solid(), RenderType.translucent());
		}

		@Override
		public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction face, RandomSource random, ModelData data, @Nullable RenderType layer) {
			// Sin capa es para las grietas al romperla.
			if (state == null || layer == null)
				return super.getQuads(state, face, random, data, layer);
			if (face != null)
				return List.of();
			if (solid == null) {
				List<BakedQuad> opaque = new ArrayList<>(), light = new ArrayList<>();
				boolean open = state.getValue(ForerunnerDoorBlock.OPEN);
				DoorShape shape = DoorShape.of(state);
				emit(opaque, light, state, shape.frame, open ? OPEN : CLOSED, true);
				if (!open && !state.getValue(ForerunnerDoorBlock.MOVING)) {
					emit(opaque, light, state, shape.left, WHITE, false);
					emit(opaque, light, state, shape.right, WHITE, false);
				}
				glowing = light;
				solid = opaque;
			}
			return layer == RenderType.translucent() ? glowing : layer == RenderType.solid() ? solid : List.of();
		}

		private static void emit(List<BakedQuad> opaque, List<BakedQuad> light, BlockState state, List<DoorShape.Face> faces, int glowColor, boolean corners) {
			Direction facing = state.getValue(ForerunnerDoorBlock.FACING), right = ForerunnerDoorBlock.right(facing);
			int column = state.getValue(ForerunnerDoorBlock.COLUMN), row = state.getValue(ForerunnerDoorBlock.ROW);
			for (DoorShape.Face face : faces) {
				if (face.column() != column || face.row() != row)
					continue;
				boolean glow = face.skin() == DoorShape.Skin.GLOW;
				TextureAtlasSprite sprite = sprite(face.skin(), state);
				Direction side = face.side(facing);
				DoorShape.quads(face, 0, (a, b, c, d) -> {
					QuadEmitter emitter = new QuadEmitter(glow ? light : opaque, sprite);
					float[][] quad = {a, b, c, d};
					for (int i = 0; i < 4; i++) {
						float[] v = quad[i];
						emitter.pos(i, DoorShape.x(facing, v) - right.getStepX() * (column - 1), v[1] - row, DoorShape.z(facing, v) - right.getStepZ() * (column - 1)).uv(i, sprite.getU(v[3]), sprite.getV(v[4])).color(i, glow ? glowColor : WHITE);
						if (glow)
							emitter.lightmap(i, LightSheets.FULL_BRIGHT);
					}
					emitter.nominalFace(side).shade(!glow).ambientOcclusion(!glow && corners).emit();
				});
			}
		}
	}
}
