package net.mcreator.fbab;

import net.fabricmc.api.Environment;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.ClientModInitializer;

@Environment(EnvType.CLIENT)
public class ForerunnerBridgesAndBarriersModClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		// Start of user code block mod constructor
		// End of user code block mod constructor
		// Start of user code block mod init
		net.mcreator.fbab.client.LightSheets.register();
		net.mcreator.fbab.client.DomeRenderer.register();
		net.mcreator.fbab.client.LiftRenderer.register();
		net.mcreator.fbab.client.DoorRenderer.register();
		net.mcreator.fbab.client.PanelScreen.register();
		net.mcreator.fbab.client.LightHits.register();
		net.mcreator.fbab.client.LightSparks.register();
		net.mcreator.fbab.client.ConfigScreen.register();
		// End of user code block mod init
	}
	// Start of user code block mod methods
	// End of user code block mod methods
}