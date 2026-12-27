package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.phys.BlockHitResult;

import net.mcreator.fbab.shield.LightShields;

/** Avisa de los proyectiles que dan en una luz. Vale para los de cualquier mod. */
@Mixin(Projectile.class)
public abstract class ProjectileMixin {
	@Inject(method = "onHitBlock", at = @At("HEAD"))
	private void fbab$hitLight(BlockHitResult hit, CallbackInfo info) {
		LightShields.onProjectileHit((Projectile) (Object) this, hit);
	}
}
