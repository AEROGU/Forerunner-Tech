package net.mcreator.fbab.mixin;

import java.util.List;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

import net.mcreator.fbab.shield.LightBlast;

/** Las explosiones danan las luces. Vale para las de cualquier mod. */
@Mixin(Explosion.class)
public abstract class ExplosionMixin {
	@Shadow
	@Final
	private Level level;
	@Shadow
	@Final
	private double x;
	@Shadow
	@Final
	private double y;
	@Shadow
	@Final
	private double z;
	@Shadow
	@Final
	private float radius;
	@Shadow
	@Final
	private Explosion.BlockInteraction blockInteraction;
	@Unique
	private List<LightBlast> fbab$blasts = List.of();

	@Inject(method = "explode", at = @At("HEAD"))
	private void fbab$findLights(CallbackInfo info) {
		// Las cargas de viento solo empujan. Su golpe directo ya cuenta como proyectil.
		if (level instanceof ServerLevel server && blockInteraction != Explosion.BlockInteraction.TRIGGER_BLOCK)
			fbab$blasts = LightBlast.find(server, new Vec3(x, y, z), radius);
	}

	@Inject(method = "explode", at = @At("RETURN"))
	private void fbab$hitLights(CallbackInfo info) {
		for (LightBlast blast : fbab$blasts)
			blast.apply((ServerLevel) level);
	}
}
