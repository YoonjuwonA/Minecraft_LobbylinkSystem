package com.yoon.lobbylink;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/** config/lobbylink.json — 게임을 끈 상태에서 직접 고쳐도 되고, 게임 안에서 /lobbylink 명령어로 바꿔도 됩니다. */
public final class LobbyConfig {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/** false 로 하면 로비 서버로 아무것도 보내지 않음 */
	public boolean enabled = true;
	/** 로비 사이트 주소. 예) http://192.168.0.5  /  https://example.com  (뒤에 /mod 는 자동으로 붙음) */
	public String serverUrl = "http://localhost";
	/** 사이트의 '모드 연동' 창에서 복사한 연동 키 */
	public String modKey = "";
	/** 위치를 몇 틱마다 확인할지 (20틱 = 1초, 5 = 초당 4번) */
	public int positionIntervalTicks = 5;
	/** 사망/킬 메시지를 보낼지 */
	public boolean sendDeaths = true;
	/** 구역 효과음 구역에 들어가면 화면에 구역 이름을 띄울지 (서버가 알려 줄 때만) */
	public boolean showZoneTitle = true;
	/** true 면 구역 이름의 모양(등장 효과·줄·글꼴·색·크기·위치·시간)을 사이트 어드민이 정한 대로 따름. false 면 기본 모양 + 아래 시간만 씀 */
	public boolean useSiteStyle = true;
	/** 구역 이름이 완전히 보이는 시간(초). 사이트 스타일을 따를 때는 사이트 값이 우선이고, 사이트가 모양을 안 보내거나 위 설정이 false 일 때 이 값을 써요 */
	public double zoneTitleSeconds = 3.0;
	/** 게임 중 화면에 내 역할 · 남은 시간 · 구역까지의 거리 · 사망 안내 · 준비 경고 등을 띄울지 */
	public boolean showGameHud = true;
	/** 화면 표시(HUD) 한 덩어리의 모양: 위치(화면 대비 %) · 크기(%) · 굵기 · 글자색 · 테두리. 게임 안에서 /lobbylink hud edit 로 마우스로 바꿀 수 있어요 */
	public static final class HudItem {
		/** 위치(%) — 덩어리의 기준점. 가로는 화면 왼쪽, 세로는 화면 위쪽에서부터 */
		public double x, y;
		/** 글자 크기(%) 50~250 */
		public int size = 100;
		public boolean bold = false;
		/** 글자색 "#RRGGBB". 비워 두면 항목마다 정해 둔 기본 색(흰색·금색·초록 등)을 씀 */
		public String color = "";
		/** 글자 자체에 붙는 외곽선 (기본 꺼짐) */
		public boolean outline = false;
		/** 외곽선 색 "#RRGGBB" */
		public String outlineColor = "#000000";
		/** 글자 뒤에 까는 네모 박스의 진하기(%) 0~100. 0 이면 박스 없음 */
		public int box = 55;

		public HudItem() {}
		HudItem(double x, double y) { this.x = x; this.y = y; }
		HudItem(double x, double y, int box) { this.x = x; this.y = y; this.box = box; }

		void sanitize(HudItem def) {
			if (!(x >= 0 && x <= 100)) x = def.x;   // NaN 도 기본값으로
			if (!(y >= 0 && y <= 100)) y = def.y;
			if (size < 50) size = 50;
			if (size > 250) size = 250;
			if (box < 0) box = 0;
			if (box > 100) box = 100;
			color = hex(color, "");
			outlineColor = hex(outlineColor, "#000000");
		}

		/** "#RRGGBB" / "RRGGBB" → 정리된 "#RRGGBB", 이상하면 fallback ("" 도 허용) */
		static String hex(String s, String fallback) {
			if (s == null) return fallback;
			String t = s.trim();
			if (t.isEmpty()) return fallback.isEmpty() ? "" : fallback;
			if (t.startsWith("#")) t = t.substring(1);
			if (!t.matches("[0-9a-fA-F]{6}")) return fallback;
			return "#" + t.toUpperCase();
		}

		/** 글자색 (0xRRGGBB). 정하지 않았으면 -1 */
		public int colorRgb() { return color.isEmpty() ? -1 : Integer.parseInt(color.substring(1), 16); }
		public int outlineRgb() { return Integer.parseInt(outlineColor.substring(1), 16); }

		public void copyFrom(HudItem o) { x = o.x; y = o.y; size = o.size; bold = o.bold; color = o.color; outline = o.outline; outlineColor = o.outlineColor; box = o.box; }
	}

	/** 위쪽 가운데 덩어리: 남은 시간 · 역할 · 능력 · 마지막 생존자 알림. 기준점은 덩어리의 가운데 위 */
	public HudItem hudTimer = defTimer();
	/** 왼쪽 구역 거리 목록. 기준점은 덩어리의 왼쪽 위 */
	public HudItem hudZones = defZones();
	/** 리더보드(사이트의 리더보드와 같은 순위표). 기준점은 덩어리의 오른쪽 가운데 (기본: 화면 오른쪽 중앙) */
	public HudItem hudBoard = defBoard();
	/** 킬로그: 킬이 났을 때 잠깐 떴다가 사라짐. 기준점은 덩어리의 오른쪽 위 */
	public HudItem hudKill = defKill();
	/** 미션 카드: 생존자 미션 · 돌발(밈) 미션의 내용. 기준점은 덩어리의 왼쪽 가운데 */
	public HudItem hudMission = defMission();
	/** 리더보드를 보여 줄지 */
	public boolean showBoard = true;
	/** 킬로그를 보여 줄지 */
	public boolean showKillLog = true;
	/** 미션 카드를 보여 줄지 */
	public boolean showMission = true;
	/** 화면 표시 설정의 버전 (옛 설정을 새 기본값으로 한 번 옮기는 데 씀) */
	public int hudVer = 0;

	/** 엔티티가 가까워질 때 심장 소리 + 화면 노이즈를 낼지 (생존자일 때만 · 서버가 거리를 알려 줄 때만) */
	public boolean fearFx = true;
	/** 심장 소리 크기(%) 0~100. 0 이면 소리 없음 */
	public int fearVolume = 70;
	/** 화면 노이즈 세기(%) 0~100. 0 이면 화면 효과 없음 */
	public int fearNoise = 100;
	/** 엔티티일 때 가까운 생존자(16m 안)를 느끼는 낮은 맥박 소리 + 약한 붉은 가장자리 (소리 크기는 fearVolume 을 따름) */
	public boolean entityCue = true;
	/** 게임이 끝났을 때 마크 화면에 결과 · 순위를 보여 줄지 */
	public boolean showEndScreen = true;
	/** 게임 시작(3·2·1·GO) · 종료(5·4·3·2·1·GAME) 카운트다운 큰 숫자 연출을 보여 줄지 */
	public boolean countdownFx = true;
	/** 게임 시작 카운트다운 때 '곧 엔티티가 등장합니다' 문구 + 금색 숫자(20~15초)를 보여 줄지 */
	public boolean comingFx = true;
	/** 그 문구가 뜰 때 화면이 어두워지는 정도(%) 0~100. 낮추면 게임 화면이 더 잘 보여요 */
	public int comingDark = 50;
	/** 다른 사람의 캐릭터 모션('L을 가져가')을 보고 음악을 들을지 (내 모션은 이 설정과 상관없이 나와요) */
	public boolean emoteFx = true;
	/** 모션 음악 크기(%) 0~100 */
	public int emoteVolume = 80;
	/** 내 모션을 시작하면 3인칭 앞모습(true, 춤이 잘 보여요)으로 · 뒷모습(false)으로 바꿈 */
	public boolean emoteFrontCam = true;
	public boolean ghostFx = true;   // 게임 중 죽은 사람(/back 으로 돌아다니는 사람)을 반투명 유령 + [사망] 이름표로 보기
	/** (테스트 빌드) 엔티티를 '스포트라이트 헤드' 괴물 모습으로 그리고, 게임이 시작될 때 변신 연출을 보여 줄지 */
	public boolean entityFx = true;
	/** 괴물 소리(변신 · 발소리 · 주변에서 작게 깔리는 지직 소리) 크기(%) 0~100. 0 이면 소리 없음 */
	public int entityVolume = 100;
	/** 내가 변신하는 순간(변신 연출이 시작될 때) 자동으로 3인칭으로 바꿈 */
	public boolean entityCam = true;
	/** 변신이 끝난 뒤에도 3인칭을 유지할지 (끄면 원래 1인칭이었던 경우 변신이 끝날 때 1인칭으로 돌아와요) */
	public boolean entityCamKeep = false;
	/** 긴급 이벤트 연출(경고 화면 · 전용 타이머 · 가장자리 붉은빛)을 보여 줄지. 결과 문구('생존 성공!' 등)는 이 설정과 상관없이 떠요 */
	public boolean emergencyFx = true;
	/** 긴급 이벤트 경고 화면의 어둡기(%) 0~100. 100 = 사이트처럼 완전히 검게, 낮추면 뒤의 게임 화면이 비쳐요 */
	public int emergencyDark = 100;
	/** 처음 접속했을 때의 안내창을 이미 보여 줬는지 (/lobbylink help 로 다시 볼 수 있어요) */
	public boolean welcomeShown = false;

	/** 사이트 채팅을 마인크래프트 채팅창에도 보여 줄지 */
	public boolean showSiteChat = true;
	/** 사망했을 때 '/back 키'를 누르면 자동으로 보낼 명령어 (맨 앞 / 는 있어도 없어도 돼요) */
	public String deathCommand = "back";

	public static LobbyConfig load(Path file) {
		try {
			if (Files.exists(file)) {
				LobbyConfig c = GSON.fromJson(Files.readString(file, StandardCharsets.UTF_8), LobbyConfig.class);
				if (c != null) {
					boolean migrate = c.hudVer < 3;
					c.sanitize();
					if (migrate) c.save(file);   // 옛 화면 표시 설정을 새 기본값으로 옮겼으면 바로 저장 (다음에 또 옮기지 않게 · 없어진 항목은 파일에서도 사라짐)
					return c;
				}
			}
		} catch (Exception e) {
			LobbyLink.LOGGER.warn("설정 파일을 읽지 못해 기본값을 사용합니다: {}", e.toString());
		}
		LobbyConfig c = new LobbyConfig();
		c.hudVer = 3;
		c.save(file);   // 처음 실행하면 기본 설정 파일을 만들어 둠
		return c;
	}

	public void save(Path file) {
		try {
			Files.createDirectories(file.getParent());
			Files.writeString(file, GSON.toJson(this), StandardCharsets.UTF_8);
		} catch (IOException e) {
			LobbyLink.LOGGER.warn("설정 파일을 저장하지 못했어요: {}", e.toString());
		}
	}

	private void sanitize() {
		if (serverUrl == null) serverUrl = "http://localhost";
		if (modKey == null) modKey = "";
		modKey = modKey.trim();
		if (positionIntervalTicks < 1) positionIntervalTicks = 1;
		if (positionIntervalTicks > 40) positionIntervalTicks = 40;
		if (deathCommand == null) deathCommand = "back";
		deathCommand = deathCommand.replaceAll("[\\p{Cntrl}]+", " ").trim();
		while (deathCommand.startsWith("/")) deathCommand = deathCommand.substring(1).trim();
		if (deathCommand.isEmpty() || deathCommand.length() > 100) deathCommand = "back";
		if (!(zoneTitleSeconds >= 1.0)) zoneTitleSeconds = 1.0;   // NaN 도 1초로
		if (zoneTitleSeconds > 10.0) zoneTitleSeconds = 10.0;
		fearVolume = Math.max(0, Math.min(100, fearVolume));
		fearNoise = Math.max(0, Math.min(100, fearNoise));
		emergencyDark = Math.max(0, Math.min(100, emergencyDark));
		comingDark = Math.max(0, Math.min(100, comingDark));
		emoteVolume = Math.max(0, Math.min(100, emoteVolume));
		entityVolume = Math.max(0, Math.min(100, entityVolume));
		if (hudTimer == null) hudTimer = defTimer();
		if (hudZones == null) hudZones = defZones();
		if (hudBoard == null) hudBoard = defBoard();
		if (hudKill == null) hudKill = defKill();
		if (hudMission == null) hudMission = defMission();
		if (hudVer < 2) {   // 처음 나온 화면 표시 설정(글자 외곽선이 기본 켜짐)에서 → 외곽선은 끄고 네모 박스를 쓰는 기본값으로
			hudTimer.outline = false; hudZones.outline = false; hudBoard.outline = false;
		}
		if (hudVer < 3) {   // 생존자 현황을 없애고 리더보드를 그 자리(오른쪽 중앙)로 · 옛 리더보드 자리(오른쪽 위)에는 킬로그. 옛 기본 위치 그대로면 새 기본 위치로 옮김
			if (hudBoard.x == 99 && hudBoard.y == 9) { hudBoard.x = 99; hudBoard.y = 50; }
		}
		hudVer = 3;
		hudTimer.sanitize(defTimer());
		hudZones.sanitize(defZones());
		hudBoard.sanitize(defBoard());
		hudKill.sanitize(defKill());
		hudMission.sanitize(defMission());
	}

	public static HudItem defTimer() { return new HudItem(50, 5.5, 55); }
	public static HudItem defZones() { return new HudItem(2, 13, 55); }
	public static HudItem defBoard() { return new HudItem(99, 50, 65); }
	public static HudItem defKill() { return new HudItem(99, 9, 55); }
	public static HudItem defMission() { return new HudItem(2, 50, 60); }

	/** http://host:port → ws://host:port/mod  (https → wss). 주소가 잘못되면 null */
	public URI socketUri() {
		try {
			String u = serverUrl.trim();
			if (u.isEmpty()) return null;
			if (!u.contains("://")) u = "http://" + u;
			URI base = URI.create(u);
			String scheme = "https".equalsIgnoreCase(base.getScheme()) || "wss".equalsIgnoreCase(base.getScheme()) ? "wss" : "ws";
			if (base.getHost() == null) return null;
			return new URI(scheme, null, base.getHost(), base.getPort(), "/mod", null, null);
		} catch (Exception e) {
			return null;
		}
	}
}
