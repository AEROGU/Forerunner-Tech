package net.mcreator.fbab.shield;

import net.mcreator.fbab.compat.Events;
import net.mcreator.fbab.compat.Net;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/**
 * Registro de todo lo que hace que las luces se puedan atacar. Nada de este paquete lo genera
 * MCreator: lo llama el bloque de codigo de usuario "mod init" de ForerunnerBridgesAndBarriersMod.
 */
public final class ShieldContent {
	/** Alarma de un emisor cuya luz esta a punto de caer, y estatica mientras se recarga. */
	public static SoundEvent WARNING, RECHARGE;

	private ShieldContent() {
	}

	public static void register() {
		WARNING = sound("light_warning");
		RECHARGE = sound("light_recharge");
		Net.toClient(LightHitPayload.TYPE, LightHitPayload.CODEC);
		Net.toClient(LightStressPayload.TYPE, LightStressPayload.CODEC);
		Net.toClient(ConfigPayload.TYPE, ConfigPayload.CODEC);
		Net.toServer(StrikeLightPayload.TYPE, StrikeLightPayload.CODEC, (payload, player) -> payload.handle(player));
		Net.toServer(ConfigPayload.TYPE, ConfigPayload.CODEC, (payload, player) -> payload.handle(player));
		Events.onLevelTick(level -> LightShields.get(level).tick(level));
	}

	private static SoundEvent sound(String name) {
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}
}
