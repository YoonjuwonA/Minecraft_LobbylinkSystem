package com.yoon.lobbylink;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.function.Supplier;

/**
 * 게임 시작 · 종료 카운트다운 연출 (참고 영상과 같은 모양)
 *  · 시작: 카운트다운이 5 · 4 · 3 · 2 · 1 이 되는 동안 화면 가운데에 아주 큰 반투명 흰 숫자가 1초마다 바뀌고, 0 이 되는 순간(게임 시작) 'GO' 가 크게 떴다가 줄어들며 아래로 가라앉듯 사라져요
 *  · 종료: 제한 시간이 5 · 4 · 3 · 2 · 1 초 남으면 같은 모양의 숫자가 나오고, 시간이 다 되어 연구원이 이기면 'GAME' 이 같은 방식으로 떠요
 *  · 숫자: 커진 채(125%) 나타나 0.45초 동안 제자리로 줄어들고, 마지막 0.35초에 흐려져요 (불투명도 약 30%)
 *  · 문구: 140% 로 시작해 0.45초에 제자리로 줄고, 잠깐 머문 뒤 아래로 가라앉으며 서서히 사라져요
 * 숫자는 서버가 보낸 남은 시간을 그대로 따라가요 (사이트와 같은 숫자). 설정 countdownFx
 */
public final class CountdownFx {
	private static final int START_FROM = 5;       // 시작 카운트다운은 5 부터 큰 숫자로
	private static final int END_FROM = 5;         // 종료는 5 초 전부터 (사이트와 같음)
	private static final long DIGIT_MS = 1000, WORD_MS = 1700;
	/** 종료 'GAME' 이 끝나기까지 (게임 종료 화면은 이 뒤에 나오게 함) */
	public static final long GAME_WORD_MS = 2000;

	private final Supplier<LobbyConfig> config;
	private volatile int digit = 0;
	private volatile long digitAt = 0;
	private volatile String word = "";
	private volatile long wordAt = 0;
	private String prevStatus = "";
	private volatile int lastTimeLeft = -1;
	private volatile long lastPlayAt = 0;
	private volatile long testStart = 0;

	public CountdownFx(Supplier<LobbyConfig> config) { this.config = config; }

	/** game 메시지가 올 때마다 (네트워크 스레드) */
	public void onGame(String status, int countdownLeft, int timeLeft, boolean emergency, boolean intro) {
		long now = System.currentTimeMillis();
		int d = 0;
		if ("COUNTDOWN".equals(status) && !intro && countdownLeft >= 1 && countdownLeft <= START_FROM) d = countdownLeft;
		else if ("PLAYING".equals(status) && !emergency && timeLeft >= 1 && timeLeft <= END_FROM) d = timeLeft;
		if (d != digit) { digit = d; digitAt = now; }
		if ("COUNTDOWN".equals(prevStatus) && "PLAYING".equals(status)) { word = "GO"; wordAt = now; }
		if ("PLAYING".equals(status) && !emergency) { lastTimeLeft = timeLeft; lastPlayAt = now; }
		prevStatus = status == null ? "" : status;
	}

	/** 게임이 끝났을 때 (gameEnd 메시지): 제한 시간이 다 되어 연구원이 이긴 경우에만 'GAME' (사이트와 같음) */
	public void onEnd(String winner) {
		long now = System.currentTimeMillis();
		if ("RESEARCHERS".equals(winner) && lastTimeLeft >= 0 && lastTimeLeft <= 2 && now - lastPlayAt < 3500) {
			word = "GAME"; wordAt = now; digit = 0;
		}
	}

	public void reset() { digit = 0; word = ""; wordAt = 0; testStart = 0; prevStatus = ""; lastTimeLeft = -1; lastPlayAt = 0; }

	/** 서버 없이 미리 보기: 5·4·3·2·1·GO → 잠깐 쉬고 → 5·4·3·2·1·GAME */
	public void test() { testStart = System.currentTimeMillis(); }

	private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }
	private static float easeOut(float p) { float q = 1f - clamp01(p); return 1f - q * q * q; }
	private static int a8(float a) { return Math.max(0, Math.min(255, Math.round(clamp01(a) * 255))); }

	private static void txt(GuiGraphicsExtractor g, Font font, String s, float cx, float cy, int alpha, float scale) {
		if (alpha < 4) return;
		Component c = Component.literal(s).withStyle(Style.EMPTY.withBold(true));
		int tw = font.width(c);
		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(cx, cy - font.lineHeight * scale / 2f);
		pose.scale(scale, scale);
		g.text(font, c, -tw / 2, 0, (alpha << 24) | 0xFFFFFF, false);
		pose.popMatrix();
	}

	/** 숫자 · 문구 하나 그리기: 은은한 빛(바깥쪽 4방향 복사)과 본체 */
	private static void glyphs(GuiGraphicsExtractor g, Font font, String s, float cx, float cy, float a, float scale) {
		int main = a8(a), glow = a8(a * 0.45f);
		float d = Math.max(1f, scale * 0.35f);
		if (glow >= 4) {
			txt(g, font, s, cx - d, cy, glow, scale);
			txt(g, font, s, cx + d, cy, glow, scale);
			txt(g, font, s, cx, cy - d, glow, scale);
			txt(g, font, s, cx, cy + d, glow, scale);
		}
		txt(g, font, s, cx, cy, main, scale);
	}

	public void draw(GuiGraphicsExtractor g, Font font, int w, int h) {
		if (!config.get().countdownFx) return;
		long now = System.currentTimeMillis();
		int dg = digit; long dAt = digitAt; String wd = word; long wAt = wordAt;

		long ts = testStart;
		if (ts > 0) {
			float t = (now - ts) / 1000f;
			dg = 0; wd = ""; wAt = 0;
			if (t < 5f) { dg = 5 - (int) t; dAt = ts + (long) ((int) t * 1000L); }
			else if (t < 5f + WORD_MS / 1000f) { wd = "GO"; wAt = ts + 5000; }
			else if (t >= 7f && t < 12f) { dg = 5 - (int) (t - 7f); dAt = ts + 7000 + (long) ((int) (t - 7f) * 1000L); }
			else if (t >= 12f && t < 12f + WORD_MS / 1000f) { wd = "GAME"; wAt = ts + 12000; }
			else if (t >= 14f) testStart = 0;
		}

		float cy = h * 0.44f;
		if (dg > 0) {
			long e = now - dAt;
			if (e >= 0 && e < DIGIT_MS + 400) {
				float p = e / (float) DIGIT_MS;
				float a = clamp01(e / 120f) * (e > 650 ? clamp01(1f - (e - 650) / 350f) : 1f) * 0.30f;
				float scale = (h * 0.34f / 7f) * (1.25f - 0.25f * easeOut(e / 450f));
				glyphs(g, font, String.valueOf(dg), w / 2f, cy, a, scale);
			}
		}
		if (!wd.isEmpty() && wAt > 0) {
			long e = now - wAt;
			if (e >= 0 && e < WORD_MS) {
				int tw = font.width(Component.literal(wd).withStyle(Style.EMPTY.withBold(true)));
				float base = Math.min(w * ("GO".equals(wd) ? 0.45f : 0.50f) / Math.max(1, tw), h * 0.30f / 7f);
				float scale = base * (1.4f - 0.4f * easeOut(e / 450f));
				float fade = e > 700 ? clamp01(1f - (e - 700) / 1000f) : 1f;
				float a = clamp01(e / 100f) * fade * 0.34f;
				float sink = e > 550 ? (float) Math.pow((e - 550) / 1150f, 2) * h * 0.20f : 0f;   // 천천히 아래로 가라앉음
				glyphs(g, font, wd, w / 2f, cy + sink, a, scale);
			}
		}
	}
}
