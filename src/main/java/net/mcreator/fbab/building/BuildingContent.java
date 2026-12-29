package net.mcreator.fbab.building;

import java.util.function.Function;
import java.util.function.ToIntFunction;

import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.SlabBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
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
	/** Los que aguantan todo lo que hace el wither. Forma parte de la etiqueta wither_immune del juego. */
	public static final TagKey<Block> WITHER_PROOF = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "wither_proof"));
	/** La resistencia de la roca madre. */
	public static final float UNBREAKABLE = 3600000;
	/**
	 * Un creeper o la dinamita no rompen un bloque pegado a ellos; un cristal del End o un creeper electrico
	 * abren un hueco en la primera capa.
	 */
	public static final float RESISTANCE = 18;
	public static Block LAMP, PANEL;
	public static BlockEntityType<ForerunnerPanelBlockEntity> PANEL_ENTITY;
	public static SoundEvent PANEL_ON, PANEL_OFF;

	private BuildingContent() {
	}

	public static void register() {
		Block block = register("forerunner_block", Block::new, state -> 0);
		register("forerunner_slab", SlabBlock::new, state -> 0);
		register("forerunner_stairs", properties -> new StairBlock(block.defaultBlockState(), properties), state -> 0);
		register("forerunner_glass", properties -> new ForerunnerGlassBlock(properties.sound(BlockSoundSets.GLASS).explosionResistance(6).noOcclusion().isValidSpawn((state, level, pos, type) -> false).isRedstoneConductor((state, level, pos) -> false).isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos, box) -> false)), state -> 0);
		// Se enciende con redstone igual que la lampara del juego, y alumbra como una antorcha.
		LAMP = register("forerunner_lamp", ForerunnerLampBlock::new, state -> state.getValue(RedstoneLampBlock.LIT) ? 14 : 0);
		PANEL_ON = sound("forerunner_panel_on");
		PANEL_OFF = sound("forerunner_panel_off");
		PANEL = register("forerunner_panel", ForerunnerPanelBlock::new, state -> state.getValue(ForerunnerPanelBlock.POWERED) ? 7 : 3);
		PANEL_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "forerunner_panel"), FabricBlockEntityTypeBuilder.create(ForerunnerPanelBlockEntity::new, PANEL).build());
		PayloadTypeRegistry.serverboundPlay().register(SetPanelPayload.TYPE, SetPanelPayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(SetPanelPayload.TYPE, (payload, context) -> payload.handle(context.player()));
		UseBlockCallback.EVENT.register(ForerunnerPanelBlock::openMenu);
	}

	public static SoundEvent sound(String name) {
		Identifier id = Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
		return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
	}

	/** Con la dureza de los ladrillos del juego. */
	public static Block register(String name, Function<BlockBehaviour.Properties, Block> factory, ToIntFunction<BlockState> light) {
		Identifier id = Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, name);
		Block block = Blocks.register(ResourceKey.create(Registries.BLOCK, id), factory, BlockBehaviour.Properties.of().sound(BlockSoundSets.STONE).strength(2f, RESISTANCE).requiresCorrectToolForDrops().lightLevel(light));
		Item item = Items.registerItem(ResourceKey.create(Registries.ITEM, id), properties -> new BlockItem(block, properties), new Item.Properties());
		CreativeModeTabEvents.modifyOutputEvent(ForerunnerBridgesAndBarriersModTabs.TAB_FORERUNNER_TECH).register(output -> output.accept(item));
		return block;
	}
}
