package net.mcreator.fbab.building;

import java.util.function.Function;
import java.util.function.ToIntFunction;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModTabs;

/**
 * Bloques de construccion que casan con el bloque conductor. Nada de este paquete lo genera
 * MCreator: lo llama el bloque de codigo de usuario "mod init" de ForerunnerBridgesAndBarriersMod.
 */
public final class BuildingContent {
	public static Block LAMP;

	private BuildingContent() {
	}

	public static void register() {
		register("forerunner_block", Block::new, state -> 0);
		// Se enciende con redstone igual que la lampara del juego, y alumbra como una antorcha.
		LAMP = register("forerunner_lamp", RedstoneLampBlock::new, state -> state.getValue(RedstoneLampBlock.LIT) ? 14 : 0);
	}

	/** Con la dureza y la resistencia de los ladrillos del juego. */
	private static Block register(String name, Function<BlockBehaviour.Properties, Block> factory, ToIntFunction<BlockState> light) {
		Identifier id = Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
		Block block = Blocks.register(ResourceKey.create(Registries.BLOCK, id), factory, BlockBehaviour.Properties.of().sound(BlockSoundSets.STONE).strength(2f, 6f).requiresCorrectToolForDrops().lightLevel(light));
		Item item = Items.registerItem(ResourceKey.create(Registries.ITEM, id), properties -> new BlockItem(block, properties), new Item.Properties());
		CreativeModeTabEvents.modifyOutputEvent(ForerunnerBridgesAndBarriersModTabs.TAB_FORERUNNER_TECH).register(output -> output.accept(item));
		return block;
	}
}
