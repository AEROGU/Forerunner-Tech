package net.mcreator.fbab.shield;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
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
		PayloadTypeRegistry.clientboundPlay().register(LightHitPayload.TYPE, LightHitPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(LightStressPayload.TYPE, LightStressPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(ConfigPayload.TYPE, ConfigPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(StrikeLightPayload.TYPE, StrikeLightPayload.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(ConfigPayload.TYPE, ConfigPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(StrikeLightPayload.TYPE, (payload, context) -> payload.handle(context.player()));
		ServerPlayNetworking.registerGlobalReceiver(ConfigPayload.TYPE, (payload, context) -> payload.handle(context.player()));
		ServerTickEvents.END_LEVEL_TICK.register(level -> LightShields.get(level).tick(level));
	}

	private static SoundEvent sound(String name) {
		Identifier id = Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}
}
