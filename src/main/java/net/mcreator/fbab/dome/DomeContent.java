package net.mcreator.fbab.dome;

import net.fabricmc.fabric.api.menu.v1.ExtendedMenuType;
import net.fabricmc.fabric.api.particle.v1.FabricParticleTypes;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.world.inventory.MenuType;
import java.util.function.Function;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.block.LightWireBlock;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModTabs;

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
		EMITTER = block("dome_emitter", DomeEmitterBlock::new);
		FIELD = block("dome_field", DomeFieldBlock::new);
		EMITTER_ITEM = Items.registerItem(ResourceKey.create(Registries.ITEM, id("dome_emitter")), properties -> new BlockItem(EMITTER, properties), new Item.Properties());
		EMITTER_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id("dome_emitter"), FabricBlockEntityTypeBuilder.create(DomeEmitterBlockEntity::new, EMITTER).build());
		EMITTER_MENU = Registry.register(BuiltInRegistries.MENU, id("dome_emitter"), new ExtendedMenuType<>(DomeEmitterMenu::new, BlockPos.STREAM_CODEC));
		STEAM = Registry.register(BuiltInRegistries.PARTICLE_TYPE, id("steam"), FabricParticleTypes.simple());
		CreativeModeTabEvents.modifyOutputEvent(ForerunnerBridgesAndBarriersModTabs.TAB_FORERUNNER_TECH).register(output -> output.accept(EMITTER_ITEM));
		PayloadTypeRegistry.serverboundPlay().register(SetDomeRadiusPayload.TYPE, SetDomeRadiusPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(DomeHeatPayload.TYPE, DomeHeatPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SetDomeRadiusPayload.TYPE, (payload, context) -> payload.handle(context.player()));
		ServerTickEvents.END_LEVEL_TICK.register(level -> DomeFields.get(level).tick(level));
	}

	/** Si ese bloque es parte de un campo: el campo mismo, o un haz de energia que lo cruza. */
	public static boolean isField(BlockState state) {
		return state.is(FIELD) || LightWireBlock.crossesField(state);
	}

	private static Block block(String name, Function<BlockBehaviour.Properties, Block> factory) {
		return Blocks.register(ResourceKey.create(Registries.BLOCK, id(name)), factory, BlockBehaviour.Properties.of());
	}

	private static Identifier id(String name) {
		return Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
	}
}
