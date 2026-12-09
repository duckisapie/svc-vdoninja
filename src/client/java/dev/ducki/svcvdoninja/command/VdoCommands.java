package dev.ducki.svcvdoninja.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.ducki.svcvdoninja.bridge.BridgeManager;
import dev.ducki.svcvdoninja.config.ModConfig;
import dev.ducki.svcvdoninja.vdo.ServerNames;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

public final class VdoCommands {

	private VdoCommands() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				literal("vdoninja")
						.then(literal("url")
								.then(argument("url", StringArgumentType.greedyString()).executes(context -> {
									String url = StringArgumentType.getString(context, "url").trim();
									entry(context).vdoUrl = url;
									ModConfig.get().save();
									refresh(context);
									feedback(context, "VDO.Ninja URL set for this server.");
									return 1;
								})))
						.then(literal("name")
								.then(argument("name", StringArgumentType.greedyString()).executes(context -> {
									String name = StringArgumentType.getString(context, "name").trim();
									entry(context).displayName = name;
									ModConfig.get().save();
									refresh(context);
									feedback(context, "VDO.Ninja display name set to '" + name + "'.");
									return 1;
								})))
						.then(literal("open").executes(context -> {
							boolean ok = BridgeManager.get().openBridge();
							feedback(context, ok
									? "Bridge page opened in your browser."
									: "Could not open the bridge page - see the log for the URL.");
							return ok ? 1 : 0;
						}))
						.then(literal("toggle").executes(context -> {
							ModConfig.ServerEntry entry = entry(context);
							entry.enabled = !entry.enabled;
							ModConfig.get().save();
							refresh(context);
							feedback(context, entry.enabled
									? "VDO.Ninja bridge enabled for this server."
									: "VDO.Ninja bridge disabled for this server.");
							return 1;
						}))
						.then(literal("status").executes(context -> {
							ModConfig.ServerEntry entry = ModConfig.get().effective(ServerNames.currentServer());
							BridgeManager manager = BridgeManager.get();
							feedback(context, "Server: " + manager.getCurrentServer());
							feedback(context, "VDO.Ninja URL: " + (entry.vdoUrl.isBlank() ? "<not set>" : entry.vdoUrl));
							feedback(context, "Enabled: " + entry.enabled + ", auto-open: " + entry.autoOpen);
							feedback(context, "Bridge page: " + (manager.isBridgePageConnected() ? "connected" : "not connected")
									+ ", joined: " + manager.isVdoJoined());
							return 1;
						}))
		));
	}

	private static ModConfig.ServerEntry entry(FabricClientCommandSource source) {
		return ModConfig.get().entryFor(ServerNames.currentServer());
	}

	private static void refresh(FabricClientCommandSource source) {
		BridgeManager.get().refreshEntry(ServerNames.currentServer());
	}

	private static void feedback(FabricClientCommandSource source, String message) {
		source.sendFeedback(Component.literal("[SVC-VDO] " + message));
	}
}
