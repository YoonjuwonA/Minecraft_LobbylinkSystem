# 개인정보 · 보내는 데이터 안내 (Privacy / Data disclosure)

Backrooms Lobby Link 는 **클라이언트 전용** 모드예요. 마인크래프트 서버(월드)에는 아무것도 보내지 않고, 설치한 사람이 **직접 입력한 로비 사이트 주소**로만 연결해요.

## 기본 상태에서는 아무데도 연결하지 않아요
- 로비 주소 기본값은 `http://localhost`(내 컴퓨터)이고 연동 키는 비어 있어요. **연동 키가 비어 있으면 연결을 아예 시도하지 않아요.** `/lobbylink url <주소>` 와 `/lobbylink key <키>` 를 사용자가 직접 입력해야만 그 주소로 연결해요.
- 모드는 광고 · 분석(텔레메트리) · 자동 업데이트 확인을 하지 않아요.

## 연결했을 때 로비 서버로 보내는 것
| 항목 | 내용 | 언제 |
|---|---|---|
| 로그인 | 마크 닉네임, 연동 키(사이트에서 발급), 모드 버전, 마크 버전 | 연결할 때 |
| 내 위치 | 좌표 · 바라보는 방향 · 차원(오버월드/네더/엔드) · 웅크림 | 움직일 때 + 1초마다 생존 신호 |
| 사망 메시지 | 채팅으로 오는 사망/킬 메시지(번역 키 + 인자) | 사망 메시지를 받을 때 |
| 월드 입장/퇴장 | 싱글/멀티 구분, 차원 이름 | 입장 · 퇴장할 때 |
| 이모트/단축키 | 내가 쓴 이모트 id, 사이트 조작 단축키 이름(준비 · 관전 전환) | 쓸 때 |
| 미션 코드 | `/code` 로 내가 직접 입력한 미션 코드 | 입력할 때 |

## 보내지 않는 것 (1.6.3부터 더 줄였어요)
- **주변에 있는 다른 플레이어의 닉네임 · 좌표 · 거리** — 모드는 **내 정보만** 보내고, 다른 사람의 정보는 일절 보내지 않아요. (1.6.2 이전 버전은 주변 사람 목록을 보냈지만 로비 서버는 저장만 하고 쓰지 않았어요. 1.6.3 에서 보내는 것 자체를 없앴어요.)
- **내 IP 주소 · 접속한 마크 서버의 주소 · 내 UUID · 다른 사람의 UUID** — 모드는 이것들을 읽거나 보내지 않아요. (1.6.2 이전 버전은 UUID 와 접속한 마크 서버 주소도 보냈지만 로비 서버는 쓰지 않았어요. 1.6.3 에서 없앴어요.)
- 계정 토큰 · 비밀번호 · 채팅 내용(사망 메시지 제외) · 파일 · 화면.
- **접속한 마크 서버로는 채팅이든 명령어든 아무것도 보내지 않아요.**

## 반대로, 로비 서버에서 받아 내 화면에 띄우는 것
로비 미니게임이 진행되는 동안 로비 서버는 모드에 **그 판의 참가자** 정보를 보낼 수 있고, 모드는 그것을 **내 화면에만** 그려요 (아무것도 실행하지 않아요).
- **엔티티 역할**: 살아 있는 생존자들의 좌표 (30초마다 10초간, 마지막 1분은 계속, 마지막 생존자는 10초마다).
- 다른 한 역할: 가장 가까운 엔티티까지의 거리(m).
- 이 정보에는 **그 판에 참가했고 이 모드를 연결한 사람만** 나오고, 판이 진행되는 동안에만 보내요. 참가하지 않았거나 모드가 없는 사람은 들어 있지 않고, 모드는 그런 사람에 대해 아무것도 모으지 않아요.
- 이런 정보를 금지하는 마크 서버에서는 쓰지 마세요. `/lobbylink hud off` 로 모두 숨길 수 있어요.

## 로비 서버가 IP 주소를 다루는 방법 (서버 측)
웹소켓/HTTP 연결에서는 상대 IP 가 기술적으로 서버에 도착해요(어떤 사이트에 접속해도 마찬가지예요). 그래서 로비 서버(`privacy.js`)는:
- 도배 · 계정 생성 횟수 · 키 오입력 횟수 제한에만 IP 를 쓰고, **받자마자 무작위 소금(서버를 켤 때마다 새로 만들고 저장하지 않음)으로 해시한 꼬리표(`ip-xxxxxxxxxx`)로만** 다뤄요.
- **진짜 주소를 화면(콘솔) · 로그 파일 · 데이터 파일 · 사이트 화면 어디에도 남기거나 보여 주지 않아요.** 꼬리표는 서버를 껐다 켜면 사라지고, 꼬리표로 원래 주소를 알아낼 수도 없어요.
- 자기 로비 서버를 따로 운영하는 사람은 그 서버가 무엇을 기록하는지 스스로 책임져야 해요 — 이 모드는 입력한 주소로만 연결해요.

## 끄는 법
- `/lobbylink key` 를 지우거나(빈 값) `/lobbylink url http://localhost` 로 되돌리면 어떤 데이터도 나가지 않아요.
- 모드를 지우면 끝이에요. 모드는 설정 파일(`config/lobbylink.json`) 외에 아무것도 저장하지 않아요.

---

# English summary

**Backrooms Lobby Link** is a *client-side only* Fabric mod. It never sends anything to the Minecraft server you play on, and it **does not attempt any connection until the player manually enters a link key and a lobby website address** (`/lobbylink url`, `/lobbylink key`). The default address is `http://localhost`. No telemetry, no ads, no update checks.

When linked, it sends to that lobby site only: your Minecraft username, your link key, mod/game version, your own coordinates/rotation/dimension, death messages you receive in chat, world join/leave events, and emote/hotkey events.

It sends **only your own data - nothing about other players** (no names, coordinates or distances of nearby players). It does **not** read or send your IP address, the address of the Minecraft server you are on, your UUID, anyone's UUID, account tokens, chat messages (other than death messages) or files. (Versions ≤ 1.6.2 sent UUIDs and the joined server's address; 1.6.3 stops sending them.)

The mod never sends a chat message or command to the Minecraft server you play on.

**What the lobby site can show on your screen (display only, nothing is executed):** during a round of the lobby mini game, the player with the "entity" role is shown the coordinates of the surviving *participants of that round* (10 s every 30 s, continuously in the last minute, plus the last survivor every 10 s), and one other role is shown the distance to the nearest entity. Only players who joined the current round and linked this mod can appear, and only while the round runs; players outside the round or without the mod are never included and nothing is collected about them. Do not use the mod on servers whose rules forbid this; `/lobbylink hud off` hides it all.

The companion lobby server hashes IP addresses with a random per-run salt immediately on receipt (only for rate limiting) and never prints or stores raw IPs.