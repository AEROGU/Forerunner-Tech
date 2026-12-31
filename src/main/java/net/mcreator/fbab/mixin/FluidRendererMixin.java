package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.FluidRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import net.mcreator.fbab.client.DomeWater;
import net.mcreator.fbab.dome.DomeFieldBlock;

/** Quita las caras del agua que un domo retiene, y evita que el brillo del campo ilumine el agua que lo toca. */
@Mixin(FluidRenderer.class)
public abstract class FluidRendererMixin {
	@WrapMethod(method = "tesselate")
	private void fbab$unlit(BlockAndTintGetter level, BlockPos pos, FluidRenderer.Output output, BlockState state, FluidState fluid, Operation<Void> original) {
		DomeFieldBlock.drawUnlit(() -> original.call(level, pos, output, state, fluid));
	}

	@WrapOperation(method = "tesselate", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/FluidRenderer;shouldRenderFace(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	private boolean fbab$hideSide(FluidState fluid, BlockState state, Direction face, BlockState next, Operation<Boolean> original, @Local(argsOnly = true) BlockAndTintGetter level, @Local(argsOnly = true) BlockPos pos) {
		return original.call(fluid, state, face, next) && !DomeWater.hides(level, pos, face);
	}

	@WrapOperation(method = "tesselate", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/FluidRenderer;isNeighborSameFluid(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/material/FluidState;)Z"))
	private boolean fbab$hideTop(FluidState fluid, FluidState next, Operation<Boolean> original, @Local(argsOnly = true) BlockAndTintGetter level, @Local(argsOnly = true) BlockPos pos) {
		return original.call(fluid, next) || DomeWater.hides(level, pos, Direction.UP);
	}
}
