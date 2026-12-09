/* SVC <-> VDO.Ninja bridge page. Runs in the player's browser and talks to
 * the mod over a local WebSocket. VDO.Ninja connectivity uses the official
 * VDO.Ninja SDK (@vdoninja/sdk). */

"use strict";

const els = {
	vdoUrl: document.getElementById("vdoUrl"),
	displayName: document.getElementById("displayName"),
	micToVdo: document.getElementById("micToVdo"),
	vdoToMic: document.getElementById("vdoToMic"),
	save: document.getElementById("save"),
	join: document.getElementById("join"),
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
	config: { vdoUrl: "", displayName: "", micToVdo: true, vdoToMic: true },
	// Outgoing SVC mic samples (Int16) waiting to be published.
	micQueue: [],
	// Per-peer Int16 sample queues feeding the virtual microphone mix.
	peerQueues: new Map(), // peerId -> {label, queue:[Int16Array...], samples}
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
			if (!els.vdoUrl.value) els.vdoUrl.value = state.config.vdoUrl;
			if (!els.displayName.value) els.displayName.value = state.config.displayName;
			els.micToVdo.checked = state.config.micToVdo;
			els.vdoToMic.checked = state.config.vdoToMic;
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

// ---------------------------------------------------------------------------
// Settings UI
// ---------------------------------------------------------------------------

els.save.addEventListener("click", () => {
	send({
		type: "config",
		vdoUrl: els.vdoUrl.value.trim(),
		displayName: els.displayName.value.trim(),
		micToVdo: els.micToVdo.checked,
		vdoToMic: els.vdoToMic.checked,
	});
	els.save.textContent = "Saved!";
	setTimeout(() => (els.save.textContent = "Save settings"), 1500);
});

// ---------------------------------------------------------------------------
// VDO.Ninja room parsing
// ---------------------------------------------------------------------------

function parseVdoUrl(rawUrl) {
	const url = (rawUrl || "").trim();
	if (!url) {
		throw new Error("No VDO.Ninja URL set - save your settings first.");
	}
	let parsed;
	try {
		parsed = new URL(url);
	} catch (e) {
		throw new Error("That VDO.Ninja URL is not valid.");
	}
	const params = parsed.searchParams;
	const room = params.get("room") || params.get("r") || "";
	const password = params.get("password") || params.get("pw") || "";
	const push = params.get("push") || params.get("p") || "";
	const view = params.get("view") || params.get("v") || "";
	let wss = params.get("wss2") || params.get("wss") || "";
	if (wss && !wss.startsWith("wss://") && !wss.startsWith("ws://")) {
		wss = "wss://" + wss;
	}
	if (!room && !view && !push) {
		throw new Error("The VDO.Ninja URL has no room, push or view ID. " +
			"Use a link like https://vdo.ninja/?room=myroom&push=mystream");
	}
	return { url: parsed, room, password, push, view, wss };
}

// ---------------------------------------------------------------------------
// Join flow: signaling, publish (SVC mic), subscribe (virtual microphone)
// ---------------------------------------------------------------------------

function sdkReady() {
	return typeof VDONinjaSDK !== "undefined";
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
		target = parseVdoUrl(els.vdoUrl.value);
	} catch (e) {
		alert(e.message);
		return;
	}

	try {
		state.audioCtx = new AudioContext({ sampleRate: state.sampleRate });
		await state.audioCtx.resume();
	} catch (e) {
		alert("Could not start audio: " + e.message);
		return;
	}

	const options = { salt: "vdo.ninja" };
	if (target.wss) options.host = target.wss;
	state.vdo = new VDONinjaSDK(options);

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
	setStatus(els.stSig, true, target.room ? `room: ${target.room}` : "direct stream");

	// Track incoming VDO.Ninja audio -> virtual microphone mix + talking state.
	state.vdo.addEventListener("track", (event) => onPeerTrack(event, target));
	state.vdo.addEventListener("datachannel", () => refreshPeerCount());
	state.vdo.addEventListener("disconnect", () => {
		setStatus(els.stSig, false, "disconnected");
		for (const peerId of state.peerQueues.keys()) {
			state.peerQueues.delete(peerId);
		}
		renderSpeakers();
	});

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
			streamID: target.push || state.streamId,
			label: label,
		});
	} catch (e) {
		setStatus(els.stPub, false, "failed: " + e.message);
		return;
	}
	setStatus(els.stPub, true, `as "${label}"`);

	state.joined = true;
	els.join.textContent = "Leave bridge";
	els.join.classList.add("active");
	send({ type: "joined" });
}

function leave() {
	state.joined = false;
	els.join.textContent = "I've joined";
	els.join.classList.remove("active");
	try {
		if (state.vdo) state.vdo.disconnect();
	} catch (e) { /* ignore */ }
	state.vdo = null;
	for (const peerId of state.peerQueues.keys()) {
		state.peerQueues.delete(peerId);
	}
	setStatus(els.stSig, false, "not connected");
	setStatus(els.stPub, false, "not publishing");
	send({ type: "left" });
	renderSpeakers();
}

els.join.addEventListener("click", join);

// ---------------------------------------------------------------------------
// Incoming peers: mix into the virtual microphone + talking detection
// ---------------------------------------------------------------------------

function onPeerTrack(event, target) {
	let stream = event.detail.stream;
	if (!stream && event.detail.track) {
		stream = new MediaStream([event.detail.track]);
	}
	if (!stream) return;
	const peerId = event.detail.UUID || event.detail.streamID || ("peer" + Math.random());
	const label = event.detail.label || event.detail.displayName || event.detail.streamID || "VDO guest";

	const peer = { label, queue: [], samples: 0, talking: false, level: 0, analyser: null };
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
		parts.push(peer.talking ? `<span class="talking">&#128064; ${escapeHtml(peer.label)}</span>` : escapeHtml(peer.label));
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
