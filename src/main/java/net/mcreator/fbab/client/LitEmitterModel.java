package net.mcreator.fbab.client;

import java.util.List;
import java.util.function.Predicate;

import org.jetbrains.annotations.Nullable;

import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.renderer.block.dispatch.BlockStateModelPart;
import net.minecraft.client.resources.model.sprite.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/** Emisor encendido cuya luz se ve igual de transparente que la que proyecta. */
record LitEmitterModel(BlockStateModel model) implements BlockStateModel {
	@Override
	public void emitQuads(QuadEmitter emitter, BlockAndTintGetter level, BlockPos pos, BlockState state, RandomSource random, Predicate<@Nullable Direction> cullTest) {
		emitter.pushTransform(LightLook::apply);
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
