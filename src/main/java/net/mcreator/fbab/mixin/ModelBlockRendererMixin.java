package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.BlockQuadOutput;
import net.minecraft.client.renderer.block.ModelBlockRenderer;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeFieldBlock;

/**
 * El agua que un domo retiene se dibuja con el bloque del campo: el brillo del campo no debe iluminarla. La cupula lleva el suyo en sus caras.
 * En Fabric basta con hacerlo al emitir cada cara; aqui la luz se calcula despues, con todas ya juntas.
 */
@Mixin(ModelBlockRenderer.class)
public abstract class ModelBlockRendererMixin {
	@WrapMethod(method = "tesselateBlock")
	private void fbab$unlit(BlockQuadOutput output, float x, float y, float z, BlockAndTintGetter level, BlockPos pos, BlockState state, BlockStateModel model, long seed, Operation<Void> original) {
		if (state.is(DomeContent.FIELD)) {
			DomeFieldBlock.drawUnlit(() -> original.call(output, x, y, z, level, pos, state, model, seed));
		} else {
			original.call(output, x, y, z, level, pos, state, model, seed);
		}
	}
}
