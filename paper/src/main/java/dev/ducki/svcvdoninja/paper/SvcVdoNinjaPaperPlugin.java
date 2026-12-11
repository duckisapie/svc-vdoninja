package dev.ducki.svcvdoninja.paper;

import de.maxhenkel.voicechat.api.BukkitVoicechatService;
import dev.ducki.svcvdoninja.server.SvcVdoNinjaServerPlugin;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Paper/Spigot entry point. Registers the shared Simple Voice Chat plugin
 * with {@link BukkitVoicechatService}, which Simple Voice Chat exposes as a
 * Bukkit service. Simple Voice Chat loads all registered plugins when its
 * voice server starts.
 */
public class SvcVdoNinjaPaperPlugin extends JavaPlugin implements Listener {
	private final SvcVdoNinjaServerPlugin voicechatPlugin = new SvcVdoNinjaServerPlugin();
	private boolean registered;

	@Override
	public void onEnable() {
		// With "depend: [voicechat]" Simple Voice Chat has already enabled
		// and registered its service, so this normally succeeds right away.
		registered = tryRegister();
		if (!registered) {
			getLogger().warning("Simple Voice Chat service not available yet - trying again when the server finishes loading.");
			getServer().getPluginManager().registerEvents(this, this);
		}
	}

	@Override
	public void onDisable() {
		HandlerList.unregisterAll((Listener) this);
	}

	@EventHandler
	public void onServerLoad(ServerLoadEvent event) {
		if (registered) {
			return;
		}
		registered = tryRegister();
		if (!registered) {
			getLogger().severe("Simple Voice Chat not found - install/enable it to get the VDO.Ninja group.");
		}
	}

	private boolean tryRegister() {
		BukkitVoicechatService service = getServer().getServicesManager().load(BukkitVoicechatService.class);
		if (service == null) {
			return false;
		}
		service.registerPlugin(voicechatPlugin);
		getLogger().info("Registered the VDO.Ninja group plugin with Simple Voice Chat.");
		return true;
	}
}
