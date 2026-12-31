package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;

/** Lo que en Fabric registra su API. NeoForge abre todos los registros a la vez, asi que basta con llamar a todo desde el primero. */
public final class Content {
	/** Lo que se anade a la pestana del modo creativo despues de lo que puso MCreator. */
	private static final List<Item> TAB = new ArrayList<>();

	private Content() {
	}

	public static <T extends BlockEntity> BlockEntityType<T> blockEntity(Identifier id, BlockEntityType.BlockEntitySupplier<T> factory, Block block) {
		return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id, new BlockEntityType<>(factory, Set.of(block)));
	}

	public static void addToTab(Item item) {
		TAB.add(item);
	}

	public static List<Item> tab() {
		return TAB;
	}
}
