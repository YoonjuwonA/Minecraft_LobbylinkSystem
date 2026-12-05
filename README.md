Backrooms Lobby Link
A client-side only Fabric mod for a small private community ("yoon's backrooms", a Discord-friends lobby website with a Backrooms-style mini game). It links your Minecraft client to the lobby website you enter yourself and adds a few cosmetic and HUD features.

A parody, made for fun. The mini game this mod belongs to (survivors on the run from a chasing "entity") was inspired by Nico's Nextbots and is an unofficial fan parody. It is not affiliated with, endorsed by or connected to Nico's Nextbots or its creators, and uses none of that game's assets, code or audio.

한국어 안내: README.ko.md

Minecraft	26.2, 26.3 (one jar per version)
Loader	Fabric Loader 0.19.5+ (26.2) / 0.20.1+ (26.3), Fabric API
Java	25
Side	Client only — nothing is installed or required on the server you play on
License	CC0-1.0
Features
Emote wheel — dance and meme emotes visible to other players who run the mod. Includes bent-elbow / bent-knee limb rendering (a skin-aware segmented limb model, used only while such an emote plays) and a 3D UFO "abduction" emote. Emotes are unlocked by items in the lobby website's shop; the lobby server checks ownership.
Game HUD — shows the state of the lobby mini game in your Minecraft screen (role, countdown, scoreboard, fear/heartbeat effects, kill feed, zone distance) and lets you edit the HUD layout in-game.
Zone sounds / titles — the lobby website can play area sounds and show an area-name title based on your own coordinates.
Site chat — messages from the lobby website's chat appear in your Minecraft chat (GIFs become clickable links).
Everything is optional and can be switched off (/lobbylink off, /lobbylink hud off, …).
Privacy — what is sent, and when
Nothing is sent, and no connection is even attempted, until you enter a link key and the lobby address yourself (/lobbylink key <key>, /lobbylink url <address>). The default address is http://localhost. There are no analytics, no ads and no update checking; the only data sent is what is listed below (this is why the Modrinth "telemetry" disclosure is set to Opt-in).

Once linked, only the lobby website you entered receives:

Data	When
Your Minecraft username, your link key, mod / game version	on connect
Your own coordinates, rotation, dimension, sneaking	while moving + a 1 s keep-alive
Death / kill chat messages you receive (translation key + arguments)	when received
World join / leave (singleplayer vs multiplayer, dimension name)	on join / leave
Emote ids and hotkey names you use	when used
Not sent: your IP address (the mod never reads or sends it), the address of the Minecraft server you are on, your UUID, any information about other players (no names, coordinates or distances of nearby players), account tokens, passwords, files, or chat other than death messages. Nothing is ever sent to the Minecraft server you play on.

Versions ≤ 1.6.2 also sent UUIDs, the joined server's address and a list of nearby players; 1.6.3 removed all of that. Details: PRIVACY.md.

Like any website you connect to, the lobby server necessarily sees the IP of the connecting client. The reference lobby server hashes it immediately with a random per-run salt (rate limiting only) and never prints or stores raw IPs. If you run your own lobby server, you are responsible for what it logs.

Fair-play note
During a round of the lobby's own mini game, the lobby website can send the HUD a few pieces of information about other participants of that round:

the player holding the "entity" role is shown the coordinates of the surviving players — for 10 seconds every 30 seconds, continuously in the last minute, plus the last survivor's position every 10 seconds;
one other role is shown the distance (in metres) to the nearest entity.
Only players who have joined the current round and linked this mod can ever appear in that data, and only while the round is running. Players who are not in the round, or who do not run the mod, are never included, and the mod does not collect anything about them. This is a rule of the game itself, played by people who signed up for it.

Do not use the mod on a Minecraft server whose rules forbid this kind of information. You can hide all of it with /lobbylink hud off, or stop the mod from connecting at all by leaving the link key empty (/lobbylink off).

Installation
Install Fabric Loader and Fabric API for your Minecraft version.
Put lobbylink-mc<version>-<mod version>.jar into mods/.
In game: /lobbylink url <your lobby address> and /lobbylink key <key from the website>, then /lobbylink status.
Without a lobby website the mod has nothing to connect to; the reference lobby server (Node.js) is a separate, private project. Everything the mod sends and receives is listed under "Messages" below.

Commands (client)
All commands are client-side only; the mod never sends a chat message or command to the Minecraft server you play on. /lobbylink help lists everything. Main ones: status, url <address>, key <key>, on / off, hud on|off|edit, emote play <id>, chat on|off, plus effect toggles and volume sliders such as fear, countdown, endscreen, zonetitle. Effects can also be previewed from the buttons at the bottom of the HUD editor (/lobbylink hud edit).

Messages
Mod → lobby site (JSON over a WebSocket to the address you entered): hello (name, key, versions), pos (your position / rotation / dimension), death (death message you received), join / leave, emote, action (ready / spectate toggle), missionCode (a mission code you typed with /code).

Lobby site → mod (only drawn on your own screen, nothing is executed): game state (game, zones, board, kill, mission, role, gameEnd, …), the round-participant information described in the fair-play note (survivors, lastSurvivor, entityDist), cosmetic effects (heartbeat, emote, ghosts, entities), chat (site chat lines; GIFs become a link you have to click, and Minecraft asks you to confirm before opening it) and notice (a short text line).

Building
Requires JDK 25.

./gradlew build
Per-version builds pass the matching versions, e.g. for 26.2:

./gradlew clean build -Pminecraft_version=26.2 -Pfabric_api_version=0.161.0+26.2 \
  -Ploader_version=0.19.5 -Ploader_min=0.19.5 -Pmc_dep=~26.2 -Pjar_tag=mc26.2
Add -Ppublic=true to build without any audio files (this is how the public releases are built). Sound files in private builds are third-party recordings whose rights have not been cleared, so they are not part of this repository; emotes are silent in public builds.

Contributing / contact
Issues and pull requests are welcome. Please do not add copyrighted audio or images.

License
CC0 1.0 Universal — public domain dedication. Minecraft and Fabric are trademarks / projects of their respective owners; this mod is not affiliated with Mojang or the Fabric project.
