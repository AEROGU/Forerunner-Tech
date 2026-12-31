package net.mcreator.fbab.conduit;

import net.mcreator.fbab.compat.Content;
import net.mcreator.fbab.compat.Events;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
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
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "forerunner_conduit");
		CONDUIT = Content.block(id, ConduitBlock::new, BlockBehaviour.Properties.of());
		CONDUIT_ITEM = Content.item(id, properties -> new BlockItem(CONDUIT, properties), new Item.Properties());
		Content.addToTab(CONDUIT_ITEM);
		// No basta con CHUNK_LOAD: un chunk que aun seguia en memoria vuelve a estar activo sin cargarse de nuevo.
		Events.onChunkReady((level, chunk) -> CONDUIT.onChunkReady(level, chunk));
		Events.onLevelTick(level -> CONDUIT.onTickEnd(level));
	}
}
