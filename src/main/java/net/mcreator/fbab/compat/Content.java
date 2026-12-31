package net.mcreator.fbab.compat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.shapes.VoxelShape;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;

/**
 * Registro de bloques, objetos y demas, con las mismas formas que en la version de Fabric. NeoForge abre todos los
 * registros a la vez mientras duran sus RegisterEvent, asi que basta con llamar a todo desde el primero.
 */
public final class Content {
	/** Lo que se anade a la pestana del modo creativo despues de lo que puso MCreator. */
	private static final List<Item> TAB = new ArrayList<>();

	private Content() {
	}

	public static ResourceLocation id(String name) {
		return ResourceLocation.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
	}

	public static <B extends Block> B block(ResourceLocation id, Function<BlockBehaviour.Properties, B> factory, BlockBehaviour.Properties properties) {
		return Registry.register(BuiltInRegistries.BLOCK, id, factory.apply(properties));
	}

	public static <I extends Item> I item(ResourceLocation id, Function<Item.Properties, I> factory, Item.Properties properties) {
		return Registry.register(BuiltInRegistries.ITEM, id, factory.apply(properties));
	}

	public static SoundEvent sound(ResourceLocation id) {
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}

	public static <T extends BlockEntity> BlockEntityType<T> blockEntity(ResourceLocation id, BlockEntityType.BlockEntitySupplier<T> factory, Block... blocks) {
		return Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, id, BlockEntityType.Builder.of(factory, blocks).build(null));
	}

	public static void addToTab(Item item) {
		TAB.add(item);
	}

	public static List<Item> tab() {
		return TAB;
	}

	/** Una forma por estado, sin repetirla para los que solo se distinguen en las propiedades que no la cambian. */
	public static Function<BlockState, VoxelShape> shapes(Block block, Function<BlockState, VoxelShape> shape, Property<?>... ignored) {
		Map<BlockState, VoxelShape> different = new HashMap<>(), all = new HashMap<>();
		for (BlockState state : block.getStateDefinition().getPossibleStates()) {
			BlockState key = state;
			for (Property<?> property : ignored)
				key = first(key, property);
			all.put(state, different.computeIfAbsent(key, shape));
		}
		return all::get;
	}

	private static <T extends Comparable<T>> BlockState first(BlockState state, Property<T> property) {
		return state.setValue(property, property.getPossibleValues().iterator().next());
	}
}
