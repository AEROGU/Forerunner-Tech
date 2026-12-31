package net.mcreator.fbab;

import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.RegisterMenuScreensEvent;
import net.neoforged.neoforge.client.event.RegisterParticleProvidersEvent;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

import net.mcreator.fbab.client.ConfigScreen;
import net.mcreator.fbab.client.DomeEmitterScreen;
import net.mcreator.fbab.client.DomeRenderer;
import net.mcreator.fbab.client.DoorRenderer;
import net.mcreator.fbab.client.LiftRenderer;
import net.mcreator.fbab.client.LightHits;
import net.mcreator.fbab.client.LightSheets;
import net.mcreator.fbab.client.LightSparks;
import net.mcreator.fbab.client.PanelScreen;
import net.mcreator.fbab.client.SteamParticle;
import net.mcreator.fbab.compat.ClientEvents;
import net.mcreator.fbab.dome.DomeContent;

/** Lo que solo existe en el cliente. */
@Mod(value = ForerunnerBridgesAndBarriersMod.MODID, dist = Dist.CLIENT)
public class ForerunnerBridgesAndBarriersModClient {
	private static boolean ready;

	public ForerunnerBridgesAndBarriersModClient(IEventBus bus, ModContainer container) {
		ClientEvents.register(bus);
		// Los modelos se cargan a la vez que el resto del arranque: lo que pase antes debe encontrarlo todo registrado.
		bus.addListener((RegisterMenuScreensEvent event) -> event.register(DomeContent.EMITTER_MENU, DomeEmitterScreen::new));
		bus.addListener((RegisterParticleProvidersEvent event) -> event.registerSpriteSet(DomeContent.STEAM, sprites -> (type, level, x, y, z, dx, dy, dz) -> new SteamParticle(level, x, y, z, dy, sprites)));
		bus.addListener((ModelEvent.RegisterAdditional event) -> registerAll());
		bus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(ForerunnerBridgesAndBarriersModClient::registerAll));
		container.registerExtensionPoint(IConfigScreenFactory.class, (mod, parent) -> new ConfigScreen(parent));
	}

	private static synchronized void registerAll() {
		if (ready)
			return;
		ready = true;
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
