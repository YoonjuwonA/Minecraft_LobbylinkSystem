package com.yoon.lobbylink;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 로비 서버가 알려 주는 게임 정보를 마인크래프트 화면에 그림.
 *  · game         : 내 역할 · 남은 시간 · 시작까지 남은 시간 · 사망 안내
 *  · zones        : 게임 중 '구역까지의 거리' (내 좌표와 구역 중심을 모드가 직접 비교 → 부드럽게 갱신)
 *  · role         : 게임 시작 순간 "당신은 ~입니다"
 *  · lastSurvivor : (엔티티에게) 마지막 생존자의 위치 — 서버가 10초마다 보내 줌
 *  · exposed      : (마지막 생존자에게) 내 위치가 노출됐다는 경고
 *  · readyWarn    : 과반이 준비했는데 나만 안 했을 때 — 몇 초 뒤 강제 관전
 *  · chat         : 사이트 채팅을 마인크래프트 채팅창에 (GIF 는 눌러서 열 수 있는 링크로)
 * 모든 값은 네트워크 스레드에서 들어오고 그리기는 게임 스레드에서 읽어서, 필드는 volatile 로 둠.
 */
public final class GameHud {
	private static final int RED = 0xFF5555, GREEN = 0x55FF7F, GOLD = 0xFFD54A, GRAY = 0xB0B0B0, WHITE = 0xFFFFFF;
	private static final long REVEAL_MS = 4200, EXPOSED_MS = 6000, LAST_SURVIVOR_MS = 9500, READY_STALE_MS = 2500;

	private record Zone(String name, String dim, double x, double y, double z) {}
	private record KillEntry(String killer, String victim, long at) {}
	/** 리더보드 한 줄 (사이트 리더보드와 같은 내용) */
	private record Row(int rank, String name, String role, boolean alive, int score, int mult, int kills, boolean me, String title, int titleColor) {}

	private final Supplier<LobbyConfig> config;

	private volatile String status = "";
	private volatile int timeLeft = 0, countdownLeft = 0;
	private volatile long gameAt = 0;
	private volatile String role = "";
	private volatile boolean entity = false, alive = true, spectator = false, emergency = false;
	private volatile List<Zone> zones = List.of();
	private volatile List<KillEntry> kills = List.of();   // 킬로그 (서버가 킬이 날 때마다 보내 줌)
	private static final long KILL_MS = 6500, FLASH_MS = 3500;
	private static final int MISSION_WRAP = 150;
	// 미션 카드 (서버가 그 사람에게만 보내 줌)
	private volatile String msPhase = "", msText = "", memeKind = "", flashText = "";
	private volatile int msReward = 0, msIndex = 0, msTotal = 0, memeLimit = 0, memeIntro = 0, flashRgb = WHITE;
	private volatile long memeAt = 0, flashAt = 0, wrongAt = 0;
	private volatile List<Row> board = List.of();      // 리더보드 (서버가 보내 줌)
	private volatile int boardMore = 0;
	private volatile boolean intro = false;            // 시작 효과음이 나오는 동안 (카운트다운이 아직 안 흐름)

	private volatile long revealAt = 0;
	private volatile String revealRole = "";
	private volatile boolean revealEntity = false;

	/** 전체 생존자 위치 공개 (서버가 1초마다 보냄, 2.5초 넘게 안 오면 숨김) */
	private record Surv(String name, double x, double y, double z, String dim) {}
	private static final long REVEAL_STALE_MS = 2500;
	private static final int REVEAL_MAX_LINES = 8;
	private volatile boolean revOn = false, revFinal = false;
	private volatile int revLeft = 0;
	private volatile long revAt = 0;
	private volatile List<Surv> revList = List.of();

	private volatile long lastSurvAt = 0;
	private volatile String lastSurvName = "", lastSurvDim = "";
	private volatile double lastSurvX, lastSurvY, lastSurvZ;

	private volatile int lives = 0;                 // 화학연구원의 남은 목숨 (0 = 표시 안 함)
	private volatile long lifeLostAt = 0;
	private volatile int entityDist = -1;           // 현장연구원 능력: 가장 가까운 엔티티까지의 거리(m), -1 = 모름
	private volatile long entityDistAt = 0;

	private volatile long exposedAt = 0;
	private volatile int readySec = 0;
	private volatile long readyAt = 0;

	/** 엔티티가 가까워질 때의 심장 소리 + 화면 노이즈 */
	public final FearFx fear;

	/** 긴급 이벤트: 경고 화면 · 전용 타이머 · 결과 문구 */
	public final EmergencyFx emergencyFx;
	/** 엔티티일 때 가까운 생존자를 느끼는 감각 (낮은 맥박 + 약한 붉은 가장자리) */
	public final FearFx prey;
	/** 게임 종료 화면 (결과 · 순위) */
	public final EndScreenFx endFx;
	/** 게임 시작 · 종료 카운트다운 (큰 숫자 · GO · GAME) */
	public final CountdownFx countdownFx;
	/** 시작 카운트다운의 '곧 엔티티가 등장합니다' (타자 문구 + 금색 숫자, 15초까지) */
	public final EntityComingFx comingFx;

	public GameHud(Supplier<LobbyConfig> config) { this.config = config; this.fear = new FearFx(config); this.emergencyFx = new EmergencyFx(config); this.prey = new FearFx(config, true); this.endFx = new EndScreenFx(config); this.countdownFx = new CountdownFx(config); this.comingFx = new EntityComingFx(config); }

	private static volatile String pendingNotice = "";
	/** 월드 밖(메뉴)에서 연결될 때처럼 지금 채팅에 못 띄우는 안내는 월드에 들어온 뒤에 한 번 띄움 */
	public static void sayLater(String text) { pendingNotice = text == null ? "" : text; }

	public boolean isEntity() { return entity; }
	private int noticeWait = 0;

	/** 게임 틱(20Hz)마다 불림: 공포 연출의 세기와 심장 박동을 갱신 (살아 있는 생존자로 게임 중일 때만 켜짐) */
	public void tick(Minecraft mc) {
		fear.tick(mc, status.equals("PLAYING") && alive && !spectator && !entity);
		prey.tick(mc, status.equals("PLAYING") && alive && !spectator && entity);
		if (!pendingNotice.isEmpty() && mc.player != null && ++noticeWait > 60) { String n = pendingNotice; pendingNotice = ""; noticeWait = 0; say(n); }
	}

	public void register() {
		HudElementRegistry.attachElementAfter(VanillaHudElements.TITLE_AND_SUBTITLE,
			Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "game_hud"), this::draw);
	}

	// ------------------------------------------------------------------ 서버 메시지 (네트워크 스레드)

	public void onMessage(JsonObject o) {
		String t = o.has("t") ? o.get("t").getAsString() : "";
		switch (t) {
			case "game" -> {
				status = str(o, "status");
				timeLeft = num(o, "timeLeft");
				countdownLeft = num(o, "countdownLeft");
				role = str(o, "role");
				entity = bool(o, "entity");
				alive = !o.has("alive") || bool(o, "alive");
				spectator = bool(o, "spectator");
				emergency = bool(o, "emergency");
				emergencyFx.onGame(str(o, "emPhase"), num(o, "emLeft"));
				if (!status.equals("ENDED")) endFx.clear();
				intro = bool(o, "intro");
				countdownFx.onGame(status, countdownLeft, timeLeft, emergency, intro);
				comingFx.onGame(status, countdownLeft);
				lives = num(o, "lives");
				gameAt = System.currentTimeMillis();
			}
			case "zones" -> {
				List<Zone> list = new ArrayList<>();
				if (o.has("list") && o.get("list").isJsonArray()) {
					JsonArray arr = o.getAsJsonArray("list");
					for (JsonElement e : arr) {
						if (!e.isJsonObject() || list.size() >= 8) continue;
						JsonObject z = e.getAsJsonObject();
						list.add(new Zone(clean(str(z, "name"), 30), str(z, "dim"), dbl(z, "x"), dbl(z, "y"), dbl(z, "z")));
					}
				}
				zones = list;
			}
			case "board" -> {
				List<Row> list = new ArrayList<>();
				if (o.has("list") && o.get("list").isJsonArray()) {
					for (JsonElement e : o.getAsJsonArray("list")) {
						if (!e.isJsonObject() || list.size() >= 14) continue;
						JsonObject r = e.getAsJsonObject();
						String nm = clean(str(r, "name"), 16);
						if (nm.isEmpty()) continue;
						list.add(new Row(num(r, "rank"), nm, clean(str(r, "role"), 8), bool(r, "alive"), num(r, "score"), Math.max(1, num(r, "mult")), num(r, "kills"),
							bool(r, "me"), clean(str(r, "title"), 20), num(r, "titleColor") & 0xFFFFFF));
					}
				}
				boardMore = Math.max(0, num(o, "more"));
				board = list;
			}
			case "kill" -> {
				String kl = clean(str(o, "killer"), 16), vc = clean(str(o, "victim"), 16);
				if (!vc.isEmpty()) {
					List<KillEntry> l = new ArrayList<>(kills);
					l.add(new KillEntry(kl, vc, System.currentTimeMillis()));
					while (l.size() > 6) l.remove(0);
					kills = l;
				}
			}
			case "mission" -> {
				msPhase = str(o, "phase"); msText = clean(str(o, "text"), 120); msReward = num(o, "reward"); msIndex = num(o, "index"); msTotal = num(o, "total");
				memeKind = ""; wrongAt = 0;
			}
			case "missionClear" -> msPhase = "";
			case "missionResult" -> {
				if (bool(o, "ok")) { msPhase = ""; flash("미션 성공!  +" + num(num(o, "reward")) + "점", GREEN); }
				else wrongAt = System.currentTimeMillis();
			}
			case "meme" -> { memeKind = str(o, "kind"); memeLimit = num(o, "limit"); memeIntro = num(o, "intro"); memeAt = System.currentTimeMillis(); msPhase = ""; }
			case "memeClear" -> memeKind = "";
			case "memeResult" -> {
				memeKind = "";
				int d = num(o, "delta");
				if (bool(o, "ok")) flash("성공!" + (d > 0 ? "  +" + num(d) + "점" : ""), GREEN);
				else flash("실패" + (d < 0 ? "  -" + num(-d) + "점" : ""), RED);
			}			case "role" -> {
				revealRole = str(o, "role");
				revealEntity = bool(o, "entity");
				revealAt = System.currentTimeMillis();
			}
			case "lastSurvivor" -> {
				lastSurvName = clean(str(o, "name"), 16);
				lastSurvDim = str(o, "dim");
				lastSurvX = dbl(o, "x"); lastSurvY = dbl(o, "y"); lastSurvZ = dbl(o, "z");
				lastSurvAt = System.currentTimeMillis();
			}
			case "survivors" -> {
				revOn = bool(o, "on");
				revFinal = bool(o, "final");
				revLeft = num(o, "left");
				revAt = System.currentTimeMillis();
				List<Surv> l = new ArrayList<>();
				if (revOn && o.has("list") && o.get("list").isJsonArray()) {
					for (JsonElement el : o.getAsJsonArray("list")) {
						if (!el.isJsonObject() || l.size() >= 32) continue;
						JsonObject s = el.getAsJsonObject();
						l.add(new Surv(clean(str(s, "name"), 16), dbl(s, "x"), dbl(s, "y"), dbl(s, "z"), str(s, "dim")));
					}
				}
				revList = l;
			}
			case "exposed" -> exposedAt = System.currentTimeMillis();
			case "entityDist" -> { entityDist = o.has("dist") && o.get("dist").isJsonPrimitive() ? num(o, "dist") : -1; entityDistAt = System.currentTimeMillis(); }
			case "heartbeat" -> fear.onMessage(o);
			case "prey" -> prey.onMessage(o);
			case "gameEnd" -> { endFx.onMessage(o); countdownFx.onEnd(str(o, "winner")); }
			case "emergencyEnd" -> emergencyFx.onEnd(str(o, "reason"), entity);
			case "lifeLost" -> { lives = num(o, "lives"); lifeLostAt = System.currentTimeMillis(); }
			case "readyWarn" -> { readySec = num(o, "sec"); readyAt = System.currentTimeMillis(); }
			case "chat" -> onChat(o);
			case "notice" -> say(clean(str(o, "text"), 120));
			case "emote" -> Emotes.onMessage(o);
				case "ghosts" -> Ghosts.onMessage(o);
			case "entities" -> MonsterFx.onMessage(o);
			case "offline" -> { reset(); Ghosts.clear(); Minecraft.getInstance().execute(() -> { Emotes.stopAll(); MonsterFx.clear(); }); }
			default -> { }
		}
	}

	private void reset() {
		status = ""; role = ""; zones = List.of(); kills = List.of(); msPhase = ""; memeKind = ""; flashAt = 0; board = List.of(); boardMore = 0; intro = false; revealAt = 0; lastSurvAt = 0; revOn = false; revList = List.of(); exposedAt = 0; readySec = 0;
		alive = true; spectator = false; entity = false; emergency = false; lives = 0; lifeLostAt = 0; entityDist = -1; entityDistAt = 0;
		fear.reset();
		emergencyFx.reset();
		prey.reset();
		endFx.clear();
		countdownFx.reset();
		comingFx.reset();
	}

	/** 역할별 능력 한 줄 설명 (역할 공개 화면에 같이 보여 줌) */
	private static String ability(String role) {
		return switch (role) {
			case "현장연구원" -> "능력: 가장 가까운 엔티티까지의 거리가 화면에 표시돼요";
			case "화학연구원" -> "능력: 목숨이 두 개예요";
			default -> "";
		};
	}

	/** 내 채팅창에만 "[로비] …" 한 줄 (서버로 전송되지 않음) */
	public static void say(String text) {
		if (text == null || text.isBlank()) return;
		Minecraft mc = Minecraft.getInstance();
		MutableComponent msg = Component.literal("[로비] ").withStyle(Style.EMPTY.withColor(0x7FB8FF)).append(Component.literal(text).withStyle(Style.EMPTY.withColor(WHITE)));
		mc.execute(() -> { LocalPlayer p = mc.player; if (p != null) p.sendSystemMessage(msg); });
	}

	/** 사이트 채팅 → 마인크래프트 채팅창 (게임 스레드에서 추가) */
	private void onChat(JsonObject o) {
		if (!config.get().showSiteChat) return;
		String name = clean(str(o, "name"), 16), text = clean(str(o, "text"), 200), gif = "";
		if (o.has("gif") && o.get("gif").isJsonObject()) gif = str(o.getAsJsonObject("gif"), "url");
		if (name.isEmpty() || (text.isEmpty() && gif.isEmpty())) return;
		MutableComponent line = Component.literal("[사이트] ").withStyle(Style.EMPTY.withColor(0x7FB8FF));
		if (bool(o, "dead")) line.append(Component.literal("[사망] ").withStyle(Style.EMPTY.withColor(GRAY)));
		else if (bool(o, "spec")) line.append(Component.literal("[관전] ").withStyle(Style.EMPTY.withColor(GRAY)));
		line.append(Component.literal(name).withStyle(Style.EMPTY.withColor(GOLD)));
		line.append(Component.literal(": ").withStyle(Style.EMPTY.withColor(GRAY)));
		if (!text.isEmpty()) line.append(Component.literal(text).withStyle(Style.EMPTY.withColor(WHITE)));
		if (!gif.isEmpty()) {
			try {
				URI u = URI.create(gif);
				if ("https".equalsIgnoreCase(u.getScheme())) {   // GIF 는 마인크래프트 채팅에 그림으로 못 띄워서, 눌러서 브라우저로 여는 링크로
					line.append(Component.literal(text.isEmpty() ? "[GIF 보기]" : " [GIF 보기]").withStyle(Style.EMPTY.withColor(0x55FFFF).withUnderlined(true)
						.withClickEvent(new ClickEvent.OpenUrl(u))
						.withHoverEvent(new HoverEvent.ShowText(Component.literal("눌러서 브라우저로 GIF 열기")))));
				}
			} catch (Exception ignored) { }
		}
		Minecraft mc = Minecraft.getInstance();
		final MutableComponent msg = line;
		mc.execute(() -> { LocalPlayer p = mc.player; if (p != null) p.sendSystemMessage(msg); });
	}

	// ------------------------------------------------------------------ 그리기 (게임 스레드)

	private void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer me = mc.player;
		if (me == null || mc.level == null) return;
		MonsterFx.drawFlash(g, g.guiWidth(), g.guiHeight());   // 내가 변신하는 순간의 하얀 섬광 (다른 표시 아래에 깔림)
		if (fear.visible()) fear.draw(g, g.guiWidth(), g.guiHeight());
		if (prey.visible()) prey.draw(g, g.guiWidth(), g.guiHeight());   // 공포 노이즈는 다른 글자보다 먼저 (글자는 선명하게 위에 남음) · 게임 화면 표시를 꺼도 따로 켜져 있음
		{   // 긴급 이벤트 연출 (경고 화면 · 전용 타이머 · 결과 문구) — 다른 표시를 꺼 둬도 따로 나옴. 경고 화면이 떠 있는 동안은 나머지 표시를 가림
			int gw = g.guiWidth(), gh = g.guiHeight();
			int[] tb = config.get().showGameHud && !HudEditScreen.active ? bounds(Kind.TIMER, false, gw, gh) : null;
			emergencyFx.draw(g, mc.font, gw, gh, entity, tb);
			if (emergencyFx.introShowing()) return;
			endFx.draw(g, mc.font, gw, gh);
			comingFx.draw(g, mc.font, gw, gh);   // 곧 엔티티가 등장합니다 (시작 카운트다운 20~15초)
			countdownFx.draw(g, mc.font, gw, gh);   // 시작 3·2·1·GO, 종료 5·4·3·2·1·GAME (종료 화면 위에도 보이게 마지막에)
		}
		if (!config.get().showGameHud) return;
		Font font = mc.font;
		int w = g.guiWidth(), h = g.guiHeight();
		long now = System.currentTimeMillis();
		String st = status;
		boolean playing = st.equals("PLAYING");

		// ---- 위쪽 가운데(남은 시간 · 역할 · 능력 · 마지막 생존자 알림) · 왼쪽 구역 거리 · 오른쪽 생존자 현황
		//      위치 · 크기 · 굵기 · 색 · 테두리는 /lobbylink hud edit 으로 조정. 조정 화면이 열려 있으면 그 화면이 견본으로 대신 그려 줘요
		if (!HudEditScreen.active) {
			drawKind(Kind.TIMER, g, false);
			drawKind(Kind.ZONES, g, false);
			drawKind(Kind.KILL, g, false);
			drawKind(Kind.MISSION, g, false);
			drawKind(Kind.BOARD, g, false);
		}

		// ---- 목숨을 하나 잃었을 때 (화학연구원): 쿵 하고 커졌다가 제자리로
		long lel = now - lifeLostAt;
		if (lifeLostAt > 0 && lel >= 0 && lel < 3000) {
			float a = lel > 2200 ? (3000 - lel) / 800f : Math.min(1f, lel / 180f);
			int alpha = Math.max(4, Math.min(255, Math.round(a * 255)));
			float pop = 1f + 0.4f * (1f - easeOut(clamp01(lel / 320f)));
			int ly = Math.round(h * 0.45f);
			centeredA(g, font, "목숨을 하나 잃었어요!", w / 2, ly - Math.round(font.lineHeight * 2.2f * (pop - 1f) / 2), RED, alpha, 2.2f * pop);
			float a2 = lel > 2200 ? a : clamp01((lel - 200) / 300f);
			centeredA(g, font, "남은 목숨: " + lives, w / 2, ly + font.lineHeight * 3, WHITE, Math.max(4, Math.round(a2 * 255)), 1.3f);
		}

		// ---- 사망 안내: 아래에서 살짝 떠오르며 한 줄씩 나타남
		if (playing && !alive && !spectator) {
			if (deadSince == 0) deadSince = now;
			long dl = now - deadSince;
			int by = Math.round(h * 0.58f);
			float p1 = easeOut(clamp01(dl / 450f));
			centeredA(g, font, "사망했습니다", w / 2, by + Math.round((1f - p1) * 10), RED, alphaOf(p1), 2f);
		} else deadSince = 0;

		// ---- 준비 경고: 숫자가 커진 채로 나타나 제자리로
		if (readySec > 0 && now - readyAt < READY_STALE_MS) {
			if (readyShownSince == 0 || now - readyAt > 1800) readyShownSince = now;
			long rl = now - readyShownSince;
			boolean blink = ((now / 400) & 1) == 0;
			int cy = Math.round(h * 0.30f);
			float p1 = easeOut(clamp01(rl / 400f)), pop = 1f + 0.35f * (1f - p1);
			centeredA(g, font, readySec + "초", w / 2, cy - Math.round(font.lineHeight * 2.4f * (pop - 1f) / 2), blink ? RED : 0xFFB0B0, alphaOf(p1), 2.4f * pop);
			float p2 = easeOut(clamp01((rl - 120) / 400f));
			centeredA(g, font, readySec + "초 안에 준비를 하지 않을 시 강제로 관전으로 전환됩니다.", w / 2, cy + font.lineHeight * 3 + 4 + Math.round((1f - p2) * 8), WHITE, alphaOf(p2), 1.1f);
			float p3 = easeOut(clamp01((rl - 240) / 400f));
			centeredA(g, font, "(사이트에서 '준비 완료'를 눌러 주세요)", w / 2, cy + font.lineHeight * 3 + 4 + font.lineHeight + 4 + Math.round((1f - p3) * 8), GRAY, alphaOf(p3), 0.9f);
		} else readyShownSince = 0;

		// ---- 역할 공개: 당신은 ~입니다 (게임이 시작되는 순간) — 줄마다 차례로 나타나고, 큰 글씨는 커진 채 시작해 제자리로
		long el = now - revealAt;
		if (revealAt > 0 && el >= 0 && el < REVEAL_MS) {
			float out = el > REVEAL_MS - 700 ? (REVEAL_MS - el) / 700f : 1f;   // 끝에서 서서히 사라짐
			int col = revealEntity ? RED : GREEN;
			String big = (revealEntity ? "엔티티" : "민간인");
			int cy = Math.round(h * 0.38f);
			float p1 = easeOut(clamp01(el / 380f));
			centeredA(g, font, "당신은", w / 2, cy + Math.round((1f - p1) * 8), WHITE, alphaOf(p1 * out), 1.6f);
			float p2 = easeOut(clamp01((el - 250) / 480f)), pop = 1f + 0.45f * (1f - p2);
			int by = cy + font.lineHeight * 2 + 4;
			centeredA(g, font, big + "입니다.", w / 2, by - Math.round(font.lineHeight * 3.2f * (pop - 1f) / 2), col, alphaOf(p2 * out), 3.2f * pop);
			if (!revealEntity && !revealRole.isEmpty() && !revealRole.equals("민간인")) {   // 화학연구원 · 현장연구원 같은 세부 역할
				int sy = cy + font.lineHeight * 2 + 4 + Math.round(font.lineHeight * 3.2f) + 6;
				float p3 = easeOut(clamp01((el - 700) / 420f));
				centeredA(g, font, "(" + revealRole + ")", w / 2, sy + Math.round((1f - p3) * 8), GOLD, alphaOf(p3 * out), 1.3f);
				String ab = ability(revealRole);
				float p4 = easeOut(clamp01((el - 900) / 420f));
				if (!ab.isEmpty()) centeredA(g, font, ab, w / 2, sy + Math.round(font.lineHeight * 1.3f) + 4 + Math.round((1f - p4) * 8), WHITE, alphaOf(p4 * out), 1f);
			}
		}
	}

	// ------------------------------------------------------------------ 등장 애니메이션 도우미

	private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }
	/** 빠르게 시작해서 부드럽게 멈춤 (cubic ease-out) */
	private static float easeOut(float p) { float q = 1f - clamp01(p); return 1f - q * q * q; }
	/** 0~1 → 알파(4~255). 알파가 너무 작으면 마인크래프트가 불투명으로 그려서 최소 4 */
	private static int alphaOf(float a) { return Math.max(4, Math.min(255, Math.round(clamp01(a) * 255))); }

	/** 지금 그리는 글자 · 박스에 곱해 줄 알파(4~255). 등장 애니메이션 동안만 255 보다 작아요 (그리기는 게임 스레드 하나라 전역으로 둬도 안전) */
	private static int ALPHA = 255;
	private static int fa(int argb) { return ((((argb >>> 24) * ALPHA) / 255) << 24) | (argb & 0xFFFFFF); }

	private final long[] shownSince = new long[Kind.values().length], lastSeen = new long[Kind.values().length];
	private long deadSince = 0, readyShownSince = 0;
	private static final long ENTER_MS = 520, LINE_STEP_MS = 70, LINE_MS = 380;

	/** 덩어리가 (다시) 나타난 지 몇 ms 됐는지. 몇 프레임 안 그려졌다가 다시 보이면 새로 나타난 것으로 침. preview 면 애니메이션 없음 */
	private long enteredFor(Kind k, boolean preview) {
		if (preview) return 100_000;
		long now = System.currentTimeMillis();
		int i = k.ordinal();
		if (shownSince[i] == 0 || now - lastSeen[i] > 250) shownSince[i] = now;
		lastSeen[i] = now;
		return now - shownSince[i];
	}

	/** 덩어리가 들어오는 방향으로 밀려 있는 거리(px): 타이머는 위에서, 구역 거리는 왼쪽에서, 오른쪽 덩어리들은 오른쪽에서 */
	private static float[] slideFrom(Kind k, float e) {
		float r = 1f - e;
		return switch (k) { case TIMER -> new float[] { 0, -14 * r }; case ZONES, MISSION -> new float[] { -20 * r, 0 }; case BOARD -> new float[] { 24 * r, 0 }; case KILL -> new float[] { 0, 0 }; };
	}

	// ------------------------------------------------------------------ 덩어리(블록) 그리기: 위치 · 크기 · 굵기 · 색 · 글자 외곽선 · 뒤의 네모 박스

	/** 화면에 따로따로 놓을 수 있는 덩어리 네 개 */
	public enum Kind { TIMER, ZONES, BOARD, KILL, MISSION }

	/** 한 줄: 글자 · 기본 색 · 크기 배율 · (fixed) 경고처럼 사용자가 정한 색으로 바꾸지 않는 줄 · (strike) 취소선 */
	private record Line(String text, int rgb, float scale, boolean fixed, boolean strike, Component rich, long born) {
		Line(String text, int rgb, float scale) { this(text, rgb, scale, false, false, null, 0); }
		Line(String text, int rgb, float scale, boolean fixed, boolean strike) { this(text, rgb, scale, fixed, strike, null, 0); }
	}

	private static final int LINE_GAP = 3;
	private static final int BOX_RGB = 0x0E0E14;

	public LobbyConfig.HudItem item(Kind k) {
		LobbyConfig c = config.get();
		return switch (k) { case TIMER -> c.hudTimer; case ZONES -> c.hudZones; case BOARD -> c.hudBoard; case KILL -> c.hudKill; case MISSION -> c.hudMission; };
	}

	/** 덩어리마다 가로 정렬 (0 = 가운데, -1 = 왼쪽, 1 = 오른쪽) 과 세로 기준(true 면 기준점이 덩어리의 세로 가운데) */
	private static int halign(Kind k) { return switch (k) { case TIMER -> 0; case ZONES, MISSION -> -1; case BOARD, KILL -> 1; }; }
	private static boolean vcenter(Kind k) { return k == Kind.BOARD || k == Kind.MISSION; }

	/** 박스가 글자 둘레로 더 차지하는 여백 (크기에 비례) */
	private static float padOf(LobbyConfig.HudItem it) { return 4f * it.size / 100f; }

	/** 내용(너비 bw × 높이 bh)을 기준점에 맞춰 놓았을 때의 왼쪽 위 {x, y}. 박스 여백까지 화면 안에 들어오게 */
	private float[] place(Kind k, float bw, float bh, int sw, int sh) {
		LobbyConfig.HudItem it = item(k);
		float pad = padOf(it);
		float ax = sw * (float) it.x / 100f, ay = sh * (float) it.y / 100f;
		int al = halign(k);
		float x = al == 0 ? ax - bw / 2 : al < 0 ? ax : ax - bw;
		float y = vcenter(k) ? ay - bh / 2 : ay;
		x = Math.max(pad, Math.min(Math.max(pad, sw - bw - pad), x));   // 화면 밖으로 못 나가게
		y = Math.max(pad, Math.min(Math.max(pad, sh - bh - pad), y));
		return new float[] { x, y };
	}

	/** 글자 뒤의 네모 박스 (진하기 = it.box %). 0 이면 안 그림. 아주 옅은 테두리선이 같이 있어서 가장자리가 또렷해요 */
	private static void drawBox(GuiGraphicsExtractor g, float x, float y, float w, float h, LobbyConfig.HudItem it) {
		if (it.box <= 0) return;
		int a = Math.round(255 * it.box / 100f), ba = Math.round(a * 0.35f);
		int x0 = Math.round(x), y0 = Math.round(y), x1 = Math.round(x + w), y1 = Math.round(y + h);
		g.fill(x0, y0, x1, y1, fa((a << 24) | BOX_RGB));
		g.outline(x0, y0, x1 - x0, y1 - y0, fa((ba << 24) | 0xFFFFFF));
	}

	private record Layout(float x, float y, float w, float h, float mul, float pad, float[] lw, Component[] comps) {}

	private Layout layout(Kind k, List<Line> lines, int sw, int sh) {
		LobbyConfig.HudItem it = item(k);
		Font font = Minecraft.getInstance().font;
		float mul = it.size / 100f, bw = 0, bh = 0;
		float[] lw = new float[lines.size()];
		Component[] comps = new Component[lines.size()];
		for (int i = 0; i < lines.size(); i++) {
			Line ln = lines.get(i);
			Style st = Style.EMPTY;
			if (it.bold) st = st.withBold(true);
			if (ln.strike()) st = st.withStrikethrough(true);
			comps[i] = ln.rich() != null ? Component.literal("").withStyle(st).append(ln.rich()) : Component.literal(ln.text()).withStyle(st);
			lw[i] = font.width(comps[i]) * ln.scale() * mul;
			bw = Math.max(bw, lw[i]);
			bh += font.lineHeight * ln.scale() * mul + (i > 0 ? LINE_GAP * mul : 0);
		}
		float[] p = place(k, bw, bh, sw, sh);
		return new Layout(p[0], p[1], bw, bh, mul, padOf(it), lw, comps);
	}

	/** 덩어리(박스 여백 포함)의 화면상 네모 {x, y, 너비, 높이} — 조정 화면이 클릭·드래그를 맞추는 데 씀. 보여 줄 게 없으면 null */
	public int[] bounds(Kind k, boolean preview, int sw, int sh) {
		if (k == Kind.BOARD) {
			BoardDims d = boardDims(preview);
			if (d == null) return null;
			float mul = item(k).size / 100f, pad = padOf(item(k));
			float[] p = place(k, d.w() * mul, d.h() * mul, sw, sh);
			return new int[] { Math.round(p[0] - pad), Math.round(p[1] - pad), Math.round(d.w() * mul + 2 * pad), Math.round(d.h() * mul + 2 * pad) };
		}
		List<Line> lines = lines(k, preview);
		if (lines.isEmpty()) return null;
		Layout l = layout(k, lines, sw, sh);
		return new int[] { Math.round(l.x() - l.pad()), Math.round(l.y() - l.pad()), Math.round(l.w() + 2 * l.pad()), Math.round(l.h() + 2 * l.pad()) };
	}

	/** preview 가 true 면 지금 게임 상태와 상관없이 견본 내용으로 그림 (조정 화면용) */
	public void drawKind(Kind k, GuiGraphicsExtractor g, boolean preview) {
		if (!preview && !config.get().showGameHud) return;
		if (k == Kind.BOARD) { drawBoard(g, preview); return; }
		List<Line> lines = lines(k, preview);
		if (lines.isEmpty()) return;
		Minecraft mc = Minecraft.getInstance();
		Font font = mc.font;
		LobbyConfig.HudItem it = item(k);
		Layout l = layout(k, lines, g.guiWidth(), g.guiHeight());
		long now = System.currentTimeMillis();
		// 등장 애니메이션: 박스가 들어오는 방향에서 미끄러져 들어오며 나타나고, 그 위의 줄들은 위에서부터 차례로 나타나요.
		// 킬로그는 줄(킬)마다 따로: 오른쪽에서 밀려 들어왔다가 시간이 지나면 서서히 사라지고, 박스는 가장 진한 줄을 따라가요.
		boolean perLine = k == Kind.KILL;
		long ent = perLine ? 100_000 : enteredFor(k, preview);
		float blockA = easeOut(clamp01(ent / (float) ENTER_MS));
		if (perLine) { blockA = 0; for (Line ln : lines) blockA = Math.max(blockA, killAlpha(ln, now)); }
		float[] sl = slideFrom(k, easeOut(clamp01(ent / (float) ENTER_MS)));
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(Math.round(sl[0]), Math.round(sl[1]));
		try {
			ALPHA = alphaOf(blockA);
			drawBox(g, l.x() - l.pad(), l.y() - l.pad(), l.w() + 2 * l.pad(), l.h() + 2 * l.pad(), it);
			int custom = it.colorRgb(), al = halign(k);
			float cy = l.y();
			for (int i = 0; i < lines.size(); i++) {
				Line ln = lines.get(i);
				float s = ln.scale() * l.mul();
				float lx = al == 0 ? l.x() + (l.w() - l.lw()[i]) / 2 : al < 0 ? l.x() : l.x() + l.w() - l.lw()[i];
				int rgb = !ln.fixed() && custom >= 0 ? custom : ln.rgb();
				float xs = 0;
				if (perLine) {
					ALPHA = alphaOf(killAlpha(ln, now));
					if (ln.born() > 0) xs = (1f - easeOut(clamp01((now - ln.born()) / 380f))) * 28f;
				} else ALPHA = alphaOf(blockA * easeOut(clamp01((ent - i * LINE_STEP_MS) / (float) LINE_MS)));
				pose.pushMatrix();
				pose.translate(Math.round(lx + xs), Math.round(cy));
				pose.scale(s, s);
				textAt(g, font, l.comps()[i], 0, 0, rgb, it);
				pose.popMatrix();
				cy += font.lineHeight * s + LINE_GAP * l.mul();
			}
		} finally {
			ALPHA = 255;
			pose.popMatrix();
		}
	}

	/** 킬 한 줄의 보이는 정도 (0~1): 나타날 때 빠르게 켜지고, 끝날 무렵 서서히 사라짐. born 이 0 이면(조정 화면 견본) 항상 1 */
	private static float killAlpha(Line ln, long now) {
		if (ln.born() <= 0) return 1f;
		long age = now - ln.born();
		return easeOut(clamp01(age / 380f)) * clamp01((KILL_MS - age) / 800f);
	}

	/** 글자 하나 그리기. 외곽선이 켜져 있으면 둘레 8방향으로 외곽선 색을 먼저 깔고 그 위에 글자, 꺼져 있으면 보통의 그림자 글자 */
	private static void textAt(GuiGraphicsExtractor g, Font font, Component c, int x, int y, int rgb, LobbyConfig.HudItem it) {
		int col = fa(0xFF000000 | (rgb & 0xFFFFFF));
		if ((col >>> 24) < 4) return;   // 거의 안 보이는 알파는 그리지 않음 (마인크래프트가 불투명으로 그려 버려서)
		if (!it.outline) { g.text(font, c, x, y, col, true); return; }
		int oc = fa(0xFF000000 | it.outlineRgb());
		for (int dx = -1; dx <= 1; dx++)
			for (int dy = -1; dy <= 1; dy++)
				if (dx != 0 || dy != 0) g.text(font, c, x + dx, y + dy, oc, false);
		g.text(font, c, x, y, col, false);
	}

	private List<Line> lines(Kind k, boolean preview) {
		return switch (k) { case TIMER -> timerLines(preview); case ZONES -> zoneLines(preview); case KILL -> killLines(preview); case MISSION -> missionLines(preview); case BOARD -> List.of(); };
	}

	// ------------------------------------------------------------------ 킬로그 · 미션 카드

	/** 킬로그: 킬이 났을 때 "엔티티 → 피해자" 한 줄 (잡은 사람이 없으면 "피해자  사망") */
	private List<Line> killLines(boolean preview) {
		List<Line> out = new ArrayList<>();
		if (preview) {
			out.add(killLine("Herobrine", "Steve", 0));
			out.add(killLine("", "Notch", 0));
			return out;
		}
		if (!config.get().showKillLog || !(status.equals("PLAYING") || status.equals("ENDED"))) return out;
		long now = System.currentTimeMillis();
		for (KillEntry e : kills) if (now - e.at() < KILL_MS) out.add(killLine(e.killer(), e.victim(), e.at()));
		return out;
	}

	private static Line killLine(String killer, String victim, long born) {
		MutableComponent c = Component.literal("");
		if (killer.isEmpty()) {
			c.append(Component.literal(victim).withStyle(Style.EMPTY.withColor(WHITE)));
			c.append(Component.literal("  사망").withStyle(Style.EMPTY.withColor(GRAY)));
		} else {
			c.append(Component.literal(killer).withStyle(Style.EMPTY.withColor(RED)));
			c.append(Component.literal("  →  ").withStyle(Style.EMPTY.withColor(GRAY)));
			c.append(Component.literal(victim).withStyle(Style.EMPTY.withColor(WHITE)));
		}
		return new Line("", WHITE, 1f, true, false, c, born);
	}

	/** 글자를 maxPx(크기 배율 1 기준 픽셀) 안에 들어가게 띄어쓰기 단위로 줄바꿈 */
	private static List<String> wrap(String s, int maxPx, float scale) {
		Font f = Minecraft.getInstance().font;
		List<String> out = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		for (String word : s.split(" ")) {
			String cand = cur.length() == 0 ? word : cur + " " + word;
			if (cur.length() > 0 && f.width(cand) * scale > maxPx) { out.add(cur.toString()); cur = new StringBuilder(word); }
			else { cur = new StringBuilder(cand); }
		}
		if (cur.length() > 0) out.add(cur.toString());
		return out;
	}

	private static String num(int n) { return String.format(java.util.Locale.ROOT, "%,d", n); }

	private void flash(String text, int rgb) { flashText = text; flashRgb = rgb; flashAt = System.currentTimeMillis(); }

	/** 왼쪽 가운데 미션 카드: 생존자 미션(수락 대기 / 진행 중) · 돌발(밈) 미션 · 끝난 직후의 결과 한 줄 */
	private List<Line> missionLines(boolean preview) {
		List<Line> out = new ArrayList<>();
		if (preview) {
			out.add(new Line("미션 1/3", GOLD, 1.1f));
			for (String s : wrap("도서관에서 red 표지판 2번의 코드를 찾아라", MISSION_WRAP, 0.95f)) out.add(new Line(s, WHITE, 0.95f));
			out.add(new Line("보상 +1,200점", GREEN, 0.95f));
			out.add(new Line("진행 중 · 코드를 사이트에 입력하세요", GRAY, 0.85f, true, false));
			return out;
		}
		if (!config.get().showMission || !status.equals("PLAYING")) return out;
		long now = System.currentTimeMillis();
		if (!msPhase.isEmpty()) {
			out.add(new Line("미션 " + msIndex + "/" + msTotal, GOLD, 1.1f));
			for (String s : wrap(msText, MISSION_WRAP, 0.95f)) out.add(new Line(s, WHITE, 0.95f));
			out.add(new Line("보상 +" + num(msReward) + "점", GREEN, 0.95f));
			out.add(msPhase.equals("active") ? new Line("진행 중 · 코드를 사이트에 입력하세요", GOLD, 0.85f, true, false)
				: new Line("사이트에서 수락 / 거절을 눌러 주세요", GRAY, 0.85f, true, false));
			if (now - wrongAt < 2500) out.add(new Line("코드가 맞지 않아요. 다시 확인해 보세요", RED, 0.85f, true, false));
		} else if (!memeKind.isEmpty()) {
			out.add(new Line("돌발 미션", 0xFF8AD8, 1.1f));
			switch (memeKind) {
				case "hamster" -> { out.add(new Line("우는 햄스터가 나타났어요!", WHITE, 0.95f)); out.add(new Line("사이트에서 10번 눌러 달래 주세요", GRAY, 0.85f, true, false)); }
				case "faker" -> { out.add(new Line("Faker에게서 전화가 왔어요!", WHITE, 0.95f)); out.add(new Line("사이트에서 전화를 받으세요", GRAY, 0.85f, true, false)); }
				case "cat" -> { out.add(new Line("박수치는 고양이가 나타났어요!", WHITE, 0.95f)); out.add(new Line("멈춘 뒤 고양이와 위아래로 악수하세요", GRAY, 0.85f, true, false)); }
				default -> out.add(new Line("사이트를 확인해 주세요", GRAY, 0.85f, true, false));
			}
			if (memeKind.equals("faker") || memeKind.equals("cat")) {
				int rem = Math.max(0, (int) Math.ceil(memeIntro + memeLimit - (now - memeAt) / 1000.0));
				out.add(new Line("남은 시간  " + rem + "초", rem <= 3 ? RED : GOLD, 0.95f, true, false));
			}
		}
		if (out.isEmpty() && flashAt > 0 && now - flashAt < FLASH_MS) out.add(new Line(flashText, flashRgb, 1.15f, true, false));
		return out;
	}

	// ------------------------------------------------------------------ 리더보드 (사이트의 리더보드와 같은 내용: 순위 · 칭호 · 이름 · 역할 · ×배수/킬 · 점수)

	private static final float B_GAP = 5f;
	private static final List<Row> PREVIEW_ROWS = List.of(
		new Row(1, "Steve", "민간인", true, 1250, 3, 0, true, "새내기 생존자", 0x9FE3B1),
		new Row(2, "Alex", "현장연구원", true, 980, 2, 0, false, "", 0),
		new Row(3, "Herobrine", "엔티티", true, 600, 1, 2, false, "", 0),
		new Row(4, "Notch", "민간인", false, 300, 1, 0, false, "", 0));

	/** 리더보드의 크기 정보 (크기 배율 100% 일 때의 값) */
	private record BoardDims(List<Row> rows, int more, float w, float h, float rankW, float nameCol, float multCol, float scoreCol, float headH, float rowH) {}

	private static Component bc(String s, boolean bold) { return Component.literal(s).withStyle(bold ? Style.EMPTY.withBold(true) : Style.EMPTY); }
	private static String multText(Row r) { return r.role().equals("엔티티") ? r.kills() + "킬" : "×" + r.mult(); }
	private static String scoreText(Row r) { return String.format(java.util.Locale.ROOT, "%,d", r.score()); }

	private BoardDims boardDims(boolean preview) {
		List<Row> rows = preview ? PREVIEW_ROWS : board;
		int more = preview ? 0 : boardMore;
		if (rows.isEmpty()) return null;
		if (!preview && (!config.get().showBoard || !status.equals("PLAYING"))) return null;
		Font f = Minecraft.getInstance().font;
		boolean bold = item(Kind.BOARD).bold;
		float rankW = f.width("00"), nameCol = 0, multCol = 0, scoreCol = 0;
		for (Row r : rows) {
			float tw = r.title().isEmpty() ? 0 : f.width(r.title()) * 0.75f + 3;
			float nw = tw + f.width(bc(r.name(), bold)) + (r.role().isEmpty() ? 0 : 4 + f.width(r.role()) * 0.75f);
			nameCol = Math.max(nameCol, nw);
			multCol = Math.max(multCol, f.width(multText(r)));
			scoreCol = Math.max(scoreCol, f.width(bc(scoreText(r), bold)));
		}
		float w = rankW + B_GAP + nameCol + B_GAP + multCol + B_GAP + scoreCol;
		w = Math.max(w, f.width(bc("리더보드", bold)) * 1.1f + 10 + f.width("생존 시간 ×배수") * 0.75f);
		float rowH = f.lineHeight + 3, headH = f.lineHeight * 1.1f + 5;
		return new BoardDims(rows, more, w, headH + rows.size() * rowH + (more > 0 ? rowH : 0), rankW, nameCol, multCol, scoreCol, headH, rowH);
	}

	/** 글자를 scale 배로 (x, y) 에 그림. right 가 true 면 x 가 글자의 오른쪽 끝 */
	private static void sub(GuiGraphicsExtractor g, Font f, Component c, float x, float y, float scale, boolean right, int rgb, LobbyConfig.HudItem it) {
		float wpx = f.width(c) * scale;
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(Math.round(right ? x - wpx : x), Math.round(y));
		pose.scale(scale, scale);
		textAt(g, f, c, 0, 0, rgb, it);
		pose.popMatrix();
	}

	private void drawBoard(GuiGraphicsExtractor g, boolean preview) {
		BoardDims d = boardDims(preview);
		if (d == null) return;
		Font f = Minecraft.getInstance().font;
		LobbyConfig.HudItem it = item(Kind.BOARD);
		float mul = it.size / 100f, pad = padOf(it);
		float[] p = place(Kind.BOARD, d.w() * mul, d.h() * mul, g.guiWidth(), g.guiHeight());
		// 등장 애니메이션: 박스가 오른쪽에서 미끄러져 들어오고, 머리줄 → 1위 → 2위 … 순서로 한 줄씩 나타나요
		long entMs = enteredFor(Kind.BOARD, preview);
		float blockA = easeOut(clamp01(entMs / (float) ENTER_MS));
		float[] sl = slideFrom(Kind.BOARD, blockA);
		var pose0 = g.pose();
		pose0.pushMatrix();
		pose0.translate(Math.round(sl[0]), Math.round(sl[1]));
		try {
			ALPHA = alphaOf(blockA);
			drawBox(g, p[0] - pad, p[1] - pad, d.w() * mul + 2 * pad, d.h() * mul + 2 * pad, it);
			drawBoardContent(g, f, it, d, p, mul, entMs, blockA);
		} finally {
			ALPHA = 255;
			pose0.popMatrix();
		}
	}

	private void drawBoardContent(GuiGraphicsExtractor g, Font f, LobbyConfig.HudItem it, BoardDims d, float[] p, float mul, long entMs, float blockA) {
		int custom = it.colorRgb();
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(Math.round(p[0]), Math.round(p[1]));
		pose.scale(mul, mul);

		ALPHA = alphaOf(blockA * easeOut(clamp01(entMs / (float) LINE_MS)));
		sub(g, f, bc("리더보드", it.bold), 0, 0, 1.1f, false, custom >= 0 ? custom : GOLD, it);
		sub(g, f, Component.literal("생존 시간 ×배수"), d.w(), 2, 0.75f, true, 0x9E9673, it);

		float nameX = d.rankW() + B_GAP, multRight = nameX + d.nameCol() + B_GAP + d.multCol();
		for (int i = 0; i < d.rows().size(); i++) {
			Row r = d.rows().get(i);
			float ry = d.headH() + i * d.rowH();
			boolean ent = r.role().equals("엔티티");
			ALPHA = alphaOf(blockA * easeOut(clamp01((entMs - (i + 1) * LINE_STEP_MS) / (float) LINE_MS)));
			if (r.me()) g.fill(-2, Math.round(ry) - 1, Math.round(d.w()) + 2, Math.round(ry + d.rowH()) - 1, fa(0x40FFD54A));
			else if (ent) g.fill(-2, Math.round(ry) - 1, Math.round(d.w()) + 2, Math.round(ry + d.rowH()) - 1, fa(0x28FF5555));
			int rankCol = r.rank() == 1 ? 0xFFD54A : r.rank() == 2 ? 0xC8CDD2 : r.rank() == 3 ? 0xD9904F : GRAY;
			sub(g, f, Component.literal(String.valueOf(r.rank())), d.rankW(), ry, 1f, true, r.alive() ? rankCol : GRAY, it);
			float nx = nameX;
			if (!r.title().isEmpty()) {
				sub(g, f, Component.literal(r.title()), nx, ry + 1, 0.75f, false, r.alive() ? r.titleColor() : GRAY, it);
				nx += f.width(r.title()) * 0.75f + 3;
			}
			int nameRgb = !r.alive() ? GRAY : r.me() ? GOLD : custom >= 0 ? custom : WHITE;
			Component nm = !r.alive() ? Component.literal(r.name()).withStyle(Style.EMPTY.withStrikethrough(true)) : bc(r.name(), it.bold);
			sub(g, f, nm, nx, ry, 1f, false, nameRgb, it);
			if (!r.role().isEmpty()) sub(g, f, Component.literal(r.role()), nx + f.width(nm) + 4, ry + 2, 0.75f, false, ent ? 0xFF8A8A : 0x9A9A9A, it);
			int multRgb = !r.alive() ? GRAY : ent ? RED : r.mult() >= 4 ? GOLD : 0xC8C8C8;
			sub(g, f, Component.literal(multText(r)), multRight, ry, 1f, true, multRgb, it);
			sub(g, f, bc(scoreText(r), it.bold), d.w(), ry, 1f, true, !r.alive() ? GRAY : custom >= 0 ? custom : WHITE, it);
		}
		if (d.more() > 0) sub(g, f, Component.literal("외 " + d.more() + "명"), nameX, d.headH() + d.rows().size() * d.rowH() + 1, 0.8f, false, GRAY, it);
		pose.popMatrix();
	}

	/**
	 * 서버가 보낸 시간(초)에서 더 뺄 초. 서버는 1초마다 새 값을 보내 주므로 평소엔 0 — 그대로 보여 줘야 사이트와 같아요.
	 * (예전에는 받은 뒤 흐른 시간을 모드가 따로 빼서, 서버가 멈춰 있는 구간(시작 효과음 등)에 모드가 먼저 흘렀음)
	 * 서버 메시지가 1.5초 넘게 안 올 때만(연결이 불안정할 때) 그만큼을 이어서 셈.
	 */
	private int staleSec(long now) { return (int) Math.max(0, (now - gameAt - 1500) / 1000); }

	/** 위쪽 가운데: 남은 시간 · 내 역할 · 화학/현장연구원 능력 · (엔티티에게) 마지막 생존자 위치 · (마지막 생존자에게) 노출 경고 */
	private List<Line> timerLines(boolean preview) {
		List<Line> out = new ArrayList<>();
		if (preview) {
			out.add(new Line("남은 시간  05:00", WHITE, 1.25f));
			out.add(new Line("역할: 민간인", GREEN, 1f));
			out.add(new Line("엔티티와의 거리  42m", WHITE, 1.1f));
			return out;
		}
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer me = mc.player;
		if (me == null || mc.level == null) return out;
		long now = System.currentTimeMillis();
		String st = status;
		boolean playing = st.equals("PLAYING");
		if (playing || st.equals("COUNTDOWN")) {
			String roleText = roleLabel();
			if (playing) {
				int left = Math.max(0, timeLeft - (emergency ? 0 : staleSec(now)));
				boolean urgent = (left <= 60 && !emergency) || emergency;
				String tm = emergency ? "긴급 사태" : String.format("%02d:%02d", left / 60, left % 60);
				out.add(new Line("남은 시간  " + tm, urgent ? RED : WHITE, 1.25f, urgent, false));
			} else {
				// 시작 효과음이 나오는 동안은 사이트도 카운트다운을 아직 안 보여 줘요 → 같이 기다렸다가, 서버가 카운트다운을 시작하면 그 숫자를 그대로 보여 줌
				if (intro) out.add(new Line("게임 시작 준비 중", GOLD, 1.25f));
				else out.add(new Line("게임 시작까지  " + Math.max(0, countdownLeft - staleSec(now)) + "초", GOLD, 1.25f));
			}
			if (!roleText.isEmpty() && !spectator) out.add(new Line("역할: " + roleText, entity ? RED : GREEN, 1f));
			else if (spectator) out.add(new Line("관전 중", GRAY, 1f));

			// 화학연구원 능력: 남은 목숨 (♥ = 남음, ♡ = 잃음)
			if (playing && lives > 0 && alive && !spectator) {
				StringBuilder hearts = new StringBuilder("목숨  ");
				for (int i = 0; i < Math.max(2, lives); i++) hearts.append(i < lives ? "♥ " : "♡ ");
				out.add(new Line(hearts.toString().trim(), lives >= 2 ? 0xFF6B8A : RED, 1.1f));
			}
			// 현장연구원 능력: 가장 가까운 엔티티까지의 거리
			if (playing && role.equals("현장연구원") && alive && !spectator) {
				boolean fresh = now - entityDistAt < 3500 && entityDist >= 0;
				int d = entityDist;
				boolean blink = ((now / 350) & 1) == 0;
				boolean near = fresh && d <= 20;
				int col = !fresh ? GRAY : d <= 20 ? (blink ? RED : 0xFF9999) : d <= 50 ? GOLD : WHITE;
				out.add(new Line(fresh ? "엔티티와의 거리  " + (d >= 1000 ? String.format("%.1fkm", d / 1000.0) : d + "m") : "엔티티와의 거리  ???", col, 1.1f, near || !fresh, false));
			}
		}

		// 전체 생존자 위치 공개 (엔티티에게): 30초마다 10초간 · 마지막 1분은 끝날 때까지
		boolean revealShown = entity && playing && revOn && now - revAt < REVEAL_STALE_MS;
		if (revealShown) {
			String dim = mc.level.dimension().identifier().toString();
			boolean blink = ((now / 400) & 1) == 0;
			out.add(new Line(revFinal ? "생존자 위치 공개 중! (끝날 때까지)" : "생존자 위치 공개!  " + revLeft + "초", blink ? RED : 0xFF9999, 1.1f, true, false));
			if (revList.isEmpty()) {
				out.add(new Line("위치를 알 수 있는 생존자가 없어요", GRAY, 1f));
			} else {
				record Tgt(Surv s, double dx, double dz, double dist, boolean same) {}
				List<Tgt> ts = new ArrayList<>();
				for (Surv s : revList) {
					double dx = s.x() - me.getX(), dy = s.y() - me.getY(), dz = s.z() - me.getZ();
					boolean same = s.dim().isEmpty() || s.dim().equals(dim);
					ts.add(new Tgt(s, dx, dz, Math.sqrt(dx * dx + dy * dy + dz * dz), same));
				}
				ts.sort((a, b) -> a.same() != b.same() ? (a.same() ? -1 : 1) : Double.compare(a.dist(), b.dist()));
				int shown = 0;
				for (Tgt t : ts) {
					if (shown++ >= REVEAL_MAX_LINES) break;
					String where = t.same() ? arrow(me, t.dx(), t.dz()) + " " + dist(t.dist()) : "다른 차원 (" + t.s().dim().replace("minecraft:", "") + ")";
					out.add(new Line(t.s().name() + "  (" + Math.round(t.s().x()) + ", " + Math.round(t.s().y()) + ", " + Math.round(t.s().z()) + ")  " + where, t.same() ? WHITE : GRAY, 1f));
				}
				if (ts.size() > REVEAL_MAX_LINES) out.add(new Line("외 " + (ts.size() - REVEAL_MAX_LINES) + "명", GRAY, 0.9f));
			}
		}

		// 마지막 생존자 위치 (엔티티에게) — 전체 공개가 떠 있으면 거기에 이미 들어 있으니 겹쳐 그리지 않음
		if (!revealShown && entity && playing && now - lastSurvAt < LAST_SURVIVOR_MS) {
			double dx = lastSurvX - me.getX(), dy = lastSurvY - me.getY(), dz = lastSurvZ - me.getZ();
			double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
			String dim = mc.level.dimension().identifier().toString();
			boolean sameDim = lastSurvDim.isEmpty() || lastSurvDim.equals(dim);
			boolean blink = ((now / 400) & 1) == 0;
			out.add(new Line("마지막 생존자 위치 노출!", blink ? RED : 0xFF9999, 1.1f, true, false));
			out.add(new Line(lastSurvName + "  (" + Math.round(lastSurvX) + ", " + Math.round(lastSurvY) + ", " + Math.round(lastSurvZ) + ")", WHITE, 1f));
			out.add(new Line(sameDim ? arrow(me, dx, dz) + "  " + dist(dist) : "다른 차원이에요 (" + lastSurvDim.replace("minecraft:", "") + ")", GOLD, 1.1f));
		}

		// 마지막 생존자 본인에게 경고
		if (playing && now - exposedAt < EXPOSED_MS) {
			boolean blink = ((now / 350) & 1) == 0;
			out.add(new Line("엔티티에게 내 위치가 노출됐어요! (10초마다)", blink ? RED : 0xFFB0B0, 1.05f, true, false));
		}
		return out;
	}

	/** 왼쪽: 구역까지의 거리 (게임 중에만) */
	private List<Line> zoneLines(boolean preview) {
		List<Line> out = new ArrayList<>();
		if (preview) {
			out.add(new Line("구역 A  120m", WHITE, 1f));
			out.add(new Line("구역 B  340m", WHITE, 1f));
			out.add(new Line("구역 C  1.2km", WHITE, 1f));
			return out;
		}
		Minecraft mc = Minecraft.getInstance();
		LocalPlayer me = mc.player;
		if (me == null || mc.level == null || !status.equals("PLAYING") || zones.isEmpty()) return out;
		String dim = mc.level.dimension().identifier().toString();
		for (Zone z : zones) {
			if (!z.dim().isEmpty() && !z.dim().equals(dim)) continue;
			double dx = z.x() - me.getX(), dy = z.y() - me.getY(), dz = z.z() - me.getZ();
			out.add(new Line(z.name() + "  " + dist(Math.sqrt(dx * dx + dy * dy + dz * dz)), WHITE, 1f));
		}
		return out;
	}


	/** 화면에 쓸 역할 이름: 엔티티 / 민간인 (세부 역할이 있으면 괄호로) */
	private String roleLabel() {
		String r = role;
		if (entity) return "엔티티";
		if (r.isEmpty() || r.equals("미지정")) return "";
		return r.equals("민간인") ? "민간인" : "민간인 (" + r + ")";
	}

	private static String dist(double d) { return d >= 1000 ? String.format("%.1fkm", d / 1000) : Math.round(d) + "m"; }

	/** 내가 보는 방향 기준으로 목표가 어느 쪽인지 (↑ 앞 · → 오른쪽 · ↓ 뒤 · ← 왼쪽) */
	private static String arrow(LocalPlayer me, double dx, double dz) {
		double target = Math.toDegrees(Math.atan2(-dx, dz));   // 마인크래프트의 yaw 기준 (0=남쪽, 90=서쪽)
		double rel = ((target - me.getYRot()) % 360 + 540) % 360 - 180;   // -180 ~ 180, +면 오른쪽
		int i = (int) Math.round(rel / 45.0);
		String[] a = { "↑", "↗", "→", "↘", "↓", "↙", "←", "↖" };
		return a[((i % 8) + 8) % 8];
	}

	private static void centered(GuiGraphicsExtractor g, Font font, String text, int cx, int y, int rgb, float scale) {
		centeredA(g, font, text, cx, y, rgb, 255, scale);
	}

	private static void centeredA(GuiGraphicsExtractor g, Font font, String text, int cx, int y, int rgb, int alpha, float scale) {
		MutableComponent c = Component.literal(text);
		int tw = font.width(c);
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx, y);
		pose.scale(scale, scale);
		g.text(font, c, -tw / 2, 0, (alpha << 24) | (rgb & 0xFFFFFF), true);
		pose.popMatrix();
	}

	private static void left(GuiGraphicsExtractor g, Font font, String text, int x, int y, int rgb) {
		g.text(font, Component.literal(text), x, y, 0xFF000000 | (rgb & 0xFFFFFF), true);
	}

	// ------------------------------------------------------------------ 도우미

	private static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }
	private static boolean bool(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean(); }
	private static int num(JsonObject o, String k) { try { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0; } catch (Exception e) { return 0; } }
	private static double dbl(JsonObject o, String k) { try { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsDouble() : 0; } catch (Exception e) { return 0; } }
	private static String clean(String s, int max) {
		String t = s.replaceAll("[\\p{Cntrl}]+", " ").trim();
		return t.length() > max ? t.substring(0, max) : t;
	}
}
