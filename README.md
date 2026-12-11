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

## Setup (one time per server)

1. Install the mod together with [Simple Voice Chat](https://modrinth.com/mod/simple-voice-chat)
   and [Fabric API](https://modrinth.com/mod/fabric-api).
2. Join the server you want to bridge. If the server has a VDO.Ninja URL
   configured and auto-open is enabled, the bridge page opens automatically —
   **setup always opens visibly**, the invisible headless browser is only used
   after setup is done. You can also run `/vdoninja open`, or use the **Open
   bridge page in browser** button in the Mod Menu config screen.
3. On the bridge page (setup mode):
   - paste your **VDO.Ninja URL** — a room link like
     `https://vdo.ninja/?room=myroom&push=mystream`, your director link, or an
     obfuscated link such as `https://invite.cam/...` —
   - if the room is password protected and the link does not already contain
     the password, type it into the **room password** field,
   - set your **display name** (this is what VDO.Ninja shows for you),
   - optionally set a **VDO.Ninja group** (see [Groups](#groups) below),
   - an **embed of the VDO.Ninja room** is shown below so you can set the room
     up without leaving the page; the page also scans it and saves whatever
     connection details it can (room ID, stream ID, display name),
   - the parsed details (room, stream IDs, password, display name) are saved
     as a **snapshot** for this server,
   - click **I've joined** to confirm the snapshot and start the bridge.
4. Keep the tab open while you play. Everyone in the VDO.Ninja room is now
   audible to other Minecraft players through your microphone, and their
   names light up on the HUD while they talk.

## Every other time you join — no browser tab

Once setup is done for a server, that's it. Any time you boot up the game and
join that server, the mod starts the bridge **with no visible browser tab at
all**: it launches a headless (invisible) Chrome/Edge/Firefox/Brave/Chromium process in
the background that connects from the saved snapshot — same room, same
password, same display name, same stream ID. No setup, no buttons, no window.
When you leave the server, the mod stops that process again.

This needs a Chromium- or Gecko-based browser installed (Chrome, Edge,
Firefox, Brave or Chromium — nearly every PC has one of these). Firefox runs
with its own throwaway profile and autoplay allowed. If none is found, or the page
doesn't connect within a few seconds, the mod falls back to opening the page
visibly. You can also turn headless mode off with the **Headless browser (no
tab)** toggle in the Mod Menu config screen, or open the page visibly any time
with `/vdoninja open` (it shows connection status and who is speaking). If you
need to change something (the VDO.Ninja link, password or name), open
**Settings** on the bridge page or the Mod Menu config screen — changing the
URL resets the snapshot and setup runs again.

## Commands

| Command | Description |
| --- | --- |
| `/vdoninja url <url>` | Set the VDO.Ninja URL for the current server |
| `/vdoninja name <name>` | Set your VDO.Ninja display name |
| `/vdoninja group <name>` | Set the VDO.Ninja group (empty = follow your current voice group) |
| `/vdoninja open` | Open the bridge page |
| `/vdoninja toggle` | Enable/disable the bridge for the current server |
| `/vdoninja status` | Show the current bridge state |

Settings are stored per server in `config/svc-vdoninja.json`.

## Mod Menu

With [Mod Menu](https://modrinth.com/mod/mod-menu) installed, open **Mods → SVC ⇄ VDO.Ninja Bridge → Configure** (gear/config button) to get a settings screen. It edits the current (or last connected) server's entry when one is known, otherwise the global defaults. It has fields for the VDO.Ninja URL, display name and group, toggles for auto-open browser / mic-to-VDO / VDO-to-mic / speaker HUD (and per-server enable), and an **Open bridge page in browser** button.

## Building

```bash
./gradlew build                 # for Minecraft 26.4 (default)
./gradlew build -Pminecraft_version=26.3
```

Jars land in `build/libs/` (client mod), `server/build/libs/` (Fabric server plugin) and `paper/build/libs/` (Paper plugin). Requires Java 25.

## Groups

VDO.Ninja's sub-groups (`&group=`) let a room be split so that grouped guests only see and hear others in the same group. The bridge supports this on both sides of the connection:

- **Joining a group:** the bridge announces itself in a VDO.Ninja group using the same mechanism the VDO.Ninja webpage uses. Pick a group with `/vdoninja group <name>`, the **VDO.Ninja group** field on the bridge page/Mod Menu screen, or a `&group=`/`&groups=` parameter in your VDO.Ninja URL. If nothing is configured, the bridge **follows your current voice chat group**: when you join an SVC group (for example the `VDO.Ninja` group created by the server plugin below), the bridge automatically joins the VDO.Ninja group with the same name.
- **Audio isolation:** when a group is active, the bridge only mixes audio from peers that announced that same group; peers that are in another VDO.Ninja group are listed on the HUD but kept out of your virtual microphone. Ungrouped guests stay audible, matching VDO.Ninja's default handling of guests without a group.
- **Cross-group audio** (`&groupaudio`) and other VDO.Ninja group settings keep working for the human participants in the room.

## The VDO.Ninja room as an SVC group (server plugin)

The VDO.Ninja room is backed by a **real Simple Voice Chat group**: install one of the server-side companions and it creates and manages a persistent SVC group - named `VDO.Ninja` by default. The client bridge automatically follows your current voice group, so as soon as you are in that group the bridge joins the VDO.Ninja room under the same group name, everyone in the group shares one voice channel with the VDO room, and the VDO audio stays inside the group instead of being proximity audio.

Two flavors (same plugin logic, same config):

- **Fabric servers:** drop `svc-vdoninja-server-<version>.jar` into the server's `mods/` folder (together with Simple Voice Chat).
- **Paper/Spigot servers:** drop `svc-vdoninja-paper-<version>.jar` into the server's `plugins/` folder (together with the Simple Voice Chat plugin). It registers with Simple Voice Chat through its `BukkitVoicechatService` and creates the group when the voice server starts.

Config lives in `config/svc-vdoninja-server.json` (created for you, same on both):

| Option | Default | Description |
| --- | --- | --- |
| `groupName` | `VDO.Ninja` | Name of the voice group (this is also the VDO.Ninja group name the client bridge uses) |
| `groupPassword` | *(empty)* | Optional group password |
| `hidden` | `false` | Hide the group from the voice chat group list |
| `autoJoin` | `false` | Automatically move every joining player into the group |

The plugin needs no configuration to work: install it, and the group exists. The client mod then automatically follows that group (see [Groups](#groups)). If you want every joining player dropped straight into the group, set `autoJoin` to `true`.

## Notes and limitations

- VDO.Ninja audio reaches other players **through your microphone signal**,
  so it transmits only while your SVC mic is live (voice activation triggered
  or push-to-talk held). This is by design — it keeps SVC's moderation,
  muting and group behavior in control.
- The WebRTC audio path always runs inside a browser process (headless by
  default; Chrome, Edge, Firefox, Brave and Chromium are detected).
  By default that process is headless (invisible, managed by the mod); if you
  disable headless mode, the bridge page must stay open in a visible tab
  instead. Setup, however, only happens once per server.
- The page loads the VDO.Ninja SDK from a CDN; a local copy of the room URL
  still works while the tab is open.
- Password-protected rooms are supported: if the link carries the password
  (`&password=`/`&pw=`) it is saved in the snapshot automatically; otherwise
  type it into the room password field during setup. Links that only contain
  a pre-hashed password (`&hashedpw=`) are stored as-is, but the room
  password field is the reliable way to join those rooms.
- Audio is 48 kHz mono, 20 ms frames, matching SVC's codec frame size.
- The local bridge server listens on `127.0.0.1` only and is started only
  when the bridge is used.

## License

MIT — see [LICENSE](LICENSE).
