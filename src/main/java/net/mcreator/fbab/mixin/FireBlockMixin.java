package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.shield.LightKind;

/**
 * La luz absorbe el calor: no se le puede prender fuego encima. Como el juego y los demas mods lo
 * preguntan antes de encenderlo, la llama no llega a aparecer; y si la luz crece por debajo de un
 * fuego, lo apaga.
 */
@Mixin(FireBlock.class)
public abstract class FireBlockMixin {
	@Inject(method = "canSurvive", at = @At("HEAD"), cancellable = true)
	private void fbab$notOnLight(BlockState state, LevelReader level, BlockPos pos, CallbackInfoReturnable<Boolean> info) {
		if (LightKind.struck(level.getBlockState(pos.below())) != null)
			info.setReturnValue(false);
	}
}
