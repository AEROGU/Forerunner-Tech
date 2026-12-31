package net.mcreator.fbab.client;

import net.mcreator.fbab.compat.QuadEmitter;
import net.mcreator.fbab.compat.EmittingModel;
import java.util.List;


import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Emisor encendido cuya luz se ve igual de transparente que la que proyecta. */
record LitEmitterModel(BlockStateModel model) implements EmittingModel {
	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
		emitter.pushTransform(LightLook::apply);
		emitter.emitModel(model, level, pos, state, random);
		emitter.popTransform();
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
