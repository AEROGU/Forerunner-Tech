package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import net.mcreator.fbab.client.DomeWater;

/** Lo mismo que LiquidBlockRendererMixin cuando esta Sodium, que dibuja el agua por su cuenta. Si Sodium cambia por dentro, el agua se ve como sin esto. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.compile.pipeline.DefaultFluidRenderer", remap = false)
public abstract class SodiumFluidRendererMixin {
	@Inject(method = "isFullBlockFluidOccluded", at = @At("HEAD"), cancellable = true, require = 0)
	private void fbab$hideFace(BlockAndTintGetter level, BlockPos pos, Direction face, BlockState state, FluidState fluid, CallbackInfoReturnable<Boolean> cir) {
		if (DomeWater.hides(level, pos, face))
			cir.setReturnValue(true);
	}
}
