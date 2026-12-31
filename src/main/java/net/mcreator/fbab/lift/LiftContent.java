package net.mcreator.fbab.lift;

import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.mcreator.fbab.compat.Net;
import net.mcreator.fbab.compat.Content;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModTabs;

/**
 * Registro del elevador gravitatorio. Nada de este paquete lo genera MCreator: lo llama el bloque
 * de codigo de usuario "mod init" de ForerunnerBridgesAndBarriersMod.
 */
public final class LiftContent {
	public static Block LIFT;
	public static Item LIFT_ITEM;
	public static BlockEntityType<LiftBlockEntity> LIFT_ENTITY;
	/** Zumbido continuo, el tiron al entrar, el empujon al salir y el freno de emergencia. */
	public static SoundEvent HUM, RIDE, LAUNCH, CUSHION;

	private LiftContent() {
	}

	public static void register() {
		LIFT = Content.block(id("gravity_lift"), LiftBlock::new, BlockBehaviour.Properties.of());
		LIFT_ITEM = Content.item(id("gravity_lift"), properties -> new BlockItem(LIFT, properties), new Item.Properties());
		LIFT_ENTITY = Content.blockEntity(id("gravity_lift"), LiftBlockEntity::new, LIFT);
		HUM = sound("gravity_lift_hum");
		RIDE = sound("gravity_lift_ride");
		LAUNCH = sound("gravity_lift_launch");
		CUSHION = sound("gravity_lift_cushion");
		NeoForge.EVENT_BUS.addListener((LivingIncomingDamageEvent event) -> {
			if (event.getSource().is(DamageTypes.FALL) && LiftBlockEntity.catches(event.getEntity()))
				event.setCanceled(true);
		});
		Content.addToTab(LIFT_ITEM);
		Net.toServer(SetLiftPayload.TYPE, SetLiftPayload.CODEC, (payload, player) -> payload.handle(player));
	}

	private static SoundEvent sound(String name) {
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id(name), SoundEvent.createVariableRangeEvent(id(name)));
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
	}
}
