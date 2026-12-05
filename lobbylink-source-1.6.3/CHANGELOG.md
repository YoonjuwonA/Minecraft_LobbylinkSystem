# Changelog

## 1.6.3
- **Privacy**: the mod no longer sends nearby players' names/coordinates/distances at all (only your own data is sent).
- **Privacy**: the mod no longer sends your UUID, other players' UUIDs, or the address of the server you are playing on. The lobby server now hashes IP addresses on receipt (random per-run salt, rate-limiting only) and never prints or stores raw IPs. See `PRIVACY.md`.
- Public builds (`-Ppublic=true`) ship without any audio files (emotes are silent); private builds keep the sounds.
- **Removed the "send death command" key (default B) and the `deathCommand` setting.** The mod no longer sends any chat message or command to the Minecraft server you play on.
- **Removed all `test` sub-commands** (`/lobbylink ... test`, `emote test`, `ghost test`, `monster test|stop`, `zonetitle test <name>`) and the matching debug code. `emote test` could play emotes without owning them; effects can still be previewed from the buttons in the HUD editor.
- Removed the UFO "alien cat" picture (its source image was not ours to redistribute).
- The public source no longer contains the installer, release script or debugging harness.
- Documented in README / PRIVACY exactly which round-participant information the lobby site can show in the HUD.

## 1.6.2
- Bent-limb rendering (elbows/knees) while a bend-enabled emote plays; 3D UFO abduction emote; "Let's Groove Tonight" meme dances (left/right dancer).