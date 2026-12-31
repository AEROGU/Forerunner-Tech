package net.mcreator.fbab.dome;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.mcreator.fbab.compat.Content;
import net.mcreator.fbab.compat.Events;
import net.mcreator.fbab.compat.Net;

import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.inventory.MenuType;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.RegisterEvent;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.block.LightWireBlock;

/**
 * Registro de todo lo del domo. Nada de este paquete lo genera MCreator: lo llama el bloque de
 * codigo de usuario "mod init" de ForerunnerBridgesAndBarriersMod.
 */
public final class DomeContent {
	public static Block EMITTER;
	public static Block FIELD;
	public static Item EMITTER_ITEM;
	public static BlockEntityType<DomeEmitterBlockEntity> EMITTER_ENTITY;
	public static MenuType<DomeEmitterMenu> EMITTER_MENU;
	public static SimpleParticleType STEAM;

	private DomeContent() {
	}

	public static void register() {
		EMITTER = Content.block(id("dome_emitter"), DomeEmitterBlock::new, BlockBehaviour.Properties.of());
		FIELD = Content.block(id("dome_field"), DomeFieldBlock::new, BlockBehaviour.Properties.of());
		EMITTER_ITEM = Content.item(id("dome_emitter"), properties -> new BlockItem(EMITTER, properties), new Item.Properties());
		EMITTER_ENTITY = Content.blockEntity(id("dome_emitter"), DomeEmitterBlockEntity::new, EMITTER);
		EMITTER_MENU = Registry.register(BuiltInRegistries.MENU, id("dome_emitter"), IMenuTypeExtension.create((id, inventory, data) -> new DomeEmitterMenu(id, inventory, data.readBlockPos())));
		STEAM = Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("steam"), new SimpleParticleType(false));
		Content.addToTab(EMITTER_ITEM);
		Net.toServer(SetDomeRadiusPayload.TYPE, SetDomeRadiusPayload.CODEC, (payload, player) -> payload.handle(player));
		Net.toClient(DomeHeatPayload.TYPE, DomeHeatPayload.CODEC);
		Events.onLevelTick(level -> DomeFields.get(level).tick(level));
	}

	/** Si ese bloque es parte de un campo: el campo mismo, o un haz de energia que lo cruza. */
	public static boolean isField(BlockState state) {
		return state.is(FIELD) || LightWireBlock.crossesField(state);
	}

	private static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
	}
}
