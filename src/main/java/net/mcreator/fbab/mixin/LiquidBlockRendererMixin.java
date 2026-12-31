package net.mcreator.fbab.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.mcreator.fbab.dome.DomeFieldBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;

import net.minecraft.client.renderer.block.LiquidBlockRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import net.mcreator.fbab.client.DomeWater;

/** Quita las caras del agua que un domo retiene, y evita que el brillo del campo ilumine el agua que lo toca. */
@Mixin(LiquidBlockRenderer.class)
public abstract class LiquidBlockRendererMixin {
	@WrapMethod(method = "tesselate")
	private void fbab$unlit(BlockAndTintGetter level, BlockPos pos, VertexConsumer buffer, BlockState state, FluidState fluid, Operation<Void> original) {
		DomeFieldBlock.drawUnlit(() -> original.call(level, pos, buffer, state, fluid));
	}

	@WrapOperation(method = "tesselate", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/LiquidBlockRenderer;shouldRenderFace(Lnet/minecraft/world/level/BlockAndTintGetter;Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	private boolean fbab$hideSide(BlockAndTintGetter level, BlockPos pos, FluidState fluid, BlockState state, Direction face, BlockState next, Operation<Boolean> original) {
		return original.call(level, pos, fluid, state, face, next) && !DomeWater.hides(level, pos, face);
	}

	@WrapOperation(method = "tesselate", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/block/LiquidBlockRenderer;isNeighborStateHidingOverlay(Lnet/minecraft/world/level/material/FluidState;Lnet/minecraft/world/level/block/state/BlockState;Lnet/minecraft/core/Direction;)Z"))
	private boolean fbab$hideTop(FluidState fluid, BlockState next, Direction face, Operation<Boolean> original, @Local(argsOnly = true) BlockAndTintGetter level, @Local(argsOnly = true) BlockPos pos) {
		return original.call(fluid, next, face) || DomeWater.hides(level, pos, Direction.UP);
	}
}
