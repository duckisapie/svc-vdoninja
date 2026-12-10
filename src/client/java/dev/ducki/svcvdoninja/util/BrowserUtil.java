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
 * (Chrome/Edge/Brave/Chromium spawned without a window, so no browser tab
 * bothers the player), with OS specific fallbacks.
 */
public final class BrowserUtil {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");

	private BrowserUtil() {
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
	 * Launches the URL in a headless (invisible) Chromium-based browser so the
	 * bridge runs without any visible tab or window. Returns the process on
	 * success (the caller owns it), or null when no suitable browser is
	 * available.
	 */
	public static Process launchHeadless(String url) {
		for (String candidate : headlessCandidates()) {
			if (!Files.isExecutable(Path.of(candidate))) {
				continue;
			}
			try {
				Path profile = Path.of(System.getProperty("java.io.tmpdir", "."), "svc-vdoninja-headless");
				Files.createDirectories(profile);
				List<String> command = new ArrayList<>();
				command.add(candidate);
				command.add("--headless=new");
				command.add("--autoplay-policy=no-user-gesture-required");
				command.add("--no-first-run");
				command.add("--no-default-browser-check");
				command.add("--disable-extensions");
				command.add("--disable-gpu");
				command.add("--mute-audio");
				command.add("--user-data-dir=" + profile);
				command.add(url);
				ProcessBuilder builder = new ProcessBuilder(command);
				builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
				builder.redirectError(ProcessBuilder.Redirect.DISCARD);
				Process process = builder.start();
				Thread.sleep(1500);
				if (process.isAlive()) {
					LOGGER.info("Launched headless browser for the bridge page (no visible tab)");
					return process;
				}
				LOGGER.debug("Headless candidate {} exited immediately, trying next", candidate);
			} catch (Throwable t) {
				LOGGER.debug("Headless launch failed for {}", candidate, t);
			}
		}
		return null;
	}

	private static List<String> headlessCandidates() {
		List<String> candidates = new ArrayList<>();
		String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
		if (os.contains("win")) {
			String programFiles = System.getenv("ProgramFiles");
			String programFilesX86 = System.getenv("ProgramFiles(x86)");
			String localAppData = System.getenv("LocalAppData");
			if (programFiles != null) {
				candidates.add(programFiles + "\\Google\\Chrome\\Application\\chrome.exe");
				candidates.add(programFiles + "\\Microsoft\\Edge\\Application\\msedge.exe");
				candidates.add(programFiles + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe");
			}
			if (programFilesX86 != null) {
				candidates.add(programFilesX86 + "\\Google\\Chrome\\Application\\chrome.exe");
				candidates.add(programFilesX86 + "\\Microsoft\\Edge\\Application\\msedge.exe");
				candidates.add(programFilesX86 + "\\BraveSoftware\\Brave-Browser\\Application\\brave.exe");
			}
			if (localAppData != null) {
				candidates.add(localAppData + "\\Google\\Chrome\\Application\\chrome.exe");
				candidates.add(localAppData + "\\Chromium\\Application\\chrome.exe");
			}
		} else if (os.contains("mac")) {
			candidates.add("/Applications/Google Chrome.app/Contents/MacOS/Google Chrome");
			candidates.add("/Applications/Microsoft Edge.app/Contents/MacOS/Microsoft Edge");
			candidates.add("/Applications/Brave Browser.app/Contents/MacOS/Brave Browser");
			candidates.add("/Applications/Chromium.app/Contents/MacOS/Chromium");
		} else {
			for (String name : new String[]{
					"google-chrome", "google-chrome-stable", "microsoft-edge",
					"microsoft-edge-stable", "brave-browser", "chromium", "chromium-browser"}) {
				candidates.add("/usr/bin/" + name);
				candidates.add("/usr/local/bin/" + name);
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
