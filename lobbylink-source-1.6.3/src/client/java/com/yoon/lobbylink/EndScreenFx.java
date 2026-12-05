package com.yoon.lobbylink;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 게임 종료 화면 (사이트의 승리 화면 → 순위표 흐름을 마크 화면에)
 *  · 위쪽에 큰 글씨로 '연구원 승리' / '연구원 패배' (사이트와 같은 문구, 승리 쪽은 초록 · 엔티티가 이기면 빨강) + 내 결과 한 줄
 *  · 가운데에 순위 카드: 연구원이 이기면 모든 참가자, 엔티티가 이기면 엔티티끼리 (사이트와 같음). 내 줄은 금색, 6줄을 넘으면 내 줄은 꼭 넣어요
 *  · 약 18초 보이다가 서서히 사라지고, 방장이 로비로 초기화하면 바로 사라져요
 * 서버가 게임이 끝나는 순간 한 번 보내는 gameEnd 메시지로 그려요 (설정 showEndScreen)
 */
public final class EndScreenFx {
	private static final int SHOW_MS = 18000, FADE_MS = 1200;
	private static final int GREEN = 0x55FF7F, GOLD = 0xFFD54A, RED = 0xFF5555, GRAY = 0xB0B0B0, SILVER = 0xD8DEE9, BRONZE = 0xE09A5B;

	private record Row(int rank, String name, String role, boolean alive, int score, int kills, boolean me) {}

	private final Supplier<LobbyConfig> config;
	private volatile long at = 0;
	private volatile String winner = "", title = "";
	private volatile Boolean win = null;
	private volatile boolean spectator = false;
	private volatile List<Row> rows = List.of();
	private volatile int myRank = 0;

	public EndScreenFx(Supplier<LobbyConfig> config) { this.config = config; }

	/** gameEnd 메시지 (네트워크 스레드) */
	public void onMessage(JsonObject o) {
		List<Row> list = new ArrayList<>();
		if (o.has("list") && o.get("list").isJsonArray()) {
			JsonArray arr = o.getAsJsonArray("list");
			for (JsonElement e : arr) {
				if (!e.isJsonObject() || list.size() >= 8) continue;
				JsonObject r = e.getAsJsonObject();
				String nm = clean(str(r, "name"), 16);
				if (nm.isEmpty()) continue;
				list.add(new Row(num(r, "rank"), nm, clean(str(r, "role"), 8), bool(r, "alive"), num(r, "score"), num(r, "kills"), bool(r, "me")));
			}
		}
		winner = str(o, "winner");
		title = clean(str(o, "title"), 12);
		win = o.has("win") && o.get("win").isJsonPrimitive() ? Boolean.valueOf(o.get("win").getAsBoolean()) : null;
		spectator = bool(o, "spectator");
		myRank = num(o, "myRank");
		rows = list;
		at = System.currentTimeMillis();
	}

	/** 게임 상태가 ENDED 를 벗어나면(로비로 초기화 등) 바로 치움 */
	public void clear() { at = 0; }

	/** 서버 없이 미리 보기 */
	public void test() {
		winner = "RESEARCHERS"; title = "최종 순위"; win = Boolean.TRUE; spectator = false; myRank = 2;
		rows = List.of(new Row(1, "Steve", "민간인", true, 18400, 0, false), new Row(2, "나", "화학연구원", true, 15200, 0, true),
			new Row(3, "Alex", "현장연구원", false, 9800, 0, false), new Row(4, "Herobrine", "엔티티", true, 6000, 3, false));
		at = System.currentTimeMillis();
	}

	private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }
	private static float easeOut(float p) { float q = 1f - clamp01(p); return 1f - q * q * q; }
	private static int a8(float a) { return Math.max(0, Math.min(255, Math.round(clamp01(a) * 255))); }

	private static void txt(GuiGraphicsExtractor g, Font font, String s, float cx, float y, int rgb, int alpha, float scale, boolean bold) {
		if (alpha < 4) return;
		Component c = Component.literal(s).withStyle(Style.EMPTY.withBold(bold));
		int tw = font.width(c);
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx, y);
		pose.scale(scale, scale);
		g.text(font, c, -tw / 2, 0, (alpha << 24) | (rgb & 0xFFFFFF), true);
		pose.popMatrix();
	}

	public void draw(GuiGraphicsExtractor g, Font font, int w, int h) {
		long start = at;
		if (start <= 0 || !config.get().showEndScreen) return;
		long t = System.currentTimeMillis() - start;
		if (t < 0) return;
		if (t > SHOW_MS) { at = 0; return; }
		float out = t > SHOW_MS - FADE_MS ? (SHOW_MS - t) / (float) FADE_MS : 1f;
		boolean entityWon = "ENTITY".equals(winner);
		int theme = entityWon ? RED : GREEN;

		// 어둡게 + 테마색 번쩍
		float bg = easeOut(clamp01(t / 600f)) * 0.58f * out;
		g.fill(0, 0, w, h, (Math.max(4, a8(bg)) << 24) | (entityWon ? 0x180000 : 0x001808));
		if (t < 500) { int fa = a8(0.22f * (1f - t / 500f)); if (fa >= 4) g.fill(0, 0, w, h, (fa << 24) | theme); }

		// 큰 글씨: 연구원 승리 / 연구원 패배 (사이트와 같은 문구)
		String big = entityWon ? "연구원 패배" : "연구원 승리";
		float in = easeOut(clamp01(t / 420f)), vis = in * out;
		float s = Math.min(6f, w * 0.55f / Math.max(1, font.width(Component.literal(big).withStyle(Style.EMPTY.withBold(true)))));
		float pop = 1f + 0.5f * (1f - in);
		float by = h * 0.12f - font.lineHeight * s * (pop - 1f) / 2f;
		int ga = a8(vis * 0.22f);
		float d = Math.max(1f, s * 0.35f);
		if (ga >= 4) { txt(g, font, big, w / 2f - d, by, theme, ga, s * pop, true); txt(g, font, big, w / 2f + d, by, theme, ga, s * pop, true); }
		txt(g, font, big, w / 2f, by, theme, a8(vis), s * pop, true);

		// 내 결과 한 줄
		String mine; int mineRgb;
		if (spectator || win == null) { mine = "관전 중이에요"; mineRgb = GRAY; }
		else if (win) { mine = "당신의 승리!"; mineRgb = GOLD; }
		else { mine = "아쉽지만 패배했어요"; mineRgb = RED; }
		float m = easeOut(clamp01((t - 300) / 420f)) * out;
		float my = h * 0.12f + font.lineHeight * s + 8;
		txt(g, font, mine, w / 2f, my, mineRgb, a8(m), 1.6f, true);

		// 순위 카드
		List<Row> rs = rows;
		if (rs.isEmpty()) return;
		int cw = Math.min(w - 16, 270), rh = 13;
		int ch = 24 + rs.size() * rh + 14;
		int cx = w / 2 - cw / 2, cy = Math.max(Math.round(my + font.lineHeight * 1.6f + 10), h / 2 - ch / 2 + 10);
		float ci = easeOut(clamp01((t - 700) / 450f)) * out;
		int dy = Math.round((1f - ci) * 12);
		g.fill(cx - 1, cy - 1 + dy, cx + cw + 1, cy + ch + 1 + dy, (a8(ci * 0.5f) << 24) | (theme & 0xFFFFFF));
		g.fill(cx, cy + dy, cx + cw, cy + ch + dy, (a8(ci * 0.9f) << 24) | 0x0C0F14);
		txt(g, font, title.isEmpty() ? "최종 순위" : title, w / 2f, cy + 7 + dy, GOLD, a8(ci), 1.2f, true);

		for (int i = 0; i < rs.size(); i++) {
			Row r = rs.get(i);
			float ri = easeOut(clamp01((t - 1000 - i * 160L) / 380f)) * out;
			int a = a8(ri);
			if (a < 4) continue;
			int ry = cy + 24 + i * rh + Math.round((1f - ri) * 6) + dy;
			if (r.me()) g.fill(cx + 3, ry - 2, cx + cw - 3, ry + rh - 3, (a8(ri * 0.25f) << 24) | 0xFFD54A);
			int medal = r.rank() == 1 ? GOLD : r.rank() == 2 ? SILVER : r.rank() == 3 ? BRONZE : GRAY;
			int nameRgb = r.me() ? GOLD : r.alive() ? 0xFFFFFF : GRAY;
			String score = String.format("%,d점", r.score()) + ("엔티티".equals(r.role()) ? "  " + r.kills() + "킬" : "");
			g.text(font, String.valueOf(r.rank()), cx + 10, ry, (a << 24) | medal, true);
			g.text(font, r.name(), cx + 26, ry, (a << 24) | nameRgb, true);
			g.text(font, r.role(), cx + 108, ry, (a << 24) | ("엔티티".equals(r.role()) ? RED : GRAY), true);
			g.text(font, score, cx + cw - 10 - font.width(score), ry, (a << 24) | 0xFFFFFF, true);
		}
		float hi = easeOut(clamp01((t - 1600) / 500f)) * out * 0.8f;
		txt(g, font, "방장이 로비로 초기화하면 사라져요", w / 2f, cy + ch + 6 + dy, GRAY, a8(hi), 0.9f, false);
	}

	private static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }
	private static boolean bool(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() && o.get(k).getAsBoolean(); }
	private static int num(JsonObject o, String k) { try { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsInt() : 0; } catch (Exception e) { return 0; } }
	private static String clean(String s, int max) {
		String t = s.replaceAll("[\\p{Cntrl}]+", " ").trim();
		return t.length() > max ? t.substring(0, max) : t;
	}
}
