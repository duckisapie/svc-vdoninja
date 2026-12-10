package dev.ducki.svcvdoninja.bridge;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatClientApi;
import dev.ducki.svcvdoninja.config.ModConfig;
import dev.ducki.svcvdoninja.util.BrowserUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central glue: SVC audio taps on one side, the local browser bridge on the
 * other, plus the shared speaker state used by the HUD.
 */
public class BridgeManager {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");
	private static final BridgeManager INSTANCE = new BridgeManager();

	private final BridgeServer server = new BridgeServer();
	private final AudioMixer inbound = new AudioMixer();
	private final Map<String, VdoSpeaker> speakers = new ConcurrentHashMap<>();
	private volatile ModConfig.ServerEntry entry = new ModConfig.ServerEntry();
	private volatile String currentServer = "unknown";
	private volatile BridgeSession session;
	private volatile Process headlessProcess;
	private volatile boolean vdoJoined;
	private volatile VoicechatClientApi clientApi;
	private final String streamId = UUID.randomUUID().toString().substring(0, 8);

	public static BridgeManager get() {
		return INSTANCE;
	}

	public String streamId() {
		return streamId;
	}

	public ModConfig.ServerEntry currentEntry() {
		return entry;
	}

	public boolean isVdoJoined() {
		return vdoJoined;
	}

	public BridgeServer getServer() {
		return server;
	}

	/**
	 * Remembers the Simple Voice Chat client API so the bridge can mirror the
	 * player's current voice group as the VDO.Ninja group.
	 */
	public void onClientApi(VoicechatClientApi api, boolean connected) {
		clientApi = connected ? api : null;
	}

	/**
	 * The VDO.Ninja sub-group this connection joins: the configured group if
	 * one is set, otherwise the name of the voice chat group the player is
	 * currently in (so a server plugin's group automatically carries over).
	 */
	public String effectiveVdoGroup(ModConfig.ServerEntry activeEntry) {
		if (activeEntry.vdoGroup != null && !activeEntry.vdoGroup.isBlank()) {
			return activeEntry.vdoGroup.trim();
		}
		VoicechatClientApi api = clientApi;
		if (api != null) {
			try {
				Group group = api.getGroup();
				if (group != null && group.getName() != null && !group.getName().isBlank()) {
					return group.getName().trim();
				}
			} catch (Exception e) {
				LOGGER.debug("Failed to read current voice group", e);
			}
		}
		return "";
	}

	public void refreshEntry(String serverAddress) {
		entry = ModConfig.get().effective(serverAddress);
	}

	/**
	 * Called when the Simple Voice Chat client connection state changes.
	 */
	public void onVoicechatConnection(boolean connected, String serverAddress) {
		if (!connected) {
			shutdownSession();
			return;
		}
		currentServer = serverAddress == null ? "unknown" : serverAddress;
		refreshEntry(currentServer);
		ModConfig.ServerEntry active = entry;
		if (!active.enabled) {
			LOGGER.info("VDO.Ninja bridge disabled for {}", currentServer);
			return;
		}
		if (active.vdoUrl == null || active.vdoUrl.isBlank()) {
			LOGGER.info("No VDO.Ninja URL configured for {} - set one with /vdoninja url <url>", currentServer);
			return;
		}
		if (!active.autoOpen) {
			LOGGER.info("Auto-open disabled for {} - open the bridge with /vdoninja open", currentServer);
			return;
		}
		// Setup needs a visible page; the invisible headless browser is only
		// used once the one-time setup snapshot exists.
		openBridge(!active.setupDone);
	}

	/**
	 * Starts the local bridge server (if needed) and opens the bridge page in
	 * the default browser (visible).
	 */
	public boolean openBridge() {
		return openBridge(false);
	}

	/**
	 * Starts the local bridge server (if needed) and loads the bridge page.
	 * With headless=true the page runs in an invisible browser process so the
	 * player gets no browser tab at all; if that fails or the page does not
	 * connect, a visible browser is opened as a fallback.
	 */
	public boolean openBridge(boolean headless) {
		int port = ModConfig.get().bridgePort();
		if (!server.start(port)) {
			return false;
		}
		refreshEntry(currentServer);
		String url = "http://127.0.0.1:" + port + "/?server=" + URLEncoder.encode(currentServer, StandardCharsets.UTF_8);
		if (headless && ModConfig.get().defaults.headlessBrowser) {
			stopHeadlessProcess();
			Process process = BrowserUtil.launchHeadless(url);
			if (process != null) {
				headlessProcess = process;
				scheduleHeadlessFallback(url);
				return true;
			}
			LOGGER.info("No headless browser available - opening the bridge page visibly instead");
		}
		return BrowserUtil.open(url);
	}

	private void scheduleHeadlessFallback(String url) {
		Thread fallback = new Thread(() -> {
			try {
				Thread.sleep(12000);
			} catch (InterruptedException e) {
				return;
			}
			if (session == null) {
				LOGGER.info("Headless bridge page did not connect - opening visibly as fallback");
				BrowserUtil.open(url);
			}
		}, "svc-vdoninja-headless-fallback");
		fallback.setDaemon(true);
		fallback.start();
	}

	private void stopHeadlessProcess() {
		Process process = headlessProcess;
		headlessProcess = null;
		if (process != null) {
			process.destroy();
		}
	}

	public void onSessionOpened(BridgeSession newSession, String query) {
		Map<String, String> params = BridgeSession.parseQuery(query);
		String requested = params.get("server");
		if (requested != null && !requested.isBlank()) {
			currentServer = requested;
		}
		refreshEntry(currentServer);
		session = newSession;
		vdoJoined = false;
		inbound.clear();
		speakers.clear();
		LOGGER.info("Bridge page connected for server {}", currentServer);
	}

	public void onSessionClosed(BridgeSession oldSession) {
		if (session == oldSession) {
			session = null;
			vdoJoined = false;
			speakers.clear();
			LOGGER.info("Bridge page disconnected");
		}
	}

	public void shutdownSession() {
		BridgeSession current = session;
		if (current != null) {
			current.close();
		}
		session = null;
		stopHeadlessProcess();
		vdoJoined = false;
		speakers.clear();
		server.stop();
	}

	public void onVdoJoined() {
		vdoJoined = true;
		LOGGER.info("VDO.Ninja bridge active: SVC mic -> VDO.Ninja, VDO.Ninja -> virtual microphone");
	}

	public void onVdoLeft() {
		vdoJoined = false;
	}

	/**
	 * SVC microphone PCM (called from the Simple Voice Chat mic pipeline).
	 */
	public void onMicAudio(short[] rawAudio) {
		BridgeSession current = session;
		if (current == null || !entry.micToVdo || !vdoJoined) {
			return;
		}
		byte[] bytes = new byte[rawAudio.length * 2];
		for (int i = 0; i < rawAudio.length; i++) {
			bytes[i * 2] = (byte) rawAudio[i];
			bytes[i * 2 + 1] = (byte) (rawAudio[i] >> 8);
		}
		current.sendAudio(bytes);
	}

	/**
	 * Mixed VDO.Ninja PCM received from the bridge page.
	 */
	public void onVdoAudio(byte[] data) {
		inbound.enqueue(data);
	}

	/**
	 * Called by Simple Voice Chat to merge the virtual microphone (VDO.Ninja
	 * audio) into the local microphone signal.
	 */
	public boolean mergeVdoAudio(short[] out) {
		return inbound.poll(out.length, out);
	}

	public void updateSpeakers(JsonArray array) {
		Map<String, VdoSpeaker> updated = new ConcurrentHashMap<>();
		if (array != null) {
			for (JsonElement element : array) {
				if (!element.isJsonObject()) {
					continue;
				}
				JsonObject obj = element.getAsJsonObject();
				String name = obj.has("name") ? obj.get("name").getAsString() : "unknown";
				VdoSpeaker speaker = updated.computeIfAbsent(name, VdoSpeaker::new);
				if (obj.has("talking")) {
					speaker.talking = obj.get("talking").getAsBoolean();
				}
				if (obj.has("level")) {
					speaker.level = obj.get("level").getAsFloat();
				}
			}
		}
		speakers.clear();
		speakers.putAll(updated);
	}

	public List<VdoSpeaker> getSpeakers() {
		return new ArrayList<>(speakers.values());
	}

	public List<VdoSpeaker> getTalkingSpeakers() {
		List<VdoSpeaker> talking = new ArrayList<>();
		for (VdoSpeaker speaker : speakers.values()) {
			if (speaker.talking) {
				talking.add(speaker);
			}
		}
		return talking;
	}

	public String getCurrentServer() {
		return currentServer;
	}

	public boolean isBridgePageConnected() {
		return session != null;
	}
}
