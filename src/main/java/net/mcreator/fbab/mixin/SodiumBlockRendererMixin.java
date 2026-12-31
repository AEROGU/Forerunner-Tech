package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.dome.DomeFieldBlock;

/** Lo mismo que ModelBlockRendererMixin cuando esta Sodium, que dibuja los bloques por su cuenta. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.BlockRenderer", remap = false)
public abstract class SodiumBlockRendererMixin {
	@WrapMethod(method = "renderModel", require = 0)
	private void fbab$unlit(BlockStateModel model, BlockState state, BlockPos pos, BlockPos origin, Operation<Void> original) {
		if (state.is(DomeContent.FIELD)) {
			DomeFieldBlock.drawUnlit(() -> original.call(model, state, pos, origin));
		} else {
			original.call(model, state, pos, origin);
		}
	}
}
