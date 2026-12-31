package net.mcreator.fbab.mixin;

import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;

import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;

/**
 * Sodium apunta por distancia las secciones con muchas caras transparentes, como las de un domo grande, para reordenarlas al moverse la camara.
 * Si dos caen en la misma distancia, al quitar una borra las dos: la otra se queda con un orden viejo y la cupula tapa el agua de detras.
 * Aqui cada seccion recibe una distancia propia, la siguiente que quede libre, y asi al quitar una no se pierde ninguna mas.
 * Va en su propia lista de mixins, que no es obligatoria: si Sodium cambia por dentro, se queda sin esto pero el juego arranca.
 */
@Pseudo
@Mixin(targets = "net.caffeinemc.mods.sodium.client.render.chunk.translucent_sorting.trigger.DirectTriggers", remap = false)
public abstract class SodiumDirectTriggersMixin {
	@Shadow
	@Final
	private Double2ObjectRBTreeMap<?> directTriggerSections;

	@ModifyVariable(method = "insertTrigger", at = @At("HEAD"), argsOnly = true, ordinal = 0, require = 0)
	private double fbab$ownKey(double key) {
		while (Double.isFinite(key) && directTriggerSections.containsKey(key))
			key = Math.nextUp(key);
		return key;
	}

	/** Por redondeo este coseno puede pasar de 1 al volver la camara al mismo sitio: la distancia sale NaN y la seccion tampoco se reordena mas. */
	@ModifyReturnValue(method = "angleCos", at = @At("RETURN"), require = 0)
	private static double fbab$validCos(double cos) {
		return Double.isNaN(cos) ? 0 : Math.min(cos, 1);
	}
}
