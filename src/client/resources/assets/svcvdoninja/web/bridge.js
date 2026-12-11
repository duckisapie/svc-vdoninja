/* SVC <-> VDO.Ninja bridge page. Runs in the player's browser and talks to
 * the mod over a local WebSocket. VDO.Ninja connectivity uses the official
 * VDO.Ninja SDK (@vdoninja/sdk).
 *
 * Two modes (decided by the mod via the "init" message):
 *  - setup: first run for this server. Shows the settings card and an embed
 *    of the VDO.Ninja room. Parsed connection details (room, stream IDs,
 *    passwords, display name) are saved as a snapshot. Clicking "I've joined"
 *    confirms the snapshot and starts the audio bridge.
 *  - auto: setup already done. Connects immediately from the saved snapshot
 *    with no clicks; the settings card stays hidden until requested.
 */

"use strict";

const els = {
	vdoUrl: document.getElementById("vdoUrl"),
	roomPassword: document.getElementById("roomPassword"),
	displayName: document.getElementById("displayName"),
	vdoGroup: document.getElementById("vdoGroup"),
	micToVdo: document.getElementById("micToVdo"),
	vdoToMic: document.getElementById("vdoToMic"),
	save: document.getElementById("save"),
	join: document.getElementById("join"),
	toggleSettings: document.getElementById("toggleSettings"),
	settingsCard: document.getElementById("settingsCard"),
	embedCard: document.getElementById("embedCard"),
	embed: document.getElementById("vdoEmbed"),
	modeNote: document.getElementById("modeNote"),
	speakers: document.getElementById("speakers"),
	stWs: document.getElementById("stWs"),
	stSdk: document.getElementById("stSdk"),
	stSig: document.getElementById("stSig"),
	stPub: document.getElementById("stPub"),
	stPeers: document.getElementById("stPeers"),
};

const state = {
	ws: null,
	server: "unknown",
	sampleRate: 48000,
	streamId: null,
	vdo: null,
	joined: false,
	mode: "setup",
	awaitingConfirm: false,
	snapshot: { room: "", push: "", view: "", password: "", hashedPw: "", wss: "", group: "", setupDone: false },
	config: { vdoUrl: "", displayName: "", micToVdo: true, vdoToMic: true },
	// VDO.Ninja sub-group this bridge joins ("" = no group).
	group: "",
	// Groups announced by each peer (uuid -> [groups]), learned from the
	// VDO.Ninja info handshake (initial_group).
	peerGroups: new Map(),
	// Outgoing SVC mic samples (Int16) waiting to be published.
	micQueue: [],
	// Per-peer Int16 sample queues feeding the virtual microphone mix.
	peerQueues: new Map(), // peerId -> {label, queue:[Int16Array...], samples}
	// Stream IDs we have already requested to view (subscribe) in the room.
	viewed: new Set(),
	audioCtx: null,
	publishDest: null,
};

// ---------------------------------------------------------------------------
// WebSocket connection to the mod
// ---------------------------------------------------------------------------

function connectWs() {
	const proto = location.protocol === "https:" ? "wss" : "ws";
	const ws = new WebSocket(`${proto}://${location.host}/ws`);
	ws.binaryType = "arraybuffer";
	state.ws = ws;

	ws.onopen = () => {
		setStatus(els.stWs, true, "connected");
		ws.send(JSON.stringify({ type: "hello", server: state.server }));
	};
	ws.onclose = () => {
		setStatus(els.stWs, false, "disconnected");
		state.ws = null;
		if (state.joined) {
			// The audio bridge died with the socket; re-init after reconnect
			// will rejoin automatically.
			state.joined = false;
			setStatus(els.stPub, false, "not publishing");
		}
		setTimeout(connectWs, 2000);
	};
	ws.onerror = () => setStatus(els.stWs, false, "error");
	ws.onmessage = (event) => {
		if (typeof event.data === "string") {
			handleMessage(JSON.parse(event.data));
		} else {
			// Binary frames from the mod: SVC microphone PCM (Int16 LE).
			state.micQueue.push(new Int16Array(event.data));
		}
	};
}

function handleMessage(msg) {
	switch (msg.type) {
		case "init":
			state.sampleRate = msg.sampleRate || 48000;
			state.streamId = msg.streamId || "svcvdo";
			state.config.vdoUrl = msg.vdoUrl || "";
			state.config.displayName = msg.displayName || "";
			state.config.micToVdo = msg.micToVdo !== false;
			state.config.vdoToMic = msg.vdoToMic !== false;
			state.snapshot.room = msg.room || "";
			state.snapshot.push = msg.push || "";
			state.snapshot.view = msg.view || "";
			state.snapshot.password = msg.password || "";
			state.snapshot.hashedPw = msg.hashedPw || "";
			state.snapshot.wss = msg.wss || "";
			state.snapshot.setupDone = msg.setupDone === true;
			state.group = msg.group || "";
			state.mode = state.snapshot.setupDone ? "auto" : "setup";

			if (!els.vdoUrl.value) els.vdoUrl.value = state.config.vdoUrl;
			if (!els.displayName.value) els.displayName.value = state.config.displayName;
			if (!els.roomPassword.value) els.roomPassword.value = state.snapshot.password;
			if (!els.vdoGroup.value) els.vdoGroup.value = state.group;
			els.micToVdo.checked = state.config.micToVdo;
			els.vdoToMic.checked = state.config.vdoToMic;

			applyMode();
			updateEmbed();

			if (state.awaitingConfirm) {
				state.awaitingConfirm = false;
				if (state.mode === "auto") {
					autoJoin();
				} else {
					setStatus(els.stSig, false, "no room/push ID found in the link - check Settings");
				}
			} else if (state.mode === "auto" && !state.joined) {
				autoJoin();
			}
			break;
		case "ping":
			// keepalive from the mod; nothing to do
			break;
		default:
			break;
	}
}

function send(obj) {
	if (state.ws && state.ws.readyState === WebSocket.OPEN) {
		state.ws.send(JSON.stringify(obj));
	}
}

function setStatus(el, ok, text) {
	el.textContent = text;
	el.className = ok ? "ok" : "bad";
}

function sendConfig() {
	send({
		type: "config",
		vdoUrl: els.vdoUrl.value.trim(),
		displayName: els.displayName.value.trim(),
		vdoGroup: els.vdoGroup.value.trim(),
		micToVdo: els.micToVdo.checked,
		vdoToMic: els.vdoToMic.checked,
	});
}

// ---------------------------------------------------------------------------
// Modes
// ---------------------------------------------------------------------------

function applyMode() {
	if (state.mode === "auto") {
		els.settingsCard.classList.add("hidden");
		els.embedCard.classList.add("hidden");
		els.toggleSettings.classList.remove("hidden");
		els.toggleSettings.textContent = "Settings";
		els.modeNote.innerHTML = "One-time setup done - the bridge connects by itself every time you join this server. Nothing to click; you can leave this tab in the background while you play.";
	} else {
		els.settingsCard.classList.remove("hidden");
		els.join.classList.remove("hidden");
		els.toggleSettings.classList.add("hidden");
	}
}

els.toggleSettings.addEventListener("click", () => {
	const hidden = els.settingsCard.classList.toggle("hidden");
	const embedHidden = els.embedCard.classList.toggle("hidden");
	els.toggleSettings.textContent = hidden ? "Settings" : "Hide settings";
	if (!embedHidden) updateEmbed();
});

function updateEmbed() {
	const url = els.vdoUrl.value.trim() || state.config.vdoUrl;
	if (url && !els.embedCard.classList.contains("hidden")) {
		if (els.embed.src !== url) {
			els.embed.src = url;
		}
	}
}

// ---------------------------------------------------------------------------
// Settings UI
// ---------------------------------------------------------------------------

els.save.addEventListener("click", () => {
	sendConfig();
	syncSnapshot();
	els.save.textContent = "Saved!";
	setTimeout(() => (els.save.textContent = "Save settings"), 1500);
});

// Re-parse and re-save the snapshot whenever the link or password changes.
let urlDebounce = null;
els.vdoUrl.addEventListener("input", () => {
	clearTimeout(urlDebounce);
	urlDebounce = setTimeout(() => {
		syncSnapshot();
		updateEmbed();
	}, 600);
});
els.vdoUrl.addEventListener("change", () => {
	syncSnapshot();
	updateEmbed();
});
els.roomPassword.addEventListener("change", syncSnapshot);
els.displayName.addEventListener("change", sendConfig);

// ---------------------------------------------------------------------------
// VDO.Ninja link parsing (vdo.ninja, invite.cam and other mirrors)
// ---------------------------------------------------------------------------

function normalizeUrl(rawUrl) {
	let url = (rawUrl || "").trim();
	if (!url) {
		throw new Error("No VDO.Ninja URL set - save your settings first.");
	}
	if (!/^https?:\/\//i.test(url) && !/^wss?:\/\//i.test(url)) {
		url = "https://" + url;
	}
	return url;
}

function parseVdoUrl(rawUrl) {
	let parsed;
	try {
		parsed = new URL(normalizeUrl(rawUrl));
	} catch (e) {
		throw new Error("That VDO.Ninja URL is not valid.");
	}
	const params = new URLSearchParams(parsed.search);
	// VDO.Ninja also accepts params after the '#' (used to hide passwords).
	const hash = parsed.hash || "";
	if (hash.length > 1 && hash.includes("=")) {
		for (const [key, value] of new URLSearchParams(hash.substring(1))) {
			if (!params.has(key)) params.set(key, value);
		}
	}
	const room = params.get("room") || params.get("r") || params.get("director") || "";
	let password = decodePasswordValue(params.get("password") || params.get("pw") || params.get("pass"));
	// Bare fragment = password placed after the '#' (VDO.Ninja style).
	if (!password && hash.length > 1 && !hash.includes("=")) {
		try {
			password = decodeURIComponent(hash.substring(1));
		} catch (e) {
			password = hash.substring(1);
		}
	}
	const hashedPw = params.get("hashedpw") || params.get("hpw") || "";
	const group = params.get("group") || params.get("groups") || params.get("grp") || "";
	const push = params.get("push") || params.get("p") || params.get("pushid") || "";
	const view = params.get("view") || params.get("v") || params.get("viewid") || "";
	let wss = params.get("wss2") || params.get("wss") || "";
	if (wss && !wss.startsWith("wss://") && !wss.startsWith("ws://")) {
		wss = "wss://" + wss;
	}
	// Path-style links: https://invite.cam/abcd1234 or https://vdo.ninja/director/abcd
	let pathRoom = room;
	if (!pathRoom && !push && !view) {
		const segments = parsed.pathname.split("/").filter((s) => s.length > 0);
		const dirIndex = segments.findIndex((s) => s.toLowerCase() === "director");
		if (dirIndex >= 0 && segments[dirIndex + 1]) {
			pathRoom = segments[dirIndex + 1];
		} else if (segments.length === 1 && !segments[0].includes(".") && segments[0].length <= 128) {
			pathRoom = segments[0];
		}
	}
	if (!pathRoom && !view && !push) {
		throw new Error("The VDO.Ninja URL has no room, push or view ID. " +
			"Use a link like https://vdo.ninja/?room=myroom&push=mystream");
	}
	return { room: pathRoom, password, hashedPw, group, push, view, wss };
}

/**
 * VDO.Ninja decodes the password query value one extra time after the
 * browser's own URL decoding; mirror that so the SDK gets the original
 * password text and hashes the same room ID as the VDO.Ninja webpage.
 */
function decodePasswordValue(value) {
	if (!value) return "";
	try {
		return decodeURIComponent(value);
	} catch (e) {
		return value;
	}
}

function manualPassword() {
	return els.roomPassword.value.trim();
}

/**
 * The VDO.Ninja sub-group to announce/join. A manual entry wins; otherwise
 * the group computed by the mod (configured group or current voice group).
 */
function currentGroup() {
	return els.vdoGroup.value.trim() || state.group;
}

/**
 * Parses the URL field (falling back to the saved snapshot) and sends the
 * parsed connection details to the mod so they persist as the per-server
 * snapshot. Returns the parsed target, or null if nothing usable is set.
 */
function syncSnapshot() {
	let target = null;
	try {
		target = parseVdoUrl(els.vdoUrl.value);
	} catch (e) {
		if (state.snapshot.room || state.snapshot.push || state.snapshot.view) {
			target = { ...state.snapshot };
		} else {
			return null;
		}
	}
	target.password = manualPassword() || target.password;
	state.snapshot.room = target.room || "";
	state.snapshot.push = target.push || "";
	state.snapshot.view = target.view || "";
	state.snapshot.password = target.password || "";
	state.snapshot.hashedPw = target.hashedPw || "";
	state.snapshot.wss = target.wss || "";
	state.snapshot.group = target.group || els.vdoGroup.value.trim();
	send({
		type: "snapshot",
		vdoUrl: els.vdoUrl.value.trim(),
		room: state.snapshot.room,
		push: state.snapshot.push,
		view: state.snapshot.view,
		password: state.snapshot.password,
		hashedPw: state.snapshot.hashedPw,
		wss: state.snapshot.wss,
		group: state.snapshot.group,
	});
	return target;
}

/**
 * Best-effort scan of the embedded VDO.Ninja page via postMessage. The
 * iframe API posts state objects; anything useful (room/stream IDs, display
 * name) that we do not have yet is folded into the snapshot.
 */
window.addEventListener("message", (event) => {
	const data = event.data;
	if (!data || typeof data !== "object") return;
	let touched = false;
	if (typeof data.roomID === "string" && data.roomID && !state.snapshot.room) {
		state.snapshot.room = data.roomID;
		touched = true;
	}
	if (typeof data.streamID === "string" && data.streamID && !state.snapshot.push) {
		state.snapshot.push = data.streamID;
		touched = true;
	}
	const label = data.label || data.displayName;
	if (typeof label === "string" && label.trim() && !els.displayName.value.trim()) {
		els.displayName.value = label.trim();
		sendConfig();
	}
	if (touched) {
	send({
		type: "snapshot",
		vdoUrl: els.vdoUrl.value.trim(),
		room: state.snapshot.room,
			push: state.snapshot.push,
			view: state.snapshot.view,
			password: state.snapshot.password,
			hashedPw: state.snapshot.hashedPw,
			wss: state.snapshot.wss,
			group: state.snapshot.group || els.vdoGroup.value.trim(),
		});
	}
});

// ---------------------------------------------------------------------------
// Join flow: signaling, publish (SVC mic), subscribe (virtual microphone)
// ---------------------------------------------------------------------------

function sdkReady() {
	return typeof VDONinjaSDK !== "undefined";
}

function currentTarget() {
	// Prefer the saved snapshot (from the initial setup), fall back to parsing
	// the URL field. Manual password always wins.
	if (state.snapshot.room || state.snapshot.push || state.snapshot.view) {
		return {
			room: state.snapshot.room,
			password: manualPassword() || state.snapshot.password,
			hashedPw: state.snapshot.hashedPw,
			group: currentGroup() || state.snapshot.group,
			push: state.snapshot.push,
			view: state.snapshot.view,
			wss: state.snapshot.wss,
		};
	}
	const target = parseVdoUrl(els.vdoUrl.value);
	target.password = manualPassword() || target.password;
	return target;
}

function hasConnectionTarget(target) {
	return Boolean(target && (target.room || target.push || target.view));
}

/**
 * Subscribes to another room member's stream so its audio reaches us.
 * Joining a room only lists the other members' stream IDs - no media flows
 * until each stream is explicitly viewed.
 */
async function viewRoomStream(streamId, uuid) {
	if (!streamId || !state.vdo || state.viewed.has(streamId)) return;
	const myUuid = state.vdo.state && state.vdo.state.uuid;
	if (uuid && myUuid && uuid === myUuid) return;
	state.viewed.add(streamId);
	try {
		await state.vdo.view(streamId, { audio: true, video: false });
	} catch (e) {
		state.viewed.delete(streamId);
	}
}

async function join() {
	if (state.joined) {
		leave();
		return;
	}
	if (!sdkReady()) {
		setStatus(els.stSdk, false, "SDK failed to load (offline?)");
		return;
	}
	let target;
	try {
		target = currentTarget();
	} catch (e) {
		setStatus(els.stSig, false, e.message);
		return;
	}
	if (!hasConnectionTarget(target)) {
		setStatus(els.stSig, false, "no room/push ID configured");
		return;
	}

	try {
		state.audioCtx = new AudioContext({ sampleRate: state.sampleRate });
		await state.audioCtx.resume();
	} catch (e) {
		setStatus(els.stSig, false, "audio error: " + e.message);
		return;
	}

	const options = { salt: "vdo.ninja" };
	if (target.wss) options.host = target.wss;
	state.vdo = new VDONinjaSDK(options);
	state.group = currentGroup() || target.group || "";
	state.peerGroups.clear();
	state.viewed.clear();

	// All event listeners must be registered before connect()/joinRoom() -
	// joinRoom only resolves after the room listing arrives, so a listener
	// added later would miss it.
	// Incoming VDO.Ninja audio -> virtual microphone mix + talking state.
	state.vdo.addEventListener("track", (event) => onPeerTrack(event, target));
	state.vdo.addEventListener("peerConnected", () => refreshPeerCount());
	// Announce our VDO.Ninja group to every peer as soon as its data channel
	// opens (mirrors what the VDO.Ninja webpage does with &group=).
	state.vdo.addEventListener("dataChannelOpen", () => announceGroup());
	// Room membership: joining a room lists the other members' stream IDs;
	// view each one so their audio is actually delivered to us.
	state.vdo.addEventListener("listing", (event) => {
		const list = (event.detail && event.detail.list) || [];
		for (const item of list) {
			viewRoomStream(item.streamID, item.UUID || item.uuid);
		}
		if (target.room) {
			const pwNote = target.password ? "" : (target.hashedPw ? " - link has a hashed password; if this is the wrong room, enter the room password in Settings" : "");
			const groupNote = state.group ? ` - group: ${state.group}` : "";
			setStatus(els.stSig, true, `room: ${target.room} - ${list.length} peer${list.length === 1 ? "" : "s"}${pwNote}${groupNote}`);
		}
	});
	state.vdo.addEventListener("videoaddedtoroom", (event) => {
		const detail = event.detail || {};
		viewRoomStream(detail.streamID, detail.UUID || detail.uuid);
	});
	state.vdo.addEventListener("roomJoined", (event) => {
		const roomName = (event.detail && event.detail.room) || target.room;
		setStatus(els.stSig, true, `room: ${roomName} - joining peers...`);
	});
	// Learn each peer's display name and groups from the VDO.Ninja info
	// handshake / group announcements.
	state.vdo.addEventListener("peerInfo", (event) => {
		const detail = event.detail || {};
		const uuid = detail.uuid;
		if (!uuid) return;
		const info = detail.info || {};
		const initial = info.initial_group;
		const groups = typeof initial === "string" && initial
			? initial.split(",").map((g) => g.trim()).filter(Boolean)
			: [];
		state.peerGroups.set(uuid, groups);
		const peer = state.peerQueues.get(uuid);
		if (peer) {
			peer.groups = groups;
			const label = info.label || info.displayName;
			if (typeof label === "string" && label.trim()) {
				peer.label = label.trim();
				renderSpeakers();
			}
		}
	});
	state.vdo.addEventListener("dataReceived", (event) => {
		const detail = event.detail || {};
		const data = detail.data;
		if (!data || typeof data !== "object" || typeof data.group !== "string") return;
		const groups = data.group.split(",").map((g) => g.trim()).filter(Boolean);
		state.peerGroups.set(detail.uuid, groups);
		const peer = state.peerQueues.get(detail.uuid);
		if (peer) {
			peer.groups = groups;
			renderSpeakers();
		}
	});
	state.vdo.addEventListener("peerDisconnected", (event) => {
		const uuid = event.detail && event.detail.uuid;
		if (uuid && state.peerQueues.delete(uuid)) {
			renderSpeakers();
		}
	});
	state.vdo.addEventListener("disconnected", () => {
		setStatus(els.stSig, false, "disconnected");
		for (const peerId of Array.from(state.peerQueues.keys())) {
			state.peerQueues.delete(peerId);
		}
		state.peerGroups.clear();
		state.viewed.clear();
		renderSpeakers();
	});
	state.vdo.addEventListener("error", (event) => {
		const detail = event.detail || {};
		const message = typeof detail === "string"
			? detail
			: (detail.error && detail.error.message) || detail.message || "unknown error";
		setStatus(els.stSig, false, "error: " + message);
	});

	setStatus(els.stSig, false, "connecting...");
	try {
		await state.vdo.connect();
		if (target.room) {
			await state.vdo.joinRoom({
				room: target.room,
				password: target.password === "" ? undefined : target.password,
			});
		}
	} catch (e) {
		setStatus(els.stSig, false, "failed: " + e.message);
		return;
	}
	if (!target.room) {
		setStatus(els.stSig, true, "direct stream");
	}

	// Publish the SVC microphone into the room as a silent-to-self WebRTC
	// stream, labeled with the VDO.Ninja display name.
	state.publishDest = state.audioCtx.createMediaStreamDestination();
	const pullNode = state.audioCtx.createScriptProcessor(1024, 1, 1);
	pullNode.onaudioprocess = (e) => {
		const out = e.outputBuffer.getChannelData(0);
		let i = 0;
		while (i < out.length && state.micQueue.length > 0) {
			const chunk = state.micQueue[0];
			let read = 0;
			while (i < out.length && read < chunk.length) {
				out[i++] = chunk[read++] / 32768;
			}
			if (read >= chunk.length) {
				state.micQueue.shift();
			} else {
				state.micQueue[0] = chunk.subarray(read);
			}
		}
		for (; i < out.length; i++) {
			out[i] = 0; // underrun: brief silence
		}
	};
	pullNode.connect(state.publishDest);

	const label = els.displayName.value.trim() || "Minecraft";
	try {
		await state.vdo.publish(state.publishDest.stream, {
			room: target.room || undefined,
			// In a room, publish under our own stream ID so we never collide
			// with the push ID from the user's link (which their own VDO.Ninja
			// tab may already be publishing).
			streamID: target.room ? state.streamId : (target.push || state.streamId),
			label: label,
		});
	} catch (e) {
		setStatus(els.stPub, false, "failed: " + e.message);
		return;
	}
	setStatus(els.stPub, true, `as "${label}"`);

	state.joined = true;
	announceGroup();
	els.join.textContent = "Leave bridge";
	els.join.classList.add("active");
	send({ type: "joined" });
}

/**
 * Tells every connected VDO.Ninja peer which group we are in. VDO.Ninja
 * guests and the director use this to place the Minecraft bridge in the
 * same sub-group UI/filtering as the room's other group members.
 */
function announceGroup() {
	if (!state.vdo || !state.group) return;
	try {
		state.vdo.sendData({ group: state.group });
	} catch (e) {
		// Data channels may not be open yet; the dataChannelOpen listener
		// re-announces to each new peer.
	}
}

function leave() {
	state.joined = false;
	els.join.textContent = state.mode === "auto" ? "Reconnect" : "I've joined";
	els.join.classList.remove("active");
	try {
		if (state.vdo) state.vdo.disconnect();
	} catch (e) { /* ignore */ }
	state.vdo = null;
	for (const peerId of Array.from(state.peerQueues.keys())) {
		state.peerQueues.delete(peerId);
	}
	state.peerGroups.clear();
	state.viewed.clear();
	setStatus(els.stSig, false, "not connected");
	setStatus(els.stPub, false, "not publishing");
	send({ type: "left" });
	renderSpeakers();
}

els.join.addEventListener("click", async () => {
	if (state.mode === "setup" && !state.joined) {
		// Confirm the one-time setup. Persist whatever the page can parse
		// right now (plus the raw URL - the mod parses it too as a fallback),
		// then start the bridge immediately for instant feedback. The mod's
		// init reply flips the page into auto mode.
		state.awaitingConfirm = true;
		setStatus(els.stSig, true, "saving setup...");
		sendConfig();
		const target = syncSnapshot();
		send({ type: "setupDone" });
		if (hasConnectionTarget(target)) {
			await join();
		} else {
			// Page could not parse the link - the mod will parse the saved
			// URL itself and answer with an init that starts the bridge.
			send({ type: "getInit" });
		}
		return;
	}
	join();
});

function autoJoin() {
	if (!hasConnectionTarget(state.snapshot)) {
		// Snapshot is empty (e.g. URL set but setup never finished) - fall
		// back to the setup flow.
		state.mode = "setup";
		applyMode();
		return;
	}
	join();
}

// ---------------------------------------------------------------------------
// Incoming peers: mix into the virtual microphone + talking detection
// ---------------------------------------------------------------------------

function onPeerTrack(event, target) {
	const detail = event.detail || {};
	let stream = (detail.streams && detail.streams[0]) || detail.stream || null;
	if (!stream && detail.track) {
		stream = new MediaStream([detail.track]);
	}
	if (!stream) return;
	const peerId = detail.uuid || detail.streamID || ("peer" + Math.random());
	const label = detail.label || detail.displayName || detail.streamID || "VDO guest";

	const peer = { label, queue: [], samples: 0, talking: false, level: 0, analyser: null, groups: state.peerGroups.get(event.detail.UUID) || [] };
	state.peerQueues.set(peerId, peer);

	const src = state.audioCtx.createMediaStreamSource(stream);
	const proc = state.audioCtx.createScriptProcessor(1024, 1, 1);
	const analyser = state.audioCtx.createAnalyser();
	analyser.fftSize = 1024;
	peer.analyser = analyser;

	proc.onaudioprocess = (e) => {
		const input = e.inputBuffer.getChannelData(0);
		let peak = 0;
		let sumSq = 0;
		const int16 = new Int16Array(input.length);
		for (let i = 0; i < input.length; i++) {
			const s = Math.max(-1, Math.min(1, input[i]));
			int16[i] = s * 32767;
			sumSq += s * s;
			const abs = Math.abs(s);
			if (abs > peak) peak = abs;
		}
		peer.queue.push(int16);
		peer.samples += input.length;
		// Cap per-peer buffering at ~400 ms to keep the virtual microphone live.
		while (peer.samples > state.sampleRate * 0.4 && peer.queue.length > 1) {
			peer.samples -= peer.queue.shift().length;
		}
		peer.level = Math.sqrt(sumSq / input.length);
		const wasTalking = peer.talking;
		peer.talking = peer.level > 0.02 || peak > 0.08;
		if (peer.talking !== wasTalking) renderSpeakers();
	};

	src.connect(analyser);
	// ScriptProcessor only runs when connected to the destination; mute it so
	// participants are not played back through the speakers.
	const mute = state.audioCtx.createGain();
	mute.gain.value = 0;
	proc.connect(mute);
	mute.connect(state.audioCtx.destination);
	src.connect(proc);

	refreshPeerCount();
	renderSpeakers();
}

// 20 ms mixer: sums per-peer queues into 960-sample Int16 frames and sends
// them to the mod, which merges them into the SVC microphone.
setInterval(() => {
	if (!state.joined || !state.ws || state.ws.readyState !== WebSocket.OPEN) return;
	if (!state.config.vdoToMic) return;
	const FRAME = 960;
	const mix = new Int16Array(FRAME);
	let any = false;
	for (const peer of state.peerQueues.values()) {
		// Group isolation: when a group is active, peers that announced other
		// groups are left out of the mix (peers with no group stay audible,
		// matching VDO.Ninja's default handling of ungrouped guests).
		if (state.group && peer.groups.length > 0 && !peer.groups.includes(state.group)) {
			continue;
		}
		let taken = 0;
		while (taken < FRAME && peer.queue.length > 0) {
			const chunk = peer.queue[0];
			const need = FRAME - taken;
			const use = Math.min(chunk.length, need);
			for (let i = 0; i < use; i++) {
				const v = mix[taken + i] + chunk[i];
				mix[taken + i] = Math.max(-32768, Math.min(32767, v));
			}
			taken += use;
			if (use >= chunk.length) {
				peer.queue.shift();
			} else {
				peer.queue[0] = chunk.subarray(use);
			}
			peer.samples -= use;
		}
		if (taken === FRAME) any = true;
	}
	if (any) {
		const bytes = new Uint8Array(mix.buffer);
		state.ws.send(bytes);
	}
}, 20);

// ---------------------------------------------------------------------------
// Speaker list (names come from VDO.Ninja display names / stream labels)
// ---------------------------------------------------------------------------

let lastSpeakerUpdate = 0;
setInterval(() => {
	if (!state.joined) return;
	const list = [];
	for (const peer of state.peerQueues.values()) {
		list.push({ name: peer.label, talking: peer.talking, level: peer.level });
	}
	const now = Date.now();
	if (list.length > 0 || now - lastSpeakerUpdate > 5000) {
		send({ type: "speakers", speakers: list });
		lastSpeakerUpdate = now;
	}
}, 150);

function renderSpeakers() {
	const parts = [];
	for (const peer of state.peerQueues.values()) {
		const excluded = state.group && peer.groups.length > 0 && !peer.groups.includes(state.group);
		const cls = excluded ? ' class="othergroup"' : "";
		parts.push(peer.talking
			? `<span class="talking"${cls}>&#128064; ${escapeHtml(peer.label)}</span>`
			: `<span${cls}>${escapeHtml(peer.label)}</span>`);
	}
	els.speakers.innerHTML = parts.length ? "<b>In room:</b> " + parts.join(" &middot; ") : "";
	refreshPeerCount();
}

function refreshPeerCount() {
	setStatus(els.stPeers, state.peerQueues.size > 0, String(state.peerQueues.size));
}

function escapeHtml(text) {
	const div = document.createElement("div");
	div.textContent = text;
	return div.innerHTML;
}

// ---------------------------------------------------------------------------
// Boot
// ---------------------------------------------------------------------------

const params = new URLSearchParams(location.search);
state.server = params.get("server") || "unknown";

if (sdkReady()) {
	setStatus(els.stSdk, true, "loaded");
} else {
	setStatus(els.stSdk, false, "not loaded");
}

connectWs();
