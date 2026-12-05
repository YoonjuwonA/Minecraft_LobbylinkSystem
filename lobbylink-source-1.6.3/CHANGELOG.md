# Changelog

## 1.6.3
- **Privacy**: the mod no longer sends nearby players' names/coordinates/distances at all (only your own data is sent).
- **Privacy**: the mod no longer sends your UUID, other players' UUIDs, or the address of the server you are playing on. The lobby server now hashes IP addresses on receipt (random per-run salt, rate-limiting only) and never prints or stores raw IPs. See `PRIVACY.md`.
- Public builds (`-Ppublic=true`) ship without any audio files (emotes are silent); private builds keep the sounds.

## 1.6.2
- Bent-limb rendering (elbows/knees) while a bend-enabled emote plays; 3D UFO abduction emote; "Let's Groove Tonight" meme dances (left/right dancer).