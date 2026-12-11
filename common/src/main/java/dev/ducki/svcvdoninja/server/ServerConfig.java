package dev.ducki.svcvdoninja.server;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Server-side config for the SVC &lt;-&gt; VDO.Ninja server bridge.
 * Lives at config/svc-vdoninja-server.json.
 */
public class ServerConfig {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja-server");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Path PATH = Path.of("config", "svc-vdoninja-server.json");

	/**
	 * Name of the voice chat group that mirrors the VDO.Ninja room's
	 * sub-group. The client bridge joins the VDO.Ninja group with this name.
	 */
	public String groupName = "VDO.Ninja";

	/**
	 * Optional password for the group - empty for an open group.
	 */
	public String groupPassword = "";

	/**
	 * Whether the group is hidden from the voice chat group list.
	 */
	public boolean hidden = false;

	/**
	 * Automatically move every joining player into the group.
	 */
	public boolean autoJoin = false;

	private static ServerConfig instance;

	public static ServerConfig get() {
		if (instance == null) {
			instance = load();
		}
		return instance;
	}

	public static ServerConfig load() {
		ServerConfig config = new ServerConfig();
		try {
			if (Files.exists(PATH)) {
				ServerConfig read = GSON.fromJson(Files.readString(PATH), ServerConfig.class);
				if (read != null) {
					if (read.groupName == null || read.groupName.isBlank()) {
						read.groupName = "VDO.Ninja";
					}
					if (read.groupPassword == null) {
						read.groupPassword = "";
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
}
