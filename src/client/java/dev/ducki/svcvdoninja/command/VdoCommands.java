package dev.ducki.svcvdoninja.command;

import com.mojang.brigadier.arguments.StringArgumentType;
import dev.ducki.svcvdoninja.bridge.BridgeManager;
import dev.ducki.svcvdoninja.config.ModConfig;
import dev.ducki.svcvdoninja.vdo.ServerNames;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

public final class VdoCommands {

	private VdoCommands() {
	}

	public static void register() {
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				ClientCommands.literal("vdoninja")
						.then(ClientCommands.literal("url")
								.then(ClientCommands.argument("url", StringArgumentType.greedyString()).executes(context -> {
									String url = StringArgumentType.getString(context, "url").trim();
									ModConfig.ServerEntry entry = entry(context.getSource());
									if (!url.equals(entry.vdoUrl)) {
										ModConfig.resetSnapshot(entry);
									}
									entry.vdoUrl = url;
									ModConfig.get().save();
									refresh(context.getSource());
									feedback(context.getSource(), "VDO.Ninja URL set for this server. Open the bridge to run setup.");
									return 1;
								})))
						.then(ClientCommands.literal("name")
								.then(ClientCommands.argument("name", StringArgumentType.greedyString()).executes(context -> {
									String name = StringArgumentType.getString(context, "name").trim();
									entry(context.getSource()).displayName = name;
									ModConfig.get().save();
									refresh(context.getSource());
									feedback(context.getSource(), "VDO.Ninja display name set to '" + name + "'.");
									return 1;
								})))
						.then(ClientCommands.literal("group")
								.then(ClientCommands.argument("group", StringArgumentType.greedyString()).executes(context -> {
									String group = StringArgumentType.getString(context, "group").trim();
									entry(context.getSource()).vdoGroup = group;
									ModConfig.get().save();
									refresh(context.getSource());
									feedback(context.getSource(), group.isEmpty()
											? "VDO.Ninja group cleared - the bridge now follows your current voice group."
											: "VDO.Ninja group set to '" + group + "'.");
									return 1;
								})))
						.then(ClientCommands.literal("open").executes(context -> {
							boolean ok = BridgeManager.get().openBridge();
							feedback(context.getSource(), ok
									? "Bridge page opened in your browser."
									: "Could not open the bridge page - see the log for the URL.");
							return ok ? 1 : 0;
						}))
						.then(ClientCommands.literal("toggle").executes(context -> {
							ModConfig.ServerEntry entry = entry(context.getSource());
							entry.enabled = !entry.enabled;
							ModConfig.get().save();
							refresh(context.getSource());
							feedback(context.getSource(), entry.enabled
									? "VDO.Ninja bridge enabled for this server."
									: "VDO.Ninja bridge disabled for this server.");
							return 1;
						}))
						.then(ClientCommands.literal("status").executes(context -> {
							ModConfig.ServerEntry entry = ModConfig.get().effective(ServerNames.currentServer());
							BridgeManager manager = BridgeManager.get();
							feedback(context.getSource(), "Server: " + manager.getCurrentServer());
							feedback(context.getSource(), "VDO.Ninja URL: " + (entry.vdoUrl.isBlank() ? "<not set>" : entry.vdoUrl));
							feedback(context.getSource(), "VDO.Ninja group: " + (entry.vdoGroup == null || entry.vdoGroup.isBlank()
									? "<follows your current voice group>"
									: entry.vdoGroup));
							feedback(context.getSource(), "Enabled: " + entry.enabled + ", auto-open: " + entry.autoOpen);
							feedback(context.getSource(), "Bridge page: " + (manager.isBridgePageConnected() ? "connected" : "not connected")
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
