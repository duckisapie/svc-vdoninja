package dev.ducki.svcvdoninja.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Opens the bridge page either visibly (default browser) or headlessly
 * (Chrome/Edge/Brave/Chromium/Firefox spawned without a window, so no browser
 * tab bothers the player), with OS specific fallbacks.
 */
public final class BrowserUtil {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");

	private BrowserUtil() {
	}

	private record BrowserCandidate(String path, boolean firefox) {
	}

	/**
	 * Opens the URL in the default browser (visible tab/window).
	 */
	public static boolean open(String url) {
		try {
			if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
				Desktop.getDesktop().browse(URI.create(url));
				return true;
			}
		} catch (Throwable t) {
			LOGGER.debug("Desktop.browse failed", t);
		}
		return openWithProcess(url);
	}

	/**
	 * Launches the URL in a headless (invisible) browser so the bridge runs
	 * without any visible tab or window. Returns the process on success (the
	 * caller owns it), or null when no suitable browser is available.
	 */
	public static Process launchHeadless(String url) {
		for (BrowserCandidate candidate : candidates()) {
			if (!Files.isExecutable(Path.of(candidate.path()))) {
				continue;
			}
			try {
				Process process = launch(candidate, url);
				Thread.sleep(1500);
				if (process.isAlive()) {
					LOGGER.info("Launched headless browser for the bridge page (no visible tab)");
					return process;
				}
				LOGGER.debug("Headless candidate {} exited immediately, trying next", candidate.path());
			} catch (Throwable t) {
				LOGGER.debug("Headless launch failed for {}", candidate.path(), t);
			}
		}
		return null;
	}

	private static Process launch(BrowserCandidate candidate, String url) throws Exception {
		List<String> command = new ArrayList<>();
		command.add(candidate.path());
		if (candidate.firefox()) {
			Path profile = profileDir("svc-vdoninja-headless-ff");
			Files.createDirectories(profile);
			writeFirefoxPrefs(profile);
			command.add("--headless");
			command.add("--no-remote");
			command.add("--profile");
			command.add(profile.toString());
			command.add(url);
		} else {
			Path profile = profileDir("svc-vdoninja-headless");
			Files.createDirectories(profile);
			command.add("--headless=new");
			command.add("--autoplay-policy=no-user-gesture-required");
			command.add("--no-first-run");
			command.add("--no-default-browser-check");
			command.add("--disable-extensions");
			command.add("--disable-gpu");
			command.add("--mute-audio");
			command.add("--user-data-dir=" + profile);
			command.add(url);
		}
		ProcessBuilder builder = new ProcessBuilder(command);
		builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
		builder.redirectError(ProcessBuilder.Redirect.DISCARD);
		return builder.start();
	}

	private static Path profileDir(String name) {
		return Path.of(System.getProperty("java.io.tmpdir", "."), name);
	}

	private static void writeFirefoxPrefs(Path profile) {
		String prefs = String.join("\n",
				"user_pref(\"media.autoplay.default\", 0);",
				"user_pref(\"media.autoplay.blocking_policy\", 0);",
				"user_pref(\"browser.shell.checkDefaultBrowser\", false);",
				"user_pref(\"browser.sessionstore.resume_from_crash\", false);",
				"user_pref(\"datareporting.policy.dataSubmissionEnabled\", false);",
				"user_pref(\"toolkit.telemetry.enabled\", false);",
				"");
		try {
			Files.writeString(profile.resolve("user.js"), prefs);
		} catch (Exception e) {
			LOGGER.debug("Could not write Firefox headless prefs", e);
		}
	}

	private static List<BrowserCandidate> candidates() {
		List<BrowserCandidate> candidates = new ArrayList<>();
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			String programFiles = System.getenv("ProgramFiles");
			String programFilesX86 = System.getenv("ProgramFiles(x86)");
			String localAppData = System.getenv("LocalAppData");
			if (programFiles != null) {
				candidates.add(new BrowserCandidate(programFiles + "\\Google\\Chrome\\Application\\chrome.exe", false));
				candidates.add(new BrowserCandidate(programFiles + "\\Microsoft\\Edge\\Application\\msedge.exe", false));
				candidates.add(new BrowserCandidate(programFiles + "\\Mozilla Firefox\\firefox.exe", true));
				candidates.add(new BrowserCandidate(programFiles + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe", false));
			}
			if (programFilesX86 != null) {
				candidates.add(new BrowserCandidate(programFilesX86 + "\\Google\\Chrome\\Application\\chrome.exe", false));
				candidates.add(new BrowserCandidate(programFilesX86 + "\\Microsoft\\Edge\\Application\\msedge.exe", false));
				candidates.add(new BrowserCandidate(programFilesX86 + "\\Mozilla Firefox\\firefox.exe", true));
				candidates.add(new BrowserCandidate(programFilesX86 + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe", false));
			}
			if (localAppData != null) {
				candidates.add(new BrowserCandidate(localAppData + "\\Google\\Chrome\\Application\\chrome.exe", false));
				candidates.add(new BrowserCandidate(localAppData + "\\Chromium\\Application\\chrome.exe", false));
			}
		} else if (os.contains("mac")) {
			candidates.add(new BrowserCandidate("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome", false));
			candidates.add(new BrowserCandidate("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge", false));
			candidates.add(new BrowserCandidate("/Applications/Firefox.app/Contents/MacOS/firefox", true));
			candidates.add(new BrowserCandidate("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser", false));
			candidates.add(new BrowserCandidate("/Applications/Chromium.app/Contents/MacOS/Chromium", false));
		} else {
			for (String name : new String[]{
					"google-chrome", "google-chrome-stable", "microsoft-edge",
					"microsoft-edge-stable", "brave-browser", "chromium", "chromium-browser"}) {
				candidates.add(new BrowserCandidate("/usr/bin/" + name, false));
				candidates.add(new BrowserCandidate("/usr/local/bin/" + name, false));
			}
			for (String name : new String[]{"firefox", "firefox-esr"}) {
				candidates.add(new BrowserCandidate("/usr/bin/" + name, true));
				candidates.add(new BrowserCandidate("/usr/local/bin/" + name, true));
			}
		}
		return candidates;
	}

	private static boolean openWithProcess(String url) {
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		try {
			ProcessBuilder builder;
			if (os.contains("win")) {
				builder = new ProcessBuilder("cmd", "/c", "start", "", url);
			} else if (os.contains("mac")) {
				builder = new ProcessBuilder("open", url);
			} else {
				builder = new ProcessBuilder("xdg-open", url);
			}
			builder.start();
			return true;
		} catch (Exception e) {
			LOGGER.error("Could not open browser for {} - open this URL manually", url, e);
			return false;
		}
	}
}
