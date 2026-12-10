package dev.ducki.svcvdoninja.vdo;

import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientSoundEvent;
import de.maxhenkel.voicechat.api.events.ClientVoicechatConnectionEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import de.maxhenkel.voicechat.api.events.MergeClientSoundEvent;
import dev.ducki.svcvdoninja.bridge.BridgeManager;

/**
 * Simple Voice Chat plugin registered through the "voicechat" entrypoint.
 * <p>
 * - {@link ClientSoundEvent} taps the processed SVC microphone (after
 *   activation, denoising and all SVC mic settings) and streams it to the
 *   bridge page, which publishes it into the VDO.Ninja room.
 * - {@link MergeClientSoundEvent} is the virtual microphone: audio coming
 *   from the VDO.Ninja room is merged into the local microphone signal, so it
 *   is transmitted by SVC exactly like your own voice (and voice activation
 *   / push to talk / muting all behave as usual).
 */
public class VdoVoicechatPlugin implements VoicechatPlugin {

	@Override
	public String getPluginId() {
		return "svc-vdoninja";
	}

	@Override
	public void registerEvents(EventRegistration registration) {
		registration.registerEvent(ClientVoicechatConnectionEvent.class, event -> {
			BridgeManager.get().onClientApi(event.getVoicechat(), event.isConnected());
			BridgeManager.get().onVoicechatConnection(event.isConnected(), ServerNames.currentServer());
		});

		registration.registerEvent(ClientSoundEvent.class, event -> {
			if (event.getRawAudio() != null && event.getRawAudio().length > 0) {
				BridgeManager.get().onMicAudio(event.getRawAudio());
			}
		});

		registration.registerEvent(MergeClientSoundEvent.class, event -> {
			short[] frame = new short[960];
			if (BridgeManager.get().mergeVdoAudio(frame)) {
				event.mergeAudio(frame);
			}
		});
	}
}
