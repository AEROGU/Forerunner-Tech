package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.wither.WitherBoss;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;

import net.mcreator.fbab.building.BuildingContent;

/**
 * El wither no puede con los bloques Forerunner. De sus craneos y de sus embestidas ya los protege la
 * etiqueta wither_immune del juego, pero no de la explosion con la que aparece.
 */
@Mixin(Entity.class)
public abstract class EntityMixin {
	@Inject(method = "getBlockExplosionResistance", at = @At("HEAD"), cancellable = true)
	private void fbab$stopWither(Explosion explosion, BlockGetter level, BlockPos pos, BlockState state, FluidState fluid, float resistance, CallbackInfoReturnable<Float> info) {
		if ((Object) this instanceof WitherBoss && state.is(BuildingContent.WITHER_PROOF))
			info.setReturnValue(BuildingContent.UNBREAKABLE);
	}
}
