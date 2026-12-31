package net.mcreator.fbab.client;

import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.client.model.data.ModelData;

/**
 * Bloque que alumbra pero recibe la sombra de las esquinas como los de al lado. El juego se la quita a todo
 * lo que da luz, y en una pared a la sombra se veria como un cuadro mas claro.
 */
final class ShadedLightModel extends BakedModelWrapper<BakedModel> {
	ShadedLightModel(BakedModel model) {
		super(model);
	}

	/** Las lineas que brillan no la reciben: lo dicen sus caras. */
	@Override
	public TriState useAmbientOcclusion(BlockState state, ModelData data, RenderType layer) {
		return TriState.TRUE;
	}
}
