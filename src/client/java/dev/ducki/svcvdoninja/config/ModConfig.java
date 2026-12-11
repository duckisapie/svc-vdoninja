package dev.ducki.svcvdoninja.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

public class ModConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = Path.of("config", "svc-vdoninja.json");

	public Defaults defaults = new Defaults();
	public Map<String, ServerEntry> servers = new LinkedHashMap<>();

	public static class Defaults {
		public String vdoUrl = "";
		public String displayName = "";
		public int bridgePort = 26140;
		public boolean autoOpen = true;
		public boolean micToVdo = true;
		public boolean vdoToMic = true;
		public boolean hud = true;
		public boolean headlessBrowser = true;
	}

	public static class ServerEntry {
		public String vdoUrl = "";
		public String displayName = "";
		public boolean enabled = true;
		public boolean autoOpen = true;
		public boolean micToVdo = true;
		public boolean vdoToMic = true;
		public boolean hud = true;
		public boolean setupDone = false;
		public String vdoRoom = "";
		public String vdoPush = "";
		public String vdoView = "";
		public String vdoPassword = "";
		public String vdoHashedPw = "";
		public String vdoWss = "";
		public String vdoGroup = "";
	}

	private static ModConfig instance;

	public static ModConfig get() {
		if (instance == null) {
			instance = load();
		}
		return instance;
	}

	public static ModConfig load() {
		ModConfig config = new ModConfig();
		try {
			if (Files.exists(PATH)) {
				ModConfig read = GSON.fromJson(Files.readString(PATH), ModConfig.class);
				if (read != null) {
					if (read.defaults == null) {
						read.defaults = new Defaults();
					}
					if (read.servers == null) {
						read.servers = new LinkedHashMap<>();
					}
					config = read;
				}
			}
		} catch (Exception e) {
			LOGGER.error("Failed to read config, using defaults", e);
		}
		return config;
	}

	public void save() {
		try {
			Files.createDirectories(PATH.getParent());
			Files.writeString(PATH, GSON.toJson(this));
		} catch (IOException e) {
			LOGGER.error("Failed to save config", e);
		}
	}

	/**
	 * Returns an effective entry for the given server address, falling back to
	 * global defaults for empty fields.
	 */
	public ServerEntry effective(String serverAddress) {
		String key = normalize(serverAddress);
		Defaults d = defaults;
		ServerEntry effective = new ServerEntry();
		effective.vdoUrl = d.vdoUrl;
		effective.displayName = d.displayName;
		effective.autoOpen = d.autoOpen;
		effective.micToVdo = d.micToVdo;
		effective.vdoToMic = d.vdoToMic;
		effective.hud = d.hud;
		effective.enabled = false;

		ServerEntry entry = servers.get(key);
		if (entry != null) {
			effective.enabled = entry.enabled;
			effective.autoOpen = entry.autoOpen;
			effective.micToVdo = entry.micToVdo;
			effective.vdoToMic = entry.vdoToMic;
			effective.hud = entry.hud;
			effective.setupDone = entry.setupDone;
			effective.vdoRoom = entry.vdoRoom;
			effective.vdoPush = entry.vdoPush;
			effective.vdoView = entry.vdoView;
			effective.vdoPassword = entry.vdoPassword;
			effective.vdoHashedPw = entry.vdoHashedPw;
			effective.vdoWss = entry.vdoWss;
			effective.vdoGroup = entry.vdoGroup;
			if (entry.vdoUrl != null && !entry.vdoUrl.isBlank()) {
				effective.vdoUrl = entry.vdoUrl;
			}
			if (entry.displayName != null && !entry.displayName.isBlank()) {
				effective.displayName = entry.displayName;
			}
		}
		return effective;
	}

	/**
	 * Gets (or creates) the per-server entry that is persisted to disk.
	 */
	public ServerEntry entryFor(String serverAddress) {
		String key = normalize(serverAddress);
		return servers.computeIfAbsent(key, k -> new ServerEntry());
	}

	/**
	 * Clears the saved VDO.Ninja snapshot for the entry and marks setup as
	 * not done. Called when the VDO.Ninja URL changes.
	 */
	public static void resetSnapshot(ServerEntry entry) {
		entry.setupDone = false;
		entry.vdoRoom = "";
		entry.vdoPush = "";
		entry.vdoView = "";
		entry.vdoPassword = "";
		entry.vdoHashedPw = "";
		entry.vdoWss = "";
		entry.vdoGroup = "";
	}

	public int bridgePort() {
		return defaults.bridgePort;
	}

	public static String normalize(String serverAddress) {
		if (serverAddress == null || serverAddress.isBlank()) {
			return "unknown";
		}
		return serverAddress.trim().toLowerCase();
	}
}
