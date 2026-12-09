# SVC ⇄ VDO.Ninja Bridge

A client-side Fabric mod that bridges **Simple Voice Chat** (SVC) to
**[VDO.Ninja](https://vdo.ninja)** for Minecraft **26.3** and **26.4**.

You point the mod at your VDO.Ninja URL for a specific server. When you join
that server, the mod opens a browser page for your VDO.Ninja room. Once you
click **"I've joined"**, the bridge goes live:

- **SVC mic → VDO.Ninja** — your Simple Voice Chat microphone (after SVC's
  activation, denoising and push-to-talk processing) is streamed into your
  VDO.Ninja room via WebRTC, labeled with your VDO.Ninja display name.
- **VDO.Ninja → virtual microphone** — audio from everyone in the VDO.Ninja
  room is mixed locally and merged into SVC as a virtual microphone, so it is
  transmitted to other players exactly like your own voice. Because it flows
  through SVC's normal mic pipeline, your SVC settings (push-to-talk, voice
  activation, mute) all behave as usual: VDO participants are transmitted
  whenever your mic would be live.
- **Who's talking** — the mod tracks per-speaker levels in the browser using
  the VDO.Ninja stream labels (display names) and renders a talking list on
  the HUD. It also keeps its own speaker list on the bridge page.

## How it works

```
Minecraft client                          Browser (bridge page)
┌──────────────────────────┐              ┌────────────────────────────┐
│ Simple Voice Chat        │  SVC mic PCM │ VDO.Ninja SDK (WebRTC)     │
│  ├─ ClientSoundEvent ────┼─────────────►│  ├─ publish(stream, label) │
│  └─ MergeClientSoundEvent│  mixed PCM   │  └─ track events (peers)   │
│      ◄───── (virtual mic)┼──────────────┤      └─ mix + RMS meters   │
│ HUD speaker list ◄───────┼── JSON state ┘                            │
│ local WebSocket server   │            127.0.0.1 only                 │
└──────────────────────────┘                                           │
        │ voicechat entrypoint (SVC API)                               │
        ▼                                                              │
   SVC server ── other players hear VDO participants via your mic      │
                                                                       │
   Your VDO.Ninja room: https://vdo.ninja/?room=...&push=... ◄─────────┘
```

The mod runs a tiny HTTP + WebSocket server on `127.0.0.1` (default port
`26140`, configurable in `config/svc-vdoninja.json`). The browser page it
serves uses the official [`@vdoninja/sdk`](https://sdk.vdo.ninja) to connect
to your VDO.Ninja room, publishes a synthesized microphone stream built from
SVC's mic, and returns the room's mixed audio to the mod. No OS virtual audio
device is required — the "virtual microphone" is SVC's own
`MergeClientSoundEvent` hook.

## Setup

1. Install the mod together with [Simple Voice Chat](https://modrinth.com/mod/simple-voice-chat)
   and [Fabric API](https://modrinth.com/mod/fabric-api).
2. Join the server you want to bridge. If the server has a VDO.Ninja URL
   configured and auto-open is enabled, the bridge page opens automatically;
   otherwise run `/vdoninja open`.
3. On the bridge page:
   - paste your **VDO.Ninja URL** (a room link like
     `https://vdo.ninja/?room=myroom&push=mystream`, or your director link),
   - set your **display name** (this is what VDO.Ninja shows for you),
   - click **Save settings**, then **I've joined**.
4. Keep the tab open while you play. Everyone in the VDO.Ninja room is now
   audible to other Minecraft players through your microphone, and their
   names light up on the HUD while they talk.

## Commands

| Command | Description |
| --- | --- |
| `/vdoninja url <url>` | Set the VDO.Ninja URL for the current server |
| `/vdoninja name <name>` | Set your VDO.Ninja display name |
| `/vdoninja open` | Open the bridge page |
| `/vdoninja toggle` | Enable/disable the bridge for the current server |
| `/vdoninja status` | Show the current bridge state |

Settings are stored per server in `config/svc-vdoninja.json`.

## Mod Menu

With [Mod Menu](https://modrinth.com/mod/mod-menu) installed, open **Mods → SVC ⇄ VDO.Ninja Bridge → Configure** (gear/config button) to get a settings screen. It edits the current (or last connected) server's entry when one is known, otherwise the global defaults. It has fields for the VDO.Ninja URL and display name, toggles for auto-open browser / mic-to-VDO / VDO-to-mic / speaker HUD (and per-server enable), and an **Open bridge page in browser** button.

## Building

```bash
./gradlew build                 # for Minecraft 26.4 (default)
./gradlew build -Pminecraft_version=26.3
```

Jars land in `build/libs/`. Requires Java 25.

## Notes and limitations

- VDO.Ninja audio reaches other players **through your microphone signal**,
  so it transmits only while your SVC mic is live (voice activation triggered
  or push-to-talk held). This is by design — it keeps SVC's moderation,
  muting and group behavior in control.
- The bridge page must stay open (and unmuted by the browser) while playing.
- The page loads the VDO.Ninja SDK from a CDN; a local copy of the room URL
  still works while the tab is open.
- Audio is 48 kHz mono, 20 ms frames, matching SVC's codec frame size.
- The local bridge server listens on `127.0.0.1` only and is started only
  when the bridge is used.

## License

MIT — see [LICENSE](LICENSE).
