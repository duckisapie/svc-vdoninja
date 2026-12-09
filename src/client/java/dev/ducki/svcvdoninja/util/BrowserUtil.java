package dev.ducki.svcvdoninja.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Desktop;
import java.net.URI;
import java.util.Locale;

/**
 * Opens the bridge page in the default browser, with OS specific fallbacks so
 * no Minecraft mapping-sensitive code is required.
 */
public final class BrowserUtil {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja");

	private BrowserUtil() {
	}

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
