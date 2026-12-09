package dev.ducki.svcvdoninja.bridge;

import java.util.ArrayDeque;

/**
 * FIFO of 48 kHz 16-bit PCM frames received from the VDO.Ninja bridge page.
 * The Simple Voice Chat microphone pipeline pulls exactly 960 samples (20 ms)
 * per {@code MergeClientSoundEvent} from here.
 */
public class AudioMixer {
	private static final int MAX_BUFFERED_SAMPLES = 48000; // 1 second

	private final ArrayDeque<short[]> queue = new ArrayDeque<>();
	private int bufferedSamples;
	private long lastAudioMillis;

	public synchronized void enqueue(byte[] data) {
		if (data == null || data.length < 2) {
			return;
		}
		int samples = data.length / 2;
		short[] frame = new short[samples];
		for (int i = 0; i < samples; i++) {
			frame[i] = (short) ((data[i * 2] & 0xFF) | (data[i * 2 + 1] << 8));
		}
		queue.add(frame);
		bufferedSamples += samples;
		trim();
	}

	/**
	 * Pops exactly {@code n} samples into {@code out}. Returns false when not
	 * enough audio is buffered yet (the caller stays silent instead of adding
	 * latency).
	 */
	public synchronized boolean poll(int n, short[] out) {
		if (bufferedSamples < n) {
			return false;
		}
		int filled = 0;
		while (filled < n) {
			short[] head = queue.peek();
			if (head == null) {
				return false;
			}
			int take = Math.min(head.length, n - filled);
			System.arraycopy(head, 0, out, filled, take);
			filled += take;
			bufferedSamples -= take;
			if (take >= head.length) {
				queue.poll();
			} else {
				short[] rest = new short[head.length - take];
				System.arraycopy(head, take, rest, 0, rest.length);
				queue.poll();
				queue.addFirst(rest);
			}
		}
		lastAudioMillis = System.currentTimeMillis();
		return true;
	}

	public synchronized boolean hasRecentAudio(long withinMillis) {
		return lastAudioMillis != 0 && System.currentTimeMillis() - lastAudioMillis <= withinMillis;
	}

	public synchronized void clear() {
		queue.clear();
		bufferedSamples = 0;
	}

	private void trim() {
		while (bufferedSamples > MAX_BUFFERED_SAMPLES && !queue.isEmpty()) {
			bufferedSamples -= queue.poll().length;
		}
	}
}
