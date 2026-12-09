package dev.ducki.svcvdoninja;

import dev.ducki.svcvdoninja.bridge.BridgeManager;
import dev.ducki.svcvdoninja.command.VdoCommands;
import dev.ducki.svcvdoninja.config.ModConfig;
import dev.ducki.svcvdoninja.hud.SpeakerHud;
import dev.ducki.svcvdoninja.vdo.ServerNames;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SvcVdoNinjaClient implements ClientModInitializer {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");

	@Override
	public void onInitializeClient() {
		ModConfig.get().save();
		VdoCommands.register();
		SpeakerHud.register();

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) ->
				BridgeManager.get().shutdownSession());

		LOGGER.info("SVC <-> VDO.Ninja bridge initialized");
	}
}
