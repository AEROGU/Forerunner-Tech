package net.mcreator.fbab.client;

import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Bloque que alumbra pero recibe la sombra de las esquinas como los de al lado. El juego se la quita a todo
 * lo que da luz, y en una pared a la sombra se veria como un cuadro mas claro.
 */
record ShadedLightModel(BlockStateModel model) implements BlockStateModel {
	/** Las lineas que brillan se quedan sin sombra. */
	private static boolean shade(MutableQuadView quad) {
		if (quad.ambientOcclusion() == TriState.DEFAULT && !quad.emissive() && quad.lightmap(0) == 0)
			quad.ambientOcclusion(TriState.TRUE);
		return true;
	}

	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<@Nullable Direction> cullTest) {
		emitter.pushTransform(ShadedLightModel::shade);
		model.emitQuads(emitter, level, pos, state, random, cullTest);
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
