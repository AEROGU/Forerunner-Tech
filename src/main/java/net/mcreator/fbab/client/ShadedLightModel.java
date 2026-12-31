package net.mcreator.fbab.client;

import net.minecraft.util.TriState;
import net.mcreator.fbab.compat.QuadEmitter;
import net.mcreator.fbab.compat.MutableQuadView;
import net.mcreator.fbab.compat.EmittingModel;
import java.util.List;


import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bloque que alumbra pero recibe la sombra de las esquinas como los de al lado. El juego se la quita a todo
 * lo que da luz, y en una pared a la sombra se veria como un cuadro mas claro.
 */
record ShadedLightModel(BlockStateModel model) implements EmittingModel {
	/** Las lineas que brillan se quedan sin sombra. */
	private static boolean shade(MutableQuadView quad) {
		if (quad.ambientOcclusion() == TriState.DEFAULT && !quad.emissive() && quad.lightmap(0) == 0)
			quad.ambientOcclusion(TriState.TRUE);
		return true;
	}

	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random) {
		emitter.pushTransform(ShadedLightModel::shade);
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
