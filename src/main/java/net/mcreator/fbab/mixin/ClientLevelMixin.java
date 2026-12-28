package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.client.DomeWater;
import net.mcreator.fbab.client.LightSheets;

/** Avisa a LightSheets de cada bloque que cambia. Los chunks que se cargan no pasan por aqui. */
@Mixin(ClientLevel.class)
public abstract class ClientLevelMixin {
	@Inject(method = "setBlocksDirty", at = @At("HEAD"))
	private void fbab$onBlockChanged(BlockPos pos, BlockState oldState, BlockState newState, CallbackInfo ci) {
		LightSheets.onBlockChanged(pos, oldState, newState);
		DomeWater.onBlockChanged((ClientLevel) (Object) this, pos, oldState, newState);
	}
}
