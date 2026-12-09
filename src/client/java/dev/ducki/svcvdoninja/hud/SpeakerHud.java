package dev.ducki.svcvdoninja.hud;

import dev.ducki.svcvdoninja.bridge.BridgeManager;
import dev.ducki.svcvdoninja.bridge.VdoSpeaker;
import dev.ducki.svcvdoninja.config.ModConfig;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;

import java.util.List;

/**
 * Shows the VDO.Ninja participants that are currently talking, using their
 * VDO.Ninja display names (stream labels).
 */
public class SpeakerHud implements HudElement {
	private static final Identifier ID = Identifier.fromNamespaceAndPath("svc-vdoninja", "speakers");
	private static final int COLOR = 0xFFFFFFFF;

	public static void register() {
		HudElementRegistry.addLast(ID, new SpeakerHud());
	}

	@Override
	public void update(DeltaTracker deltaTracker) {
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		if (!ModConfig.get().effective(BridgeManager.get().getCurrentServer()).hud) {
			return;
		}
		List<VdoSpeaker> talking = BridgeManager.get().getTalkingSpeakers();
		if (talking.isEmpty()) {
			return;
		}
		Minecraft client = Minecraft.getInstance();
		int y = 4;
		graphics.drawString(client.font, "VDO.Ninja:", 4, y, COLOR);
		y += 10;
		for (VdoSpeaker speaker : talking) {
			graphics.drawString(client.font, speaker.name + " is talking", 4, y, COLOR);
			y += 10;
			if (y > 120) {
				break;
			}
		}
	}
}
