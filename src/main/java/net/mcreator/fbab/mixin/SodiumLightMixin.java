package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import net.mcreator.fbab.dome.DomeFieldBlock;

/** Sodium guarda si cada posicion brilla: se guarda siempre lo que es, y al dibujar el agua de un domo no se le hace caso. */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.model.light.data.LightDataAccess", remap = false)
public abstract class SodiumLightMixin {
	@WrapMethod(method = "compute(III)I", require = 0)
	private int fbab$compute(int x, int y, int z, Operation<Integer> original) {
		boolean unlit = DomeFieldBlock.setUnlit(false);
		try {
			return original.call(x, y, z);
		} finally {
			DomeFieldBlock.setUnlit(unlit);
		}
	}

	@ModifyReturnValue(method = "unpackEM(I)Z", at = @At("RETURN"), require = 0)
	private static boolean fbab$unlit(boolean emissive) {
		return emissive && !DomeFieldBlock.isUnlit();
	}
}
