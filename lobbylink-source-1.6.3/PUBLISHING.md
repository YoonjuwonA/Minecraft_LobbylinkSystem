# 모드 공개 배포 가이드 (서버 운영진 요구사항 대응)

서버 쪽 요구: *이벤트용 모드를 넘어서는 모드는 **Modrinth 에 올리거나 소스코드를 공개**해서 배포할 것.*
그래서 아래 두 가지를 같이 하면 돼요 (둘 다 하는 걸 추천 — 운영진이 코드 · 데이터 흐름을 직접 확인할 수 있어요).

## 이미 준비된 것
| 항목 | 위치 |
|---|---|
| 공개용 jar (소리 파일 뺀 것) | `public-release/lobbylink-mc26.2-1.6.3.jar`, `lobbylink-mc26.3-1.6.3.jar` |
| 소스 압축본 (빌드 결과 · 소리 · 설치 exe 제외) | `lobbylink-source-1.6.3.zip` |
| 보내는 데이터 설명 (운영진에게 보여줄 문서) | `PRIVACY.md` |
| Modrinth 페이지 문구 · 설정값 | `MODRINTH.md` |
| 변경 기록 | `CHANGELOG.md` |
| 라이선스 | `LICENSE` (CC0-1.0) |

## 왜 공개용을 따로 만들었나요? (소리 파일)
`groove.ogg`(Let's Groove Tonight), `take_l.ogg`, `ufo_abduct.ogg`, 괴물 발소리 · 지직 소리는 **직접 구한 음원**이라 저작권 문제가 있을 수 있어요. Modrinth 는 권리를 확인할 수 없는 파일이 든 모드를 반려할 수 있어요.
그래서 `./gradlew build -Ppublic=true ...` 로 만들면 소리 파일 · `sounds.json` 이 빠져요 (춤 · 화면 효과는 그대로, 소리만 안 나요). 친구들에게 나눠주는 설치 프로그램 쪽(`release.ps1`)은 기존처럼 소리가 들어가요.
→ 소리를 공개 버전에도 넣고 싶으면 **직접 만들었거나 사용 허가가 있는 소리**로 바꾼 뒤 `-Ppublic` 제외 목록에서 빼세요.

## 1) GitHub 에 소스 공개 (5분)
1. https://github.com/new 에서 저장소 만들기 (예: `backrooms-lobby-link`, Public).
2. 이 폴더(`fabric-mod`)에서:
   ```powershell
   git init
   git add .
   git commit -m "Backrooms Lobby Link 1.6.3"
   git branch -M main
   git remote add origin https://github.com/<내아이디>/backrooms-lobby-link.git
   git push -u origin main
   ```
   `.gitignore` 가 `build/` · `run/` · `test-builds/` · `public-release/` · 소리 파일을 빼 줘요.
3. (선택) 로비 서버(`server.js` 등)는 따로 두거나 비공개로 해도 돼요 — 모드가 서버에 보내는 것은 `PRIVACY.md` 에 다 적혀 있어요. 서버 코드도 보여 주고 싶으면 `privacy.js`(IP 해시) 와 `modbridge.js`(모드가 보낸 메시지를 받는 곳)만 공개해도 운영진이 확인하기 충분해요.

## 2) Modrinth 에 올리기
1. https://modrinth.com 에서 계정 만들기 → **Create a project** (Mod).
2. `MODRINTH.md` 의 설정값 표대로 채우고, 설명은 영어 부분을 붙여넣어요. Source code 칸에 GitHub 주소.
3. Versions → Create version: `public-release/` 의 jar 를 게임 버전별로(26.2 / 26.3) 올려요. Loader Fabric, Dependency Fabric API(required).
4. 제출하면 Modrinth 검토(보통 1~수일)를 거쳐 공개돼요.
> 계정 만들기 · 업로드 · 제출은 본인이 직접 해야 해요 (계정 정보를 제가 대신 입력할 수 없어요).

## 서버 운영진에게 줄 설명 (복붙용)
> 모드는 클라이언트 전용이고 소스는 <GitHub 주소> / Modrinth <주소> 에 공개했습니다. 연동 키와 사이트 주소를 사용자가 직접 입력하기 전에는 아무 곳에도 연결하지 않고, 마크 서버로는 아무것도 보내지 않습니다. 보내는 데이터 목록은 PRIVACY.md 에 있습니다. IP 주소는 모드가 읽지도 보내지도 않고, 제 로비 서버는 접속 제한용으로만 받자마자 해시해서(화면 · 파일에 원본 주소 없음) 씁니다. 1.6.3 부터 UUID · 접속 서버 주소도 보내지 않습니다.

## 주의 (정직하게)
- 로비 서버를 쓰는 한, 연결하는 사람의 IP 는 **기술적으로는** 그 서버에 도착해요(웹사이트 접속이 원래 그래요). 그래서 "받지 않는다" 가 아니라 "저장 · 출력하지 않고 해시한다" 로 설명했어요. 운영진이 이것도 불편해하면 `/lobbylink off` 로 끄고 마크 서버에서는 안 쓰는 선택지가 있어요.
- 이 서버(마크 서버)가 "다른 사람 좌표/닉네임을 외부로 보내는 것" 자체를 금지하는지 규칙을 한 번 확인하세요. 모드는 화면에 보이는 정보만 쓰지만, 운영진이 허용 범위를 정할 수 있어요.
- 설치 프로그램(`LobbyLinkInstaller.exe`)은 Modrinth 에 올릴 수 없어요 (jar 만). 소스(`installer/`)는 GitHub 에 들어가요.