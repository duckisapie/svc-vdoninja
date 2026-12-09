package dev.ducki.svcvdoninja.vdo;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.ServerData;

/**
 * Best-effort extraction of the current server address without touching
 * mapping-sensitive APIs more than necessary.
 */
public final class ServerNames {
	private static volatile String lastServer = "unknown";

	private ServerNames() {
	}

	public static String currentServer() {
		String address = fromClient();
		if (address != null && !address.isBlank() && !"unknown".equals(address)) {
			lastServer = address;
			return address;
		}
		return lastServer;
	}

	private static String fromClient() {
		try {
			Minecraft client = Minecraft.getInstance();
			ClientPacketListener listener = client.getConnection();
			if (listener == null) {
				return "singleplayer";
			}
			ServerData data = listener.getServerData();
			if (data != null && data.ip != null && !data.ip.isBlank()) {
				return data.ip;
			}
			return "singleplayer";
		} catch (Throwable t) {
			return "unknown";
		}
	}
}
