package net.mcreator.fbab.client;

import java.util.ArrayList;
import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;
import net.neoforged.neoforge.client.model.data.ModelProperty;

import net.mcreator.fbab.compat.QuadEmitter;
import net.mcreator.fbab.emitter.LightPassage;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/** Modelo de un bloque de luz que no se dibuja mientras LightSheets lo esta animando. */
final class LightSheetModel extends BakedModelWrapper<BakedModel> {
	/** Si se dibuja, y cuanto se desvanece. */
	private record Look(boolean drawn, @Nullable LightEnds.Fade fade) {
	}

	private static final ModelProperty<Look> LOOK = new ModelProperty<>();

	LightSheetModel(BakedModel model) {
		super(model);
	}

	/** Se pide una vez por cada vez que se construye la malla de su chunk. */
	@Override
	public ModelData getModelData(BlockAndTintGetter level, BlockPos pos, BlockState state, ModelData data) {
		boolean drawn = LightSheets.shouldDrawBlock(pos);
		return data.derive().with(LOOK, new Look(drawn, drawn ? LightEnds.fadeAt(pos) : null)).build();
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType layer) {
		Look look = data.get(LOOK);
		if (state == null || look == null)
			return super.getQuads(state, side, random, data, layer);
		List<BakedQuad> quads = List.of();
		if (look.drawn) {
			quads = LightLook.edit(super.getQuads(state, side, random, data, layer));
			if (look.fade != null && !quads.isEmpty())
				quads = QuadEmitter.edit(quads, quad -> fade(quad, look.fade, state.getValue(DirectionalBlock.FACING)));
		}
		// El haz de energia que cruza una barrera blanda se dibuja dentro de ella.
		Direction beam = side == null && state.hasProperty(LightPassage.BEAM) ? state.getValue(LightPassage.BEAM).direction : null;
		if (beam == null)
			return quads;
		BlockState wire = ForerunnerBridgesAndBarriersModBlocks.LIGHT_WIRE.defaultBlockState().setValue(DirectionalBlock.FACING, beam);
		BakedModel model = Minecraft.getInstance().getBlockRenderer().getBlockModel(wire);
		List<BakedQuad> all = new ArrayList<>(quads);
		all.addAll(model.getQuads(wire, null, random, ModelData.EMPTY, layer));
		for (Direction face : Direction.values())
			all.addAll(model.getQuads(wire, face, random, ModelData.EMPTY, layer));
		return all;
	}

	/** La luz se va quedando transparente segun avanza. */
	private static void fade(QuadEmitter quad, LightEnds.Fade fade, Direction facing) {
		for (int i = 0; i < 4; i++) {
			float at = quad.posByIndex(i, facing.getAxis().ordinal());
			int color = quad.color(i);
			quad.color(i, Math.round((color >>> 24) * fade.alpha(facing.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1 - at : at)) << 24 | color & 0xFFFFFF);
		}
	}
}
