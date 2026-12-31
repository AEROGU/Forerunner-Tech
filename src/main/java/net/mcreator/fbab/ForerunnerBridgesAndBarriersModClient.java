package net.mcreator.fbab;

import net.minecraft.client.core.registries.ClientRegistries;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;
import net.neoforged.neoforge.registries.RegisterEvent;

import net.mcreator.fbab.client.ConfigScreen;
import net.mcreator.fbab.client.DomeRenderer;
import net.mcreator.fbab.client.DoorRenderer;
import net.mcreator.fbab.client.LiftRenderer;
import net.mcreator.fbab.client.LightHits;
import net.mcreator.fbab.client.LightSheets;
import net.mcreator.fbab.client.LightSparks;
import net.mcreator.fbab.client.PanelScreen;
import net.mcreator.fbab.compat.ClientEvents;

@Mod(value = ForerunnerBridgesAndBarriersMod.MODID, dist = Dist.CLIENT)
public class ForerunnerBridgesAndBarriersModClient {
	public ForerunnerBridgesAndBarriersModClient(IEventBus bus, ModContainer container) {
		ClientEvents.register(bus);
		// Los registros del cliente se abren todos a la vez, despues de los comunes y antes de cargar los modelos.
		bus.addListener((RegisterEvent event) -> {
			if (event.getRegistryKey().equals(ClientRegistries.MENU_SCREEN))
				registerAll();
		});
		container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new ConfigScreen(parent));
	}

	private static void registerAll() {
		LightSheets.register();
		DomeRenderer.register();
		LiftRenderer.register();
		DoorRenderer.register();
		PanelScreen.register();
		LightHits.register();
		LightSparks.register();
		ConfigScreen.register();
	}
}
