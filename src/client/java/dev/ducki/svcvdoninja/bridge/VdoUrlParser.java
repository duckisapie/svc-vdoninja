package dev.ducki.svcvdoninja.bridge;

import dev.ducki.svcvdoninja.config.ModConfig;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Parses VDO.Ninja links (room, director, push, view, invite.cam-style
 * obfuscated links, hash-carried passwords) into the per-server snapshot on
 * a {@link ModConfig.ServerEntry}. Mirrors the browser-side parser so a URL
 * entered anywhere (bridge page, Mod Menu, /vdoninja url) ends up usable.
 */
public final class VdoUrlParser {

	private VdoUrlParser() {
	}

	/**
	 * Fills the snapshot fields of the entry from the given URL.
	 *
	 * @return true if a room, push or view target was found
	 */
	public static boolean apply(ModConfig.ServerEntry entry, String rawUrl) {
		String url = rawUrl == null ? "" : rawUrl.trim();
		if (url.isEmpty()) {
			return false;
		}
		if (!url.startsWith("http://") && !url.startsWith("https://")
				&& !url.startsWith("ws://") && !url.startsWith("wss://")) {
			url = "https://" + url;
		}
		URI uri;
		try {
			uri = URI.create(url);
		} catch (Exception e) {
			return false;
		}

		Map<String, String> params = new LinkedHashMap<>();
		collect(params, uri.getRawQuery());

		String password = null;
		String fragment = uri.getRawFragment();
		if (fragment != null && !fragment.isBlank()) {
			if (fragment.contains("=")) {
				collect(params, fragment);
			} else {
				password = decode(fragment);
			}
		}

		String room = first(params, "room", "r", "director");
		String push = first(params, "push", "p", "pushid");
		String view = first(params, "view", "v", "viewid");
		if (password == null) {
			String raw = first(params, "password", "pw", "pass");
			// VDO.Ninja decodes the password query value one extra time after
			// the initial URL decoding; mirror that so the SDK gets the
			// original password text and hashes the same room ID as the
			// VDO.Ninja webpage.
			password = raw == null ? null : decodePassword(raw);
		}
		String hashedPw = first(params, "hashedpw", "hpw");
		String wss = first(params, "wss2", "wss");
		String group = first(params, "group", "groups", "grp");
		if (wss != null && !wss.startsWith("ws://") && !wss.startsWith("wss://")) {
			wss = "wss://" + wss;
		}

		if (room == null && push == null && view == null) {
			room = roomFromPath(uri.getPath());
		}
		if (room == null && push == null && view == null) {
			return false;
		}

		if (room != null) {
			entry.vdoRoom = room;
		}
		if (push != null) {
			entry.vdoPush = push;
		}
		if (view != null) {
			entry.vdoView = view;
		}
		if (password != null) {
			entry.vdoPassword = password;
		}
		if (hashedPw != null) {
			entry.vdoHashedPw = hashedPw;
		}
		if (wss != null) {
			entry.vdoWss = wss;
		}
		if (group != null) {
			entry.vdoGroup = group;
		}
		return true;
	}

	public static boolean hasTarget(ModConfig.ServerEntry entry) {
		return notBlank(entry.vdoRoom) || notBlank(entry.vdoPush) || notBlank(entry.vdoView);
	}

	private static String roomFromPath(String rawPath) {
		if (rawPath == null || rawPath.isBlank()) {
			return null;
		}
		String previous = null;
		String last = null;
		for (String segment : rawPath.split("/")) {
			if (segment.isBlank()) {
				continue;
			}
			if ("director".equalsIgnoreCase(previous)) {
				return segment;
			}
			previous = segment;
			last = segment;
		}
		if (last != null && !last.contains(".") && last.length() <= 128) {
			return last;
		}
		return null;
	}

	private static void collect(Map<String, String> params, String rawQuery) {
		if (rawQuery == null || rawQuery.isBlank()) {
			return;
		}
		for (String pair : rawQuery.split("&")) {
			int eq = pair.indexOf('=');
			if (eq > 0) {
				params.putIfAbsent(decode(pair.substring(0, eq)), decode(pair.substring(eq + 1)));
			} else if (!pair.isBlank()) {
				params.putIfAbsent(decode(pair), "");
			}
		}
	}

	private static String first(Map<String, String> params, String... keys) {
		for (String key : keys) {
			String value = params.get(key);
			if (value != null && !value.isBlank()) {
				return value;
			}
		}
		return null;
	}

	private static String decodePassword(String value) {
		try {
			return URLDecoder.decode(URLDecoder.decode(value, StandardCharsets.UTF_8), StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			return decode(value);
		}
	}

	private static String decode(String value) {
		try {
			return URLDecoder.decode(value, StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			// Not properly percent-encoded (e.g. a raw '%' in an obfuscated ID)
			return value.replace("%25", "%");
		}
	}

	private static boolean notBlank(String value) {
		return value != null && !value.isBlank();
	}
}
