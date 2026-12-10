package dev.ducki.svcvdoninja.bridge;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.ducki.svcvdoninja.config.ModConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.net.SocketException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * One connected browser tab. JSON text frames carry control data, binary
 * frames carry mixed VDO.Ninja PCM (16-bit little endian, 48 kHz mono).
 */
public class BridgeSession {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");

	private final BridgeServer server;
	private final Socket socket;
	private final InputStream in;
	private final OutputStream out;
	private final AtomicBoolean closed = new AtomicBoolean(false);

	private String serverAddress = "unknown";

	public BridgeSession(BridgeServer server, Socket socket, InputStream in, OutputStream out) {
		this.server = server;
		this.socket = socket;
		this.in = in;
		this.out = out;
	}

	public void run() throws IOException {
		while (!closed.get()) {
			BridgeServer.WebSocketFrame frame;
			try {
				frame = server.readFrame(in);
			} catch (SocketException e) {
				break;
			}
			switch (frame.opcode()) {
				case 0x1 -> handleText(new String(frame.payload(), StandardCharsets.UTF_8));
				case 0x2 -> BridgeManager.get().onVdoAudio(frame.payload());
				case 0x8 -> {
					sendClose();
					return;
				}
				case 0x9 -> server.writeFrame(out, 0xA, frame.payload());
				default -> {
				}
			}
		}
	}

	private void handleText(String text) {
		try {
			JsonObject message = JsonParser.parseString(text).getAsJsonObject();
			String type = message.has("type") ? message.get("type").getAsString() : "";
			switch (type) {
				case "hello" -> {
					if (message.has("server")) {
						serverAddress = message.get("server").getAsString();
					}
					sendInit();
				}
				case "joined" -> BridgeManager.get().onVdoJoined();
				case "left" -> BridgeManager.get().onVdoLeft();
				case "speakers" -> BridgeManager.get().updateSpeakers(message.getAsJsonArray("speakers"));
				case "config" -> {
					ModConfig.ServerEntry entry = ModConfig.get().entryFor(serverAddress);
					if (message.has("vdoUrl")) {
						String newUrl = message.get("vdoUrl").getAsString();
						if (!newUrl.equals(entry.vdoUrl == null ? "" : entry.vdoUrl)) {
							ModConfig.resetSnapshot(entry);
						}
						entry.vdoUrl = newUrl;
					}
					if (message.has("displayName")) {
						entry.displayName = message.get("displayName").getAsString();
					}
					if (message.has("vdoGroup")) {
						entry.vdoGroup = message.get("vdoGroup").getAsString().trim();
					}
					if (message.has("micToVdo")) {
						entry.micToVdo = message.get("micToVdo").getAsBoolean();
					}
					if (message.has("vdoToMic")) {
						entry.vdoToMic = message.get("vdoToMic").getAsBoolean();
					}
					if (message.has("hud")) {
						entry.hud = message.get("hud").getAsBoolean();
					}
					ModConfig.get().save();
					BridgeManager.get().refreshEntry(serverAddress);
					sendInit();
				}
				case "snapshot" -> handleSnapshot(message);
				case "setupDone" -> handleSetupDone();
				case "getInit" -> sendInit();
				default -> LOGGER.debug("Unknown bridge message type: {}", type);
			}
		} catch (Exception e) {
			LOGGER.warn("Failed to handle bridge message", e);
		}
	}

	private void handleSetupDone() {
		ModConfig.ServerEntry entry = ModConfig.get().entryFor(serverAddress);
		if (!VdoUrlParser.hasTarget(entry)) {
			// The URL may have been set outside this page (Mod Menu config or
			// /vdoninja url) - parse it here as a fallback.
			VdoUrlParser.apply(entry, entry.vdoUrl);
		}
		if (VdoUrlParser.hasTarget(entry)) {
			entry.setupDone = true;
			ModConfig.get().save();
			BridgeManager.get().refreshEntry(serverAddress);
			LOGGER.info("VDO.Ninja setup saved for {} - future joins will connect automatically", serverAddress);
		} else {
			ModConfig.get().save();
			BridgeManager.get().refreshEntry(serverAddress);
			LOGGER.warn("VDO.Ninja setup not completed for {}: no room/push/view in URL", serverAddress);
		}
		sendInit();
	}

	private void handleSnapshot(JsonObject message) {
		ModConfig.ServerEntry entry = ModConfig.get().entryFor(serverAddress);
		boolean changed = false;
		if (message.has("vdoUrl")) {
			String newUrl = message.get("vdoUrl").getAsString();
			if (!newUrl.equals(entry.vdoUrl == null ? "" : entry.vdoUrl)) {
				ModConfig.resetSnapshot(entry);
				changed = true;
			}
			entry.vdoUrl = newUrl;
		}
		changed |= applyString(message, "room", value -> entry.vdoRoom = value, entry.vdoRoom);
		changed |= applyString(message, "push", value -> entry.vdoPush = value, entry.vdoPush);
		changed |= applyString(message, "view", value -> entry.vdoView = value, entry.vdoView);
		changed |= applyString(message, "password", value -> entry.vdoPassword = value, entry.vdoPassword);
		changed |= applyString(message, "hashedPw", value -> entry.vdoHashedPw = value, entry.vdoHashedPw);
		changed |= applyString(message, "wss", value -> entry.vdoWss = value, entry.vdoWss);
		changed |= applyString(message, "group", value -> entry.vdoGroup = value, entry.vdoGroup);
		if (changed) {
			entry.setupDone = false;
		}
		if (VdoUrlParser.hasTarget(entry)) {
			ModConfig.get().save();
			BridgeManager.get().refreshEntry(serverAddress);
		}
	}

	private static boolean applyString(JsonObject message, String key, java.util.function.Consumer<String> setter, String current) {
		if (!message.has(key)) {
			return false;
		}
		String value = message.get(key).getAsString();
		String old = current == null ? "" : current;
		if (value.equals(old)) {
			return false;
		}
		setter.accept(value);
		return true;
	}

	public void sendInit() {
		ModConfig.ServerEntry entry = BridgeManager.get().currentEntry();
		JsonObject init = new JsonObject();
		init.addProperty("type", "init");
		init.addProperty("server", serverAddress);
		init.addProperty("vdoUrl", entry.vdoUrl == null ? "" : entry.vdoUrl);
		init.addProperty("displayName", entry.displayName == null ? "" : entry.displayName);
		init.addProperty("micToVdo", entry.micToVdo);
		init.addProperty("vdoToMic", entry.vdoToMic);
		init.addProperty("hud", entry.hud);
		init.addProperty("streamId", "svcvdo-" + BridgeManager.get().streamId());
		init.addProperty("sampleRate", 48000);
		init.addProperty("setupDone", entry.setupDone);
		init.addProperty("mode", entry.setupDone ? "auto" : "setup");
		init.addProperty("room", entry.vdoRoom == null ? "" : entry.vdoRoom);
		init.addProperty("push", entry.vdoPush == null ? "" : entry.vdoPush);
		init.addProperty("view", entry.vdoView == null ? "" : entry.vdoView);
		init.addProperty("password", entry.vdoPassword == null ? "" : entry.vdoPassword);
		init.addProperty("hashedPw", entry.vdoHashedPw == null ? "" : entry.vdoHashedPw);
		init.addProperty("wss", entry.vdoWss == null ? "" : entry.vdoWss);
		init.addProperty("group", BridgeManager.get().effectiveVdoGroup(entry));
		sendJson(init.toString());
	}

	public void sendJson(String json) {
		if (closed.get()) {
			return;
		}
		try {
			server.writeFrame(out, 0x1, json.getBytes(StandardCharsets.UTF_8));
		} catch (IOException e) {
			close();
		}
	}

	public void sendAudio(byte[] pcm) {
		if (closed.get()) {
			return;
		}
		try {
			server.writeFrame(out, 0x2, pcm);
		} catch (IOException e) {
			close();
		}
	}

	private void sendClose() {
		try {
			server.writeFrame(out, 0x8, new byte[0]);
		} catch (IOException ignored) {
		}
	}

	public void close() {
		if (!closed.compareAndSet(false, true)) {
			return;
		}
		try {
			socket.close();
		} catch (IOException ignored) {
		}
	}

	public boolean isClosed() {
		return closed.get();
	}

	public String getServerAddress() {
		return serverAddress;
	}

	public static Map<String, String> parseQuery(String query) {
		Map<String, String> params = new LinkedHashMap<>();
		if (query == null || query.isBlank()) {
			return params;
		}
		for (String pair : query.split("&")) {
			int eq = pair.indexOf('=');
			if (eq > 0) {
				params.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
						URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8));
			} else {
				params.put(URLDecoder.decode(pair, StandardCharsets.UTF_8), "");
			}
		}
		return params;
	}
}
