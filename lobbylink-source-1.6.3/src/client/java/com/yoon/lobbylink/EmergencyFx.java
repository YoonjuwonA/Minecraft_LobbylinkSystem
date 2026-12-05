package com.yoon.lobbylink;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.function.Supplier;

/**
 * 긴급 이벤트 화면 연출 (사이트의 EMERGENCY ALERT SYSTEM 과 같은 흐름)
 *  1) 경고 화면(INTRO, 기본 10초): 검은 화면 + 지글거리는 노이즈 + 붉은 주사선, 'EMERGENCY ALERT SYSTEM' 이 깜빡이며 나타나고 아래에 경고 문구, 맨 아래 붉은 줄이 줄어듦
 *  2) 이벤트 진행(ACTIVE): 위쪽 가운데에 전용 타이머 카드 — 엔티티는 '숨어서 버티세요!', 생존자는 '엔티티를 처치하세요!' + 화면 가장자리가 붉게 두근거림
 *  3) 결과: 화면 가운데에 크게 — 엔티티가 버티면 엔티티에게 '생존 성공!', 엔티티가 처치되면 생존자 모두에게 '엔티티 처치 성공!' (반대 쪽에는 아쉬운 문구)
 * 서버는 game 메시지의 emPhase / emLeft 와 emergencyEnd 메시지로 알려 주고, 시간은 서버가 보낸 값을 그대로 보여 줘요 (사이트와 같은 숫자).
 */
public final class EmergencyFx {
	private static final int RESULT_MS = 4200;
	private static final int GREEN = 0x55FF7F, GOLD = 0xFFD54A, RED = 0xFF5555;

	private final Supplier<LobbyConfig> config;
	private volatile String phase = "";
	private volatile int left = 0;
	private volatile long recvAt = 0;
	private volatile long introStart = 0, cardStart = 0;
	private volatile int introTotal = 10;

	private volatile String resText = "", resSub = "";
	private volatile int resRgb = WHITE_RGB;
	private volatile long resAt = 0;
	private static final int WHITE_RGB = 0xFFFFFF;

	private volatile long testStart = 0;
	private boolean testResultFired = false;
	private volatile boolean showingIntro = false;

	public EmergencyFx(Supplier<LobbyConfig> config) { this.config = config; }

	/** game 메시지가 올 때마다 (네트워크 스레드). phase 는 "INTRO" | "ACTIVE" | "" */
	public void onGame(String ph, int lf) {
		long now = System.currentTimeMillis();
		if ("INTRO".equals(ph)) {
			if (!"INTRO".equals(phase)) { introStart = now; introTotal = Math.max(1, lf); }
		} else if ("ACTIVE".equals(ph)) {
			if (!"ACTIVE".equals(phase)) cardStart = now;
		}
		phase = ph == null ? "" : ph;
		left = lf;
		recvAt = now;
	}

	/** emergencyEnd 메시지: reason = survived | entityDown. entity = 내가 엔티티인지 */
	public void onEnd(String reason, boolean entity) {
		boolean down = "entityDown".equals(reason);
		if (down) {
			if (entity) { resText = "처치당했어요"; resSub = "생존자들이 엔티티를 쓰러뜨렸어요"; resRgb = RED; }
			else { resText = "엔티티 처치 성공!"; resSub = "긴급 사태가 끝났어요"; resRgb = GOLD; }
		} else {
			if (entity) { resText = "생존 성공!"; resSub = "끝까지 버텨 냈어요"; resRgb = GREEN; }
			else { resText = "엔티티 처치 실패"; resSub = "엔티티가 끝까지 버텼어요"; resRgb = RED; }
		}
		resAt = System.currentTimeMillis();
		phase = "";
	}

	public void reset() { phase = ""; left = 0; resAt = 0; testStart = 0; showingIntro = false; }

	/** 서버 없이 미리 보기: 경고 화면 6초 → 타이머 10초 → 결과(엔티티가 버팀) */
	public void test() { testStart = System.currentTimeMillis(); testResultFired = false; }

	/** 경고 화면이 떠 있어서 다른 화면 표시를 가려야 하는지 */
	public boolean introShowing() { return showingIntro; }

	private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }
	private static float easeOut(float p) { float q = 1f - clamp01(p); return 1f - q * q * q; }
	private static int a8(float a) { return Math.max(0, Math.min(255, Math.round(clamp01(a) * 255))); }

	private static void txt(GuiGraphicsExtractor g, Font font, String s, float cx, float y, int rgb, int alpha, float scale, boolean bold, boolean shadow) {
		if (alpha < 4) return;
		Component c = Component.literal(s).withStyle(Style.EMPTY.withBold(bold));
		int tw = font.width(c);
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx, y);
		pose.scale(scale, scale);
		g.text(font, c, -tw / 2, 0, (alpha << 24) | (rgb & 0xFFFFFF), shadow);
		pose.popMatrix();
	}

	private static int widthOf(Font font, String s, boolean bold) { return font.width(Component.literal(s).withStyle(Style.EMPTY.withBold(bold))); }

	/** 화면에 그리기. timer = 위쪽 가운데 타이머 덩어리의 네모 {x,y,w,h} (없으면 null) — 전용 타이머 카드를 그 바로 아래에 놓음 */
	public void draw(GuiGraphicsExtractor g, Font font, int w, int h, boolean entity, int[] timer) {
		LobbyConfig c = config.get();
		long now = System.currentTimeMillis();
		String ph = phase;
		float remF = Math.max(0f, left - (now - recvAt) / 1000f);
		int sec = Math.max(0, left - (int) Math.max(0, (now - recvAt - 1500) / 1000));
		long iStart = introStart, cStart = cardStart;
		int iTotal = introTotal;

		long ts = testStart;
		if (ts > 0) {
			float t = (now - ts) / 1000f;
			if (t < 6f) { ph = "INTRO"; remF = 6f - t; iStart = ts; iTotal = 6; }
			else if (t < 16f) { ph = "ACTIVE"; remF = 16f - t; sec = (int) Math.ceil(remF); cStart = ts + 6000; }
			else {
				if (!testResultFired) { testResultFired = true; onEnd("survived", entity); }
				testStart = 0;
				ph = "";
			}
		}
		showingIntro = false;

		if (c.emergencyFx) {
			if ("INTRO".equals(ph)) { showingIntro = true; drawIntro(g, font, w, h, now, iStart, iTotal, remF, c); }
			else if ("ACTIVE".equals(ph)) { drawVignette(g, w, h, now); drawCard(g, font, w, h, now, cStart, sec, entity, timer); }
		}
		drawResult(g, font, w, h, now);
	}

	// ------------------------------------------------------------------ 경고 화면

	private void drawIntro(GuiGraphicsExtractor g, Font font, int w, int h, long now, long iStart, int iTotal, float remF, LobbyConfig c) {
		long t = now - iStart;
		float in = clamp01(t / 450f), out = clamp01(remF / 0.5f);
		float vis = in * out;
		float dark = Math.max(0f, Math.min(1f, c.emergencyDark / 100f));

		g.fill(0, 0, w, h, (Math.max(4, a8(vis * dark)) << 24));   // 검은 바탕

		// 붉은 주사선 (천천히 흘러내림)
		int off = (int) ((now / 90) % 4);
		int la = a8(0.10f * vis);
		if (la >= 4) for (int y = off - 4; y < h; y += 4) g.fill(0, y, w, y + 2, (la << 24) | 0xFF0000);

		// 지글거리는 노이즈 (사이트 화면처럼)
		FearFx.staticNoise(g, w, h, 0.55 * vis, 1.0, now);

		// 'EMERGENCY / ALERT SYSTEM'
		float s = Math.min(10f, w * 0.62f / Math.max(1, widthOf(font, "ALERT SYSTEM", true)));
		float lineH = font.lineHeight * s * 1.08f;
		float subS = Math.max(1f, s * 0.38f), subH = font.lineHeight * subS * 1.35f;
		float total = lineH * 2 + subH * 2 + 14 * (s / 4f);
		float top = h / 2f - total / 2f - h * 0.03f;

		float tIn = easeOut(clamp01((t - 700) / 350f));
		float flick = 1f;
		if (t > 1200) {
			float ph = ((t - 1200) % 1400) / 1400f;
			if (ph > 0.08f && ph < 0.10f) flick = 0.55f;
			else if (ph > 0.54f && ph < 0.56f) flick = 0.35f;
		}
		float ta = tIn * flick * out;
		float d = Math.max(1f, s * 0.55f);
		int glow = a8(ta * 0.22f);
		String[] lines = { "EMERGENCY", "ALERT SYSTEM" };
		for (int i = 0; i < 2; i++) {
			float y = top + lineH * i;
			if (glow >= 4) {
				txt(g, font, lines[i], w / 2f - d, y, 0xFF0000, glow, s, true, false);
				txt(g, font, lines[i], w / 2f + d, y, 0xFF0000, glow, s, true, false);
				txt(g, font, lines[i], w / 2f, y - d, 0xFF0000, glow, s, true, false);
				txt(g, font, lines[i], w / 2f, y + d, 0xFF0000, glow, s, true, false);
			}
			txt(g, font, lines[i], w / 2f, y, 0xFF2B2B, a8(ta), s, true, false);
		}
		float sIn = easeOut(clamp01((t - 1500) / 600f)) * out;
		float sy = top + lineH * 2 + 14 * (s / 4f);
		txt(g, font, "방사능 과다 노출 경보", w / 2f, sy, 0xFFFFFF, a8(sIn), subS, true, true);
		txt(g, font, "통제 불능 집단 행동 발생", w / 2f, sy + subH, 0xFFFFFF, a8(sIn), subS, true, true);

		// 맨 아래 붉은 줄 (남은 시간만큼 줄어듦)
		float prog = clamp01(remF / Math.max(1, iTotal));
		int bw = Math.round(w * prog), ba = a8(vis);
		if (bw > 0 && ba >= 4) {
			g.fill(0, h - 8, bw, h - 3, (Math.round(ba * 0.25f) << 24) | 0xFF0000);
			g.fill(0, h - 3, bw, h, (ba << 24) | 0xFF2B2B);
		}
	}

	// ------------------------------------------------------------------ 진행 중

	/** 화면 가장자리가 붉게 두근거림 (사이트의 emVig 와 같은 느낌) */
	private void drawVignette(GuiGraphicsExtractor g, int w, int h, long now) {
		double pulse = 0.5 + 0.5 * Math.sin(now / 1100.0 * Math.PI * 2);
		double amp = 0.16 + 0.20 * pulse;
		int bands = 9, step = Math.max(3, Math.round(Math.min(w, h) * 0.028f));
		for (int i = 0; i < bands; i++) {
			int a = (int) Math.round(255 * amp * Math.pow(1.0 - i / (double) bands, 2.0));
			if (a < 4) continue;
			int col = (a << 24) | 0xFF0000;
			int x0 = i * step, y0 = i * step, x1 = w - i * step, y1 = h - i * step;
			if (x0 >= x1 || y0 >= y1) break;
			g.fill(x0, y0, x1, Math.min(y1, y0 + step), col);
			g.fill(x0, Math.max(y0, y1 - step), x1, y1, col);
			g.fill(x0, y0 + step, Math.min(x1, x0 + step), y1 - step, col);
			g.fill(Math.max(x0, x1 - step), y0 + step, x1, y1 - step, col);
		}
	}

	/** 전용 타이머 카드: ⚠ EMERGENCY / 00:54 / 안내 문구 */
	private void drawCard(GuiGraphicsExtractor g, Font font, int w, int h, long now, long cStart, int sec, boolean entity, int[] timer) {
		long t = now - cStart;
		float p = easeOut(clamp01(t / 380f));
		int a = a8(p);
		String label = "⚠ EMERGENCY";
		String num = String.format("%02d:%02d", sec / 60, sec % 60);
		String hint = entity ? "숨어서 버티세요!" : "엔티티를 처치하세요!";
		float numS = 2.4f;
		int wl = widthOf(font, label, true), wn = Math.round(widthOf(font, num, true) * numS), wh = widthOf(font, hint, true);
		int cw = Math.max(wl, Math.max(wn, wh)) + 30;
		int lh = font.lineHeight;
		int ch = 6 + lh + 2 + Math.round(lh * numS) + 2 + lh + 6;
		int cx = timer != null ? timer[0] + timer[2] / 2 : w / 2;
		int top = timer != null ? timer[1] + timer[3] + 6 : Math.round(h * 0.16f);
		top += Math.round((1f - p) * -10);   // 위에서 살짝 내려오며 나타남
		int x0 = cx - cw / 2, y0 = top;

		// 두근거리는 붉은 빛
		double pulse = 0.5 + 0.5 * Math.sin(now / 1000.0 * Math.PI * 2);
		for (int i = 4; i >= 1; i--) {
			int ga = a8((float) (p * (0.10 + 0.22 * pulse) / i));
			if (ga >= 4) g.fill(x0 - i * 2, y0 - i * 2, x0 + cw + i * 2, y0 + ch + i * 2, (ga << 24) | 0xFF0000);
		}
		g.fill(x0, y0, x0 + cw, y0 + ch, (a8(p * 0.86f) << 24) | 0x1E0000);
		g.outline(x0, y0, cw, ch, (a << 24) | 0xFF3B3B);
		g.outline(x0 + 1, y0 + 1, cw - 2, ch - 2, (a8(p * 0.8f) << 24) | 0xFF3B3B);

		float mid = x0 + cw / 2f;
		int y = y0 + 6;
		txt(g, font, label, mid, y, 0xFF6B6B, a, 1f, true, false);
		y += lh + 2;
		float ng = numS * 0.12f;
		txt(g, font, num, mid, y, 0xFF0000, a8(p * 0.35f), numS, true, false);                 // 붉은 번짐
		txt(g, font, num, mid, y, 0xFFFFFF, a, numS, true, false);
		y += Math.round(lh * numS) + 2;
		txt(g, font, hint, mid, y, 0xFFD0D0, a, 1f, true, false);
	}

	// ------------------------------------------------------------------ 결과

	private void drawResult(GuiGraphicsExtractor g, Font font, int w, int h, long now) {
		long at = resAt;
		if (at <= 0) return;
		long t = now - at;
		if (t < 0 || t > RESULT_MS) return;
		int rgb = resRgb;
		float in = easeOut(clamp01(t / 380f));
		float out = t > RESULT_MS - 900 ? (RESULT_MS - t) / 900f : 1f;
		float vis = in * out;

		if (t < 450) {   // 처음에 화면이 확 번쩍
			int fa = a8(0.28f * (1f - t / 450f));
			if (fa >= 4) g.fill(0, 0, w, h, (fa << 24) | (rgb & 0xFFFFFF));
		}
		float bandA = vis * 0.45f;
		int by0 = Math.round(h * 0.30f), by1 = Math.round(h * 0.52f);
		g.fill(0, by0, w, by1, (Math.max(4, a8(bandA)) << 24));   // 글자 뒤 어두운 띠 (읽기 쉽게)

		float s = Math.min(7f, w * 0.7f / Math.max(1, widthOf(font, resText, true)));
		float pop = 1f + 0.5f * (1f - in);
		float ty = h * 0.34f - font.lineHeight * s * (pop - 1f) / 2f;
		int ga = a8(vis * 0.25f);
		float d = Math.max(1f, s * 0.35f);
		if (ga >= 4) {
			txt(g, font, resText, w / 2f - d, ty, rgb, ga, s * pop, true, false);
			txt(g, font, resText, w / 2f + d, ty, rgb, ga, s * pop, true, false);
		}
		txt(g, font, resText, w / 2f, ty, rgb, a8(vis), s * pop, true, true);
		float s2 = easeOut(clamp01((t - 250) / 400f)) * out;
		txt(g, font, resSub, w / 2f, h * 0.34f + font.lineHeight * s + 8, 0xFFFFFF, a8(s2), 1.4f, false, true);
	}
}
