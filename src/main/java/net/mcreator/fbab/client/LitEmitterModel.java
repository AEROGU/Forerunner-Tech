package net.mcreator.fbab.client;

import java.util.List;

import org.jetbrains.annotations.Nullable;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.client.model.data.ModelData;

import net.mcreator.fbab.compat.QuadEmitter;

/** Emisor encendido cuya luz se ve igual de transparente que la que proyecta. */
final class LitEmitterModel extends BakedModelWrapper<BakedModel> {
	LitEmitterModel(BakedModel model) {
		super(model);
	}

	@Override
	public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource random, ModelData data, @Nullable RenderType layer) {
		return LightLook.edit(super.getQuads(state, side, random, data, layer));
	}
}
