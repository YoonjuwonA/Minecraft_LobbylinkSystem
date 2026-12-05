package com.yoon.lobbylink;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.function.Supplier;

/**
 * "곧 엔티티가 등장합니다" (사이트의 시작 카운트다운 화면을 마크 화면에)
 *  · 화면이 어두워지면서(게임 화면은 비쳐 보여요) 가운데에 문구가 한 글자씩 타자처럼 쳐지고, 끝에는 깜빡이는 커서가 남아요
 *  · 그 아래 금색 큰 숫자(시작 카운트다운 남은 초)가 1초마다 바뀌어요 — 바뀔 때 커진 채 살짝 흐리게 나타나 제자리로 와요
 *  · 남은 시간이 15초가 되면(15 를 보여 준 뒤 14 가 되는 순간) 서서히 사라져요. 마지막 5초는 큰 숫자 연출(CountdownFx)이 이어받아요
 * 어두운 정도는 설정 comingDark (0~100%). 켜고 끄기는 comingFx
 */
public final class EntityComingFx {
	private static final String TEXT = "곧 엔티티가 등장합니다";
	private static final int LAST = 15;                         // 이 숫자까지 보여 주고 사라짐
	private static final long DIM_MS = 450, TYPE_START_MS = 120, TYPE_MS = 120, NUM_MS = 350, OUT_MS = 450, CARET_MS = 350;
	private static final int GOLD = 0xF8D666;

	private final Supplier<LobbyConfig> config;
	private volatile boolean active = false;
	private volatile int num = 0;
	private volatile long startAt = 0, numAt = 0, endAt = 0;
	private volatile long testStart = 0;

	public EntityComingFx(Supplier<LobbyConfig> config) { this.config = config; }

	/** game 메시지가 올 때마다 (네트워크 스레드) */
	public void onGame(String status, int countdownLeft) {
		long now = System.currentTimeMillis();
		boolean want = "COUNTDOWN".equals(status) && countdownLeft >= LAST;
		if (want) {
			if (!active) { active = true; startAt = now; endAt = 0; num = countdownLeft; numAt = now; }
			else if (countdownLeft != num) { num = countdownLeft; numAt = now; }
		} else if (active) { active = false; endAt = now; }
	}

	public void reset() { active = false; startAt = 0; endAt = 0; testStart = 0; }

	/** 서버 없이 미리 보기: 20 → 15 까지 (약 6초) 보여 주고 사라짐 */
	public void test() { testStart = System.currentTimeMillis(); }

	private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }
	private static float easeOut(float p) { float q = 1f - clamp01(p); return 1f - q * q * q; }
	private static int a8(float a) { return Math.max(0, Math.min(255, Math.round(clamp01(a) * 255))); }

	public void draw(GuiGraphicsExtractor g, Font font, int w, int h) {
		if (!config.get().comingFx) return;
		long now = System.currentTimeMillis();
		boolean act = active; long st = startAt, en = endAt, na = numAt; int n = num;
		long ts = testStart;
		if (ts > 0) {
			long e = now - ts; int k = (int) (e / 1000);
			st = ts;
			if (k <= 5) { act = true; n = 20 - k; na = ts + k * 1000L; en = 0; }
			else { act = false; n = LAST; na = ts + 5000L; en = ts + 6000L; }
			if (e > 6000 + OUT_MS) testStart = 0;
		}
		if (st <= 0) return;
		float out = 1f;
		if (!act) {
			if (en <= 0) return;
			long oe = now - en;
			if (oe >= OUT_MS) return;
			out = 1f - oe / (float) OUT_MS;
		}
		long t = now - st;
		if (t < 0) return;

		// ---- 어두워짐: 가운데는 은은하게, 가장자리는 조금 더 (게임 화면은 계속 비쳐 보여요)
		float dark = clamp01(config.get().comingDark / 100f);
		float dim = easeOut(clamp01(t / (float) DIM_MS)) * out;
		int base = a8(dark * 0.8f * dim);
		if (base >= 4) g.fill(0, 0, w, h, base << 24);
		int ring = a8(dark * 0.05f * dim);
		if (ring >= 4) {
			float step = Math.min(w, h) * 0.05f;
			for (int i = 1; i <= 6; i++) {
				int d = Math.round(step * i);
				g.fill(0, 0, w, d, ring << 24);
				g.fill(0, h - d, w, h, ring << 24);
				g.fill(0, d, d, h - d, ring << 24);
				g.fill(w - d, d, w, h - d, ring << 24);
			}
		}

		// ---- 문구: 한 글자씩 타자 + 깜빡이는 커서
		int full = font.width(TEXT);
		float s = Math.max(1f, w * 0.33f / Math.max(1, full));
		float left = w / 2f - full * s / 2f, top = h * 0.45f - font.lineHeight * s / 2f;
		int chars = t < TYPE_START_MS ? 0 : Math.min(TEXT.length(), (int) ((t - TYPE_START_MS) / TYPE_MS) + 1);
		int ta = a8(clamp01(t / 300f) * out);
		if (chars > 0 && ta >= 4) {
			String part = TEXT.substring(0, chars);
			var pose = g.pose();
			pose.pushMatrix();
			pose.translate(left, top);
			pose.scale(s, s);
			g.text(font, part, 0, 0, (ta << 24) | 0xFFFFFF, true);
			pose.popMatrix();
		}
		if (ta >= 4 && ((now - st) / CARET_MS) % 2 == 0) {
			int cx = Math.round(left + font.width(TEXT.substring(0, chars)) * s + 1.1f * s);
			int cy = Math.round(top + 0.1f * 9f * s);
			g.fill(cx, cy, cx + Math.max(1, Math.round(0.8f * s)), cy + Math.round(8.2f * s), (ta << 24) | 0xFFFFFF);
		}

		// ---- 금색 큰 숫자: 바뀔 때 커진 채 흐리게 나타나 제자리로
		if (n > 0) {
			long ne = Math.max(0, now - na);
			float p = easeOut(ne / (float) NUM_MS);
			int ca = a8((0.55f + 0.45f * p) * clamp01(t / 300f) * out);
			if (ca >= 4) {
				String ns = String.valueOf(n);
				float sn = (h * 0.11f / 7f) * (1.16f - 0.16f * p);
				int tw = font.width(ns);
				var pose = g.pose();
				pose.pushMatrix();
				pose.translate(w / 2f, h * 0.58f - font.lineHeight * sn / 2f);
				pose.scale(sn, sn);
				g.text(font, ns, -tw / 2, 0, (ca << 24) | GOLD, true);
				pose.popMatrix();
			}
		}
	}
}
