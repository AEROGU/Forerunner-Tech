package net.mcreator.fbab.client;

import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.emitter.LightPassage;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/** Modelo de un bloque de luz que no se dibuja mientras LightSheets lo esta animando. */
final class LightSheetModel implements BlockStateModel {

	private final BlockStateModel model;

	LightSheetModel(BlockStateModel model) {
		this.model = model;
	}

	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<@Nullable Direction> cullTest) {
		if (LightSheets.shouldDrawBlock(pos))
			model.emitQuads(emitter, level, pos, state, random, cullTest);
		if (!state.hasProperty(LightPassage.BEAM))
			return;
		// El haz de energia que cruza una barrera blanda se dibuja dentro de ella.
		Direction beam = state.getValue(LightPassage.BEAM).direction;
		if (beam != null) {
			BlockState wire = ForerunnerBridgesAndBarriersModBlocks.LIGHT_WIRE.defaultBlockState().setValue(DirectionalBlock.FACING, beam);
			Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(wire).emitQuads(emitter, level, pos, wire, random, side -> false);
		}
	}

	@Override
	public void collectParts(RandomSource random, List<BlockStateModelPart> parts) {
		model.collectParts(random, parts);
	}

	@Override
	public Material.Baked particleMaterial() {
		return model.particleMaterial();
	}

	@Override
	public int materialFlags() {
		return model.materialFlags();
	}
}
