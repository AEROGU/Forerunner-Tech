package net.mcreator.fbab.door;

import net.mcreator.fbab.compat.Content;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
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
		DOOR_ENTITY = Content.blockEntity(Content.id("forerunner_door"), ForerunnerDoorBlockEntity::new, DOOR);
		OPEN = BuildingContent.sound("forerunner_door_open");
		CLOSE = BuildingContent.sound("forerunner_door_close");
	}
}
