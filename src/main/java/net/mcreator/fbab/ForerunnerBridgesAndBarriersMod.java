package net.mcreator.fbab;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import net.minecraft.core.registries.Registries;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.RegisterEvent;

import net.mcreator.fbab.building.BuildingContent;
import net.mcreator.fbab.compat.Net;
import net.mcreator.fbab.conduit.ConduitContent;
import net.mcreator.fbab.dome.DomeContent;
import net.mcreator.fbab.door.DoorContent;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModBlocks;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModItems;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModSounds;
import net.mcreator.fbab.init.ForerunnerBridgesAndBarriersModTabs;
import net.mcreator.fbab.lift.LiftContent;
import net.mcreator.fbab.shield.ShieldContent;

@Mod(ForerunnerBridgesAndBarriersMod.MODID)
public class ForerunnerBridgesAndBarriersMod {
	public static final Logger LOGGER = LogManager.getLogger(ForerunnerBridgesAndBarriersMod.class);
	public static final String MODID = "forerunner_bridges_and_barriers";

	public ForerunnerBridgesAndBarriersMod(IEventBus bus) {
		// Mientras duran los RegisterEvent todos los registros estan abiertos: se registra todo de una vez, con los bloques.
		bus.addListener((RegisterEvent event) -> {
			if (event.getRegistryKey().equals(Registries.BLOCK))
				registerAll();
		});
		Net.register(bus);
	}

	private static void registerAll() {
		LOGGER.info("Initializing ForerunnerBridgesAndBarriersMod");
		ForerunnerBridgesAndBarriersModSounds.load();
		ForerunnerBridgesAndBarriersModTabs.load();
		ForerunnerBridgesAndBarriersModBlocks.load();
		ForerunnerBridgesAndBarriersModItems.load();
		DomeContent.register();
		ConduitContent.register();
		BuildingContent.register();
		DoorContent.register();
		LiftContent.register();
		ShieldContent.register();
	}
}
