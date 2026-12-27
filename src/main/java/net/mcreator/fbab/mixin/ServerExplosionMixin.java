package net.mcreator.fbab.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.ServerExplosion;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.shield.LightBlast;

/** Las explosiones danan las luces. Vale para las de cualquier mod. */
@Mixin(ServerExplosion.class)
public abstract class ServerExplosionMixin {
	@Shadow
	@Final
	private ServerLevel level;
	@Shadow
	@Final
	private Vec3 center;
	@Shadow
	@Final
	private float radius;
	@Shadow
	@Final
	private Explosion.BlockInteraction blockInteraction;
	@Unique
	private List<LightBlast> fbab$blasts = List.of();

	@Inject(method = "explode", at = @At("HEAD"))
	private void fbab$findLights(CallbackInfoReturnable<Integer> info) {
		// Las cargas de viento solo empujan. Su golpe directo ya cuenta como proyectil.
		if (blockInteraction != Explosion.BlockInteraction.TRIGGER_BLOCK)
			fbab$blasts = LightBlast.find(level, center, radius);
	}

	@Inject(method = "explode", at = @At("RETURN"))
	private void fbab$hitLights(CallbackInfoReturnable<Integer> info) {
		for (LightBlast blast : fbab$blasts)
			blast.apply(level);
	}
}
