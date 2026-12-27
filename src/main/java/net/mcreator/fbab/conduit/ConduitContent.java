package net.mcreator.fbab.conduit;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerChunkEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModTabs;

/**
 * Registro del bloque conductor. Nada de este paquete lo genera MCreator: lo llama el bloque de
 * codigo de usuario "mod init" de ForerunnerBridgesAndBarriersMod.
 */
public final class ConduitContent {
	public static ConduitBlock CONDUIT;
	public static Item CONDUIT_ITEM;

	private ConduitContent() {
	}

	public static void register() {
		Identifier id = Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "forerunner_conduit");
		CONDUIT = (ConduitBlock) Blocks.register(ResourceKey.create(Registries.BLOCK, id), ConduitBlock::new, BlockBehaviour.Properties.of());
		CONDUIT_ITEM = Items.registerItem(ResourceKey.create(Registries.ITEM, id), properties -> new BlockItem(CONDUIT, properties), new Item.Properties());
		CreativeModeTabEvents.modifyOutputEvent(ForerunnerBridgesAndBarriersModTabs.TAB_FORERUNNER_TECH).register(output -> output.accept(CONDUIT_ITEM));
		// No basta con CHUNK_LOAD: un chunk que aun seguia en memoria vuelve a estar activo sin cargarse de nuevo.
		ServerChunkEvents.FULL_CHUNK_STATUS_CHANGE.register((level, chunk, from, to) -> {
			if (from == FullChunkStatus.INACCESSIBLE)
				CONDUIT.onChunkReady(level, chunk);
		});
		ServerTickEvents.END_LEVEL_TICK.register(level -> CONDUIT.onTickEnd(level));
	}
}
