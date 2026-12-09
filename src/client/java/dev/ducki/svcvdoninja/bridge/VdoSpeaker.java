package dev.ducki.svcvdoninja.bridge;

/**
 * A single VDO.Ninja participant and its live talking state, as reported by
 * the bridge page (RMS based) using VDO.Ninja's display name/label.
 */
public class VdoSpeaker {
	public final String name;
	public volatile boolean talking;
	public volatile float level;

	public VdoSpeaker(String name) {
		this.name = name;
	}
}
