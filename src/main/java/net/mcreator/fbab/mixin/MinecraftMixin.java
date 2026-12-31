package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.client.Minecraft;

import net.mcreator.fbab.compat.ClientEvents;

/** Avisa de cada clic de ataque antes de que el juego haga nada con el, tambien en modo aventura. */
@Mixin(Minecraft.class)
public abstract class MinecraftMixin {
	@Inject(method = "startAttack", at = @At("HEAD"))
	private void fbab$onAttack(CallbackInfoReturnable<Boolean> info) {
		ClientEvents.attack();
	}
}
