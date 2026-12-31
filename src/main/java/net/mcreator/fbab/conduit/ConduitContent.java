package net.mcreator.fbab.conduit;

import net.mcreator.fbab.compat.Events;
import net.mcreator.fbab.compat.Content;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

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
		Content.addToTab(CONDUIT_ITEM);
		// No basta con el aviso de carga: un chunk que aun seguia en memoria vuelve a estar activo sin cargarse de nuevo.
		Events.onChunkReady((level, chunk) -> CONDUIT.onChunkReady(level, chunk));
		Events.onLevelTick(level -> CONDUIT.onTickEnd(level));
	}
}
