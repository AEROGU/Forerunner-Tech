package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.world.entity.projectile.arrow.AbstractArrow;
import net.minecraft.world.phys.AABB;

import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;

/**
 * Las flechas se quedan clavadas en la luz blanda. El juego comprueba si siguen apoyadas sin decir
 * quien pregunta, y la luz blanda solo es solida para los proyectiles: sin esto volverian a caer y
 * a golpearla una y otra vez, y no dejarian que se curase.
 */
@Mixin(AbstractArrow.class)
public abstract class AbstractArrowMixin {
	@Inject(method = "shouldFall", at = @At("RETURN"), cancellable = true)
	private void fbab$stayInSoftLight(CallbackInfoReturnable<Boolean> info) {
		if (!info.getReturnValueZ())
			return;
		AbstractArrow arrow = (AbstractArrow) (Object) this;
		if (arrow.level().getBlockStates(new AABB(arrow.position(), arrow.position()).inflate(0.06)).anyMatch(state -> state.is(ForerunnerBridgesAndBarriersModBlocks.FLUID_BARRIER)))
			info.setReturnValue(false);
	}
}
