package net.mcreator.fbab.compat;

import java.util.List;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Modelo cuyas caras dependen de donde esta el bloque. */
public interface EmittingModel extends BlockStateModel {
	void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random);

	@Override
	default void collectParts(BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, List<BlockStateModelPart> parts) {
		QuadEmitter emitter = new QuadEmitter();
		emitQuads(emitter, level, pos, state, random);
		emitter.collect(particleMaterial(), parts);
	}
}
