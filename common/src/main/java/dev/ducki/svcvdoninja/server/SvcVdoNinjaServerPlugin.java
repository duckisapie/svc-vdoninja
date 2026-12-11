package dev.ducki.svcvdoninja.server;

import de.maxhenkel.voicechat.api.Group;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatServerApi;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.PlayerConnectedEvent;
import de.maxhenkel.voicechat.api.events.VoicechatServerStartedEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;

/**
 * Simple Voice Chat server plugin that owns the voice group mirroring the
 * VDO.Ninja room's sub-group. The client bridge joins the VDO.Ninja room as
 * that group, so every player in this voice group shares a single voice
 * channel with the VDO.Ninja side.
 *
 * <p>Config: config/svc-vdoninja-server.json (groupName, groupPassword,
 * hidden, autoJoin).
 */
public class SvcVdoNinjaServerPlugin implements VoicechatPlugin {
	private static final Logger LOGGER = LoggerFactory.getLogger("svc-vdoninja-server");

	private volatile Group group;

	@Override
	public String getPluginId() {
		return "svc-vdoninja-server";
	}

	@Override
	public void registerEvents(EventRegistration registration) {
		registration.registerEvent(VoicechatServerStartedEvent.class, event -> {
			VoicechatServerApi api = event.getVoicechat();
			Group created = ensureGroup(api);
			if (created != null) {
				LOGGER.info("Voice group '{}' is ready - the VDO.Ninja bridge joins the room as this group",
						created.getName());
			}
		});

		registration.registerEvent(PlayerConnectedEvent.class, event -> {
			if (!ServerConfig.get().autoJoin) {
				return;
			}
			Group current = group;
			if (current == null) {
				current = ensureGroup(event.getVoicechat());
			}
			if (current == null || event.getConnection() == null) {
				return;
			}
			if (event.getConnection().isInGroup()) {
				return;
			}
			event.getConnection().setGroup(current);
			LOGGER.debug("Moved {} into the VDO.Ninja group", event.getConnection().getPlayer().getUuid());
		});
	}

	/**
	 * Finds or creates the persistent voice group named in the config.
	 */
	private synchronized Group ensureGroup(VoicechatServerApi api) {
		Group current = group;
		if (current != null && groupExists(api, current.getId())) {
			return current;
		}
		if (api == null) {
			return null;
		}
		ServerConfig config = ServerConfig.get();
		String name = config.groupName == null || config.groupName.isBlank() ? "VDO.Ninja" : config.groupName.trim();

		Group existing = findGroupByName(api, name);
		if (existing != null) {
			group = existing;
			return existing;
		}

		String password = config.groupPassword == null || config.groupPassword.isBlank() ? null : config.groupPassword;
		Group built = api.groupBuilder()
				.setName(name)
				.setPassword(password)
				.setPersistent(true)
				.setHidden(config.hidden)
				.build();
		group = built;
		return built;
	}

	private static boolean groupExists(VoicechatServerApi api, java.util.UUID groupId) {
		return api != null && api.getGroup(groupId) != null;
	}

	private static Group findGroupByName(VoicechatServerApi api, String name) {
		Collection<Group> groups = api.getGroups();
		if (groups == null) {
			return null;
		}
		for (Group candidate : groups) {
			if (candidate != null && name.equals(candidate.getName())) {
				return candidate;
			}
		}
		return null;
	}
}
