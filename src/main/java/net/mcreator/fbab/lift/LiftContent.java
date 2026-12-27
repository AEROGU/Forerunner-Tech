package net.mcreator.fbab.lift;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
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
		LIFT = Blocks.register(ResourceKey.create(Registries.BLOCK, id("gravity_lift")), LiftBlock::new, BlockBehaviour.Properties.of());
		LIFT_ITEM = Items.registerItem(ResourceKey.create(Registries.ITEM, id("gravity_lift")), properties -> new BlockItem(LIFT, properties), new Item.Properties());
		LIFT_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("gravity_lift"), FabricBlockEntityTypeBuilder.create(LiftBlockEntity::new, LIFT).build());
		HUM = sound("gravity_lift_hum");
		RIDE = sound("gravity_lift_ride");
		LAUNCH = sound("gravity_lift_launch");
		CUSHION = sound("gravity_lift_cushion");
		ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> !source.is(DamageTypes.FALL) || !LiftBlockEntity.catches(entity));
		CreativeModeTabEvents.modifyOutputEvent(ForerunnerBridgesAndBarriersModTabs.TAB_FORERUNNER_TECH).register(output -> output.accept(LIFT_ITEM));
		PayloadTypeRegistry.serverboundPlay().register(SetLiftPayload.TYPE, SetLiftPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SetLiftPayload.TYPE, (payload, context) -> payload.handle(context.player()));
	}

	private static SoundEvent sound(String name) {
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id(name), SoundEvent.createVariableRangeEvent(id(name)));
	}

	private static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
	}
}
