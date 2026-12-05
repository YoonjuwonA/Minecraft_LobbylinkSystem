# Backrooms Lobby Link — Modrinth 프로젝트 페이지에 붙여넣을 내용

> 아래를 Modrinth 의 "Description" 에 그대로 붙여넣으세요. (Modrinth 는 Markdown 을 써요)

## 프로젝트 설정 값
| 항목 | 값 |
|---|---|
| Name | Backrooms Lobby Link |
| Summary (최대 256자) | Client-side companion for a private "Backrooms" Discord-friends lobby website: cosmetic emote wheel (bent-limb dances, UFO abduction…), in-game HUD and zone sounds. Connects only to a lobby URL you enter yourself. |
| Project type | Mod |
| Environments | Client: **required**, Server: **unsupported** |
| Categories | Cosmetic, Utility, Social |
| License | CC0-1.0 (저장소의 `LICENSE`) |
| Loader | Fabric |
| Game versions | 26.2, 26.3 (필요하면 26.3.x 패치 버전 표시) |
| Dependencies | Fabric API (required) |
| Source code | 올린 GitHub 저장소 주소 |
| Icon | `src/main/resources/assets/lobbylink/icon.png` |

## Description (영어 — Modrinth 는 영어 설명이 기본이에요)

**Backrooms Lobby Link** is a *client-side only* Fabric mod made for a small private community ("yoon's backrooms" — a Discord-friends lobby website with a Backrooms-style mini game). It lets the game talk to *your own* lobby website and adds a few cosmetic things.

### Features
- **Emote wheel** – bent-elbow/bent-knee limb rendering for dance emotes (a 3D skin-aware limb model, used only while such an emote plays), a 3D UFO "abduction" emote, meme dances, etc. Emotes are visible to other players who also run the mod.
- **Game HUD** – shows the state of the lobby mini game (fear effect, countdown, scoreboard, role…) while you play in Minecraft.
- **Zone sounds / voice-chat helper** – the lobby site can play area sounds based on your coordinates.
- Everything is optional and can be switched off with `/lobbylink off`.

### Privacy — what is sent, and when
- **Nothing is sent and no connection is attempted until you enter a link key and a lobby address yourself** (`/lobbylink key …`, `/lobbylink url …`). Default address is `http://localhost`.
- When linked, only the lobby website **you entered** receives: your username, link key, mod/game version, your own coordinates + rotation + dimension, death messages you receive in chat, world join/leave events and emote/hotkey events.
- It sends **only your own data - nothing about other players** (no names/coordinates/distances of nearby players). It does **not** read or send your IP address, the address of the server you play on, your UUID, account tokens, passwords, files or chat messages (other than death messages).
- Nothing is ever sent to the Minecraft server you play on. No telemetry, no ads, no auto-update checks.
- Full table: see `PRIVACY.md` in the source repository.

### Notes
- This is not a server-side mod and gives no gameplay advantage (it only shows information the client already has to *you*, and sends your own position to *your* lobby site).
- Audio files used in the private build are not shipped in the public build, so emotes are silent in this version.
- Source code: <GitHub URL here> · License: CC0-1.0

## 한국어 설명 (선택 — 설명 맨 아래에 같이 넣어도 돼요)
**Backrooms Lobby Link** 는 디스코드 친구들끼리 쓰는 "yoon's backrooms" 로비 사이트용 **클라이언트 전용** 모드예요. 이모트 휠(팔꿈치 · 무릎이 꺾이는 춤, 3D UFO 납치 등), 게임 화면 표시, 구역 효과음을 지원해요.
**연동 키와 로비 주소를 직접 입력하기 전에는 어디에도 연결하지 않고**, 입력한 사이트에만 내 닉네임 · 내 좌표 · 사망 메시지 등 **내 정보만** 보내요 (다른 플레이어 정보는 보내지 않아요). IP 주소 · UUID · 접속한 서버 주소는 읽거나 보내지 않아요 (자세한 표: `PRIVACY.md`).

## 버전(Version) 올릴 때
- 파일: `public-release/lobbylink-mc26.3-<버전>.jar`, `lobbylink-mc26.2-<버전>.jar` (각각 게임 버전을 맞춰 따로 올려요)
- Version number: `gradle.properties` 의 `version`
- Release channel: Release (처음이면 Beta 로 올려서 확인해도 돼요)
- Changelog: `CHANGELOG.md` 의 해당 버전 내용
## 프로젝트를 만들 때 꼭 챙길 것 (Modrinth 콘텐츠 규칙 · 공개 문서 기준)
- **프로젝트 하나 = 모드 하나**: 26.2 용 jar 와 26.3 용 jar 는 **같은 프로젝트의 버전 두 개**로 올려요 (기능이 다른 모드는 별도 프로젝트).
- **제목**은 이름만 (`Backrooms Lobby Link`), **요약**은 제목을 반복하지 않는 짧은 한 줄(위 표의 Summary).
- **설명은 영어 필수** (한국어는 아래에 덧붙이기). 뭘 추가하는 모드인지 · 왜 받는지 · 꼭 알아야 할 점(외부 사이트 연결)을 적어요.
- **외부 서버로 데이터 보내기 공개(§1.11)**: 모드가 사용자가 입력한 사이트로 데이터를 보내므로, 프로젝트의 *Content disclosures(콘텐츠 공개)* 에서 **원격 서버로 데이터를 보낸다**고 체크하고 보내는 항목을 적으세요. 동의 방식은 **Opt-in(사용자가 키와 주소를 직접 입력해야 시작)** 이에요. 개인정보 안내(`PRIVACY.md`) 링크도 걸어요.
- **저작권(§4)**: 공개용 jar 에는 소리 파일이 없어요. 이미지(아이콘, UFO 고양이 그림 등)가 직접 만든 게 아니라면 출처 · 사용 허가를 확인하세요.
- **AI 사용 공개(§6)**: 코드나 에셋의 상당 부분을 AI 도움으로 만들었다면 공개 항목에 체크해야 해요. (이 모드의 코드는 AI 도움을 크게 받았으니 사실대로 표시하세요.)
- **의존성**: 각 버전에 `Fabric API` 를 required 로.
- **라이선스 · 환경**: 메타데이터(CC0-1.0, Client only)가 jar 안 `fabric.mod.json` 과 같아야 해요.
- **검토**: 제출하면 심사를 거쳐요. 목표는 24~48시간이지만 요즘은 2주 이상 걸릴 수 있어요. 심사 중에 프로젝트를 크게 고치면 줄 맨 뒤로 가니, 올리기 전에 설명 · 이미지 · 공개 항목을 다 채우세요.