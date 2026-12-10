package dev.ducki.svcvdoninja.screen;

import dev.ducki.svcvdoninja.bridge.BridgeManager;
import dev.ducki.svcvdoninja.config.ModConfig;
import dev.ducki.svcvdoninja.vdo.ServerNames;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Config screen reachable through Mod Menu. When a server is known (last
 * connection) it edits that server's entry; otherwise it edits the global
 * defaults.
 */
public class VdoConfigScreen extends Screen {
	private final Screen parent;
	private final String serverAddress;
	private final boolean perServer;
	private final ModConfig.ServerEntry draft;

	private EditBox urlBox;
	private EditBox nameBox;
	private EditBox groupBox;

	public VdoConfigScreen(Screen parent) {
		super(Component.literal("SVC <-> VDO.Ninja Bridge Settings"));
		this.parent = parent;

		ModConfig config = ModConfig.get();
		String server = ServerNames.currentServer();
		boolean known = server != null && !server.isBlank()
				&& !"unknown".equals(server) && !"singleplayer".equals(server);
		this.serverAddress = server == null ? "unknown" : server;
		this.perServer = known;

		this.draft = new ModConfig.ServerEntry();
		if (known) {
			ModConfig.ServerEntry entry = config.entryFor(this.serverAddress);
			copyInto(entry, this.draft);
		} else {
			ModConfig.Defaults d = config.defaults;
			this.draft.vdoUrl = d.vdoUrl;
			this.draft.displayName = d.displayName;
			this.draft.enabled = true;
			this.draft.autoOpen = d.autoOpen;
			this.draft.micToVdo = d.micToVdo;
			this.draft.vdoToMic = d.vdoToMic;
			this.draft.hud = d.hud;
		}
	}

	@Override
	protected void init() {
		int centerX = this.width / 2;
		int fieldWidth = 310;
		int left = centerX - fieldWidth / 2;

		this.urlBox = new EditBox(this.font, left, 30, fieldWidth, 20, Component.literal("VDO.Ninja URL"));
		this.urlBox.setMaxLength(2048);
		this.urlBox.setValue(orEmpty(this.draft.vdoUrl));
		this.urlBox.setHint(Component.literal("VDO.Ninja URL (https://vdo.ninja/?room=...)"));
		this.addRenderableWidget(this.urlBox);

		this.nameBox = new EditBox(this.font, left, 60, fieldWidth, 20, Component.literal("Display name"));
		this.nameBox.setMaxLength(64);
		this.nameBox.setValue(orEmpty(this.draft.displayName));
		this.nameBox.setHint(Component.literal("Display name shown in VDO.Ninja"));
		this.addRenderableWidget(this.nameBox);

		int toggleY = 100;
		if (this.perServer) {
			this.groupBox = new EditBox(this.font, left, 90, fieldWidth, 20, Component.literal("VDO.Ninja group"));
			this.groupBox.setMaxLength(64);
			this.groupBox.setValue(orEmpty(this.draft.vdoGroup));
			this.groupBox.setHint(Component.literal("VDO.Ninja group (empty = follow your current voice group)"));
			this.addRenderableWidget(this.groupBox);
			toggleY = 130;
		}

		List<Button> toggles = new ArrayList<>();
		if (this.perServer) {
			toggles.add(toggle("Enabled for this server", () -> this.draft.enabled, v -> this.draft.enabled = v));
		}
		toggles.add(toggle("Auto-open browser", () -> this.draft.autoOpen, v -> this.draft.autoOpen = v));
		toggles.add(toggle("Mic to VDO.Ninja", () -> this.draft.micToVdo, v -> this.draft.micToVdo = v));
		toggles.add(toggle("VDO.Ninja to mic", () -> this.draft.vdoToMic, v -> this.draft.vdoToMic = v));
		toggles.add(toggle("Speaker HUD", () -> this.draft.hud, v -> this.draft.hud = v));
		toggles.add(toggle("Headless browser (no tab)",
				() -> ModConfig.get().defaults.headlessBrowser,
				v -> ModConfig.get().defaults.headlessBrowser = v));

		int y = toggleY;
		for (int i = 0; i < toggles.size(); i++) {
			int column = i % 2;
			int x = column == 0 ? centerX - 155 : centerX + 5;
			Button button = toggles.get(i);
			button.setX(x);
			button.setY(y);
			this.addRenderableWidget(button);
			if (column == 1) {
				y += 24;
			}
		}

		int bridgeY = y + 12;
		this.addRenderableWidget(Button.builder(
						Component.literal("Open bridge page in browser"),
						b -> BridgeManager.get().openBridge())
				.bounds(centerX - fieldWidth / 2, bridgeY, fieldWidth, 20)
				.build());

		this.addRenderableWidget(Button.builder(
						Component.literal("Done"),
						b -> this.onClose())
				.bounds(centerX - 100, this.height - 28, 200, 20)
				.build());
	}

	private Button toggle(String label, BooleanSupplier getter, Consumer<Boolean> setter) {
		Button button = Button.builder(Component.empty(), b -> {
			setter.accept(!getter.getAsBoolean());
			b.setMessage(message(label, getter.getAsBoolean()));
		}).bounds(0, 0, 150, 20).build();
		button.setMessage(message(label, getter.getAsBoolean()));
		return button;
	}

	private static Component message(String label, boolean value) {
		return Component.literal(label + ": " + (value ? "ON" : "OFF"));
	}

	private static String orEmpty(String value) {
		return value == null ? "" : value;
	}

	private static String safe(String value) {
		return value == null ? "" : value;
	}

	private static void copyInto(ModConfig.ServerEntry from, ModConfig.ServerEntry to) {
		to.vdoUrl = from.vdoUrl;
		to.displayName = from.displayName;
		to.vdoGroup = from.vdoGroup;
		to.enabled = from.enabled;
		to.autoOpen = from.autoOpen;
		to.micToVdo = from.micToVdo;
		to.vdoToMic = from.vdoToMic;
		to.hud = from.hud;
	}

	@Override
	public void onClose() {
		ModConfig config = ModConfig.get();
		if (this.perServer) {
			ModConfig.ServerEntry target = config.entryFor(this.serverAddress);
			boolean urlChanged = !safe(this.draft.vdoUrl).equals(safe(target.vdoUrl));
			copyInto(this.draft, target);
			if (urlChanged) {
				ModConfig.resetSnapshot(target);
			}
		} else {
			ModConfig.Defaults d = config.defaults;
			d.vdoUrl = this.draft.vdoUrl;
			d.displayName = this.draft.displayName;
			d.autoOpen = this.draft.autoOpen;
			d.micToVdo = this.draft.micToVdo;
			d.vdoToMic = this.draft.vdoToMic;
			d.hud = this.draft.hud;
		}
		config.save();
		this.minecraft.gui.setScreen(this.parent);
	}
}
