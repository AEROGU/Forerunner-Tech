package net.mcreator.fbab.door;

import net.fabricmc.fabric.api.object.builder.v1.block.entity.FabricBlockEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntityType;

import net.mcreator.fbab.ForerunnerBridgesAndBarriersMod;
import net.mcreator.fbab.building.BuildingContent;

/** Registro de la puerta. Nada de este paquete lo genera MCreator. */
public final class DoorContent {
	public static Block DOOR;
	public static BlockEntityType<ForerunnerDoorBlockEntity> DOOR_ENTITY;
	public static SoundEvent OPEN, CLOSE;

	private DoorContent() {
	}

	public static void register() {
		DOOR = BuildingContent.register("forerunner_door", ForerunnerDoorBlock::new, state -> 0);
		DOOR_ENTITY = Registry.register(BuiltInRegistries.BLOCK_ENTITY_TYPE, Identifier.fromNamespaceAndPath(ForerunnerBridgesAndBarriersMod.MODID, "forerunner_door"), FabricBlockEntityTypeBuilder.create(ForerunnerDoorBlockEntity::new, DOOR).build());
		OPEN = BuildingContent.sound("forerunner_door_open");
		CLOSE = BuildingContent.sound("forerunner_door_close");
	}
}
