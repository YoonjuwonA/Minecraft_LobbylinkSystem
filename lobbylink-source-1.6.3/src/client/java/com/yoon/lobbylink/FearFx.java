package com.yoon.lobbylink;

import com.google.gson.JsonObject;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundEvents;

import java.util.Random;
import java.util.function.Supplier;

/**
 * 공포 연출 — 엔티티가 가까워질수록 심장 소리가 빨라지고 화면 노이즈가 심해져요. (생존자에게만 · 서버가 1초마다 거리를 알려 줌)
 *  · 심장 소리: 마인크래프트 기본 효과음(워든의 심장 소리)을 쓰고, 가까울수록 박동 간격이 짧아지고 소리가 커지고 높아져요
 *  · 화면: 가장자리가 어두워지고(비네트) · 색이 바래고(흐린 막) · 지글거리는 노이즈 알갱이 + 색 얼룩 + 가로 줄이 늘어나요. 박동할 때마다 화면이 살짝 번쩍해요
 *  · 값이 갑자기 바뀌지 않도록 부드럽게 따라가고, 서버 신호가 끊기면 서서히 사라져요
 * 켜고 끄기 · 소리 크기 · 노이즈 세기: /lobbylink fear on|off · volume <0~100> · noise <0~100> · test(12초짜리 미리보기)
 */
public final class FearFx {
	private static final long STALE_MS = 2800;       // 서버 신호가 이보다 오래 없으면 멀어진 것으로 봄
	private static final double NEAREST = 3.0;       // 이 거리(m) 이내면 최대

	private final Supplier<LobbyConfig> config;
	private volatile double dist = -1, range = 40;
	private volatile long distAt = 0;
	private volatile long testStart = 0;

	private double level = 0;                        // 지금 보여 주는 세기 0~1 (목표를 부드럽게 따라감)
	private long lastTick = 0, nextBeat = 0, lastBeat = 0;
	private double beatSec = 1.1;                    // 마지막 박동 간격 (화면의 '두근 · 두근' 모양에 씀)

	private final boolean prey;   // true = 엔티티용 '사냥감 감각' (낮고 조용한 맥박 + 약한 붉은 가장자리, 노이즈 없음) / false = 생존자용 공포 연출

	public FearFx(Supplier<LobbyConfig> config) { this(config, false); }
	public FearFx(Supplier<LobbyConfig> config, boolean prey) { this.config = config; this.prey = prey; }

	/** {"t":"heartbeat","dist":12.3,"range":40} — dist 가 -1 이면 범위 밖 (네트워크 스레드) */
	public void onMessage(JsonObject o) {
		double d = o.has("dist") && o.get("dist").isJsonPrimitive() ? o.get("dist").getAsDouble() : -1;
		double r = o.has("range") && o.get("range").isJsonPrimitive() ? o.get("range").getAsDouble() : 40;
		range = Math.max(10, Math.min(200, r));
		dist = d;
		distAt = System.currentTimeMillis();
	}

	public void reset() { dist = -1; distAt = 0; testStart = 0; level = 0; }

	/** 12초 동안 멀리서 가까이 다가오는 상황을 흉내 내서 보여 줌 (서버 없이도 됨) */
	public void test() { testStart = System.currentTimeMillis(); }

	/** 지금 목표 세기 0~1 */
	private double target(long now, boolean context) {
		long ts = testStart;
		if (ts > 0) {
			double t = (now - ts) / 1000.0;
			if (t < 12.0) return Math.min(1.0, t / 10.0);
			testStart = 0;
		}
		if (!(prey ? config.get().entityCue : config.get().fearFx) || !context) return 0;
		double d = dist;
		if (d < 0 || now - distAt > STALE_MS) return 0;
		double r = Math.max(NEAREST + 5, range);
		double x = Math.max(0, Math.min(1, (r - d) / (r - NEAREST)));
		return Math.pow(x, 1.25);
	}

	/** 게임 틱(20Hz)마다: 세기를 목표에 맞추고, 박동 때가 되면 심장 소리를 냄. context = 지금 살아 있는 생존자로 게임 중인지 */
	public void tick(Minecraft mc, boolean context) {
		long now = System.currentTimeMillis();
		double dt = lastTick == 0 ? 0.05 : Math.min(0.25, (now - lastTick) / 1000.0);
		lastTick = now;
		double tg = target(now, context);
		double rate = tg > level ? 1.3 : 0.55;   // 다가올 때는 빨리, 멀어질 때는 천천히 가라앉음
		if (level < tg) level = Math.min(tg, level + rate * dt);
		else level = Math.max(tg, level - rate * dt);
		if (level < 0.02) { level = tg < 0.02 ? 0 : level; nextBeat = 0; return; }
		if (mc.player == null) return;

		LobbyConfig c = config.get();
		if (c.fearVolume <= 0) return;
		if (nextBeat == 0) nextBeat = now;
		if (now >= nextBeat) {
			beatSec = prey ? 1.8 - 1.0 * level : 1.15 - 0.75 * level;   // 생존자: 멀리서 1.15초 → 바로 앞에서 0.4초 / 엔티티: 1.8초 → 0.8초 (느리고 묵직하게)
			lastBeat = now;
			nextBeat = now + Math.round(beatSec * 1000);
			float vol = (float) (prey ? (0.10 + 0.35 * level) * (c.fearVolume / 100.0) : (0.25 + 0.75 * level) * (c.fearVolume / 100.0));
			float pitch = (float) (prey ? 0.5 + 0.2 * level : 0.85 + 0.5 * level);
			mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WARDEN_HEARTBEAT, pitch, Math.min(1f, vol)));
		}
	}

	/** 박동할 때마다 번쩍 (두근 · 두근 두 번) 0~1 */
	private double pulse(long now) {
		if (lastBeat == 0) return 0;
		double t = (now - lastBeat) / 1000.0;
		double dubAt = Math.min(0.2, beatSec * 0.35);
		double p = Math.exp(-t / 0.11);
		if (t > dubAt) p = Math.max(p, 0.7 * Math.exp(-(t - dubAt) / 0.11));
		return p;
	}

	public boolean visible() { return level >= 0.02; }

	/** 화면 위에 덧그리기 (게임 HUD 글자보다 먼저 그려서 글자는 선명하게 남도록) */
	public void draw(GuiGraphicsExtractor g, int w, int h) {
		double L = level;
		if (L < 0.02) return;
		LobbyConfig c = config.get();
		double k = prey ? 1.0 : Math.max(0, Math.min(1, c.fearNoise / 100.0));
		if (k <= 0) return;
		long now = System.currentTimeMillis();
		double P = pulse(now);
		Random rnd = new Random(now / 45);   // 45ms 마다 모양이 바뀌어 지글거림 (한 번 정한 동안은 같은 모양)

		// 1) 색이 바랜 흐린 막 (영상처럼 뿌옇게)
		int hazeA = prey ? 0 : (int) Math.round(Math.pow(L, 1.4) * 0.22 * k * 255);
		if (hazeA >= 4) g.fill(0, 0, w, h, (hazeA << 24) | 0x9AA2B4);

		// 2) 가장자리 어둡게 (비네트) — 박동 때 더 짙어지고 붉은 기가 돌아요
		int bands = 11;
		int step = Math.max(3, (int) Math.round(Math.min(w, h) * 0.03));
		double base = prey ? Math.min(0.5, (0.06 + 0.22 * L + 0.2 * P * L) * (0.4 + 0.6 * k)) : Math.min(0.95, (0.25 + 0.6 * L + 0.3 * P * L) * (0.4 + 0.6 * k));
		int red = prey ? (int) Math.round(Math.min(150, 40 + 130 * P * L)) : (int) Math.round(Math.min(110, 12 + 120 * P * L));
		for (int i = 0; i < bands; i++) {
			int a = (int) Math.round(255 * base * Math.pow(1.0 - i / (double) bands, 1.8));
			if (a < 4) continue;
			int col = (a << 24) | (red << 16) | (red / 8 << 8) | red / 8;
			int x0 = i * step, y0 = i * step, x1 = w - i * step, y1 = h - i * step;
			if (x0 >= x1 || y0 >= y1) break;
			g.fill(x0, y0, x1, Math.min(y1, y0 + step), col);                        // 위
			g.fill(x0, Math.max(y0, y1 - step), x1, y1, col);                         // 아래
			g.fill(x0, y0 + step, Math.min(x1, x0 + step), y1 - step, col);           // 왼쪽
			g.fill(Math.max(x0, x1 - step), y0 + step, x1, y1 - step, col);           // 오른쪽
		}

		if (!prey) staticNoise(g, w, h, L, k, now);   // 엔티티용 감각은 노이즈 없이 가장자리만 (시야를 방해하지 않게)
	}

	/** 지글거리는 화면 노이즈 (색 얼룩 · 알갱이 · 가로 줄 · 찢어짐). L = 세기 0~1, k = 노이즈 배율 0~1. 긴급 이벤트 경고 화면도 같이 씀 */
	static void staticNoise(GuiGraphicsExtractor g, int w, int h, double L, double k, long now) {
		Random rnd = new Random(now / 45);
		// 3) 색 얼룩 (영상의 보라 · 파랑 번짐)
		int[] tint = { 0x7A5AC8, 0x5A8CE0, 0xC05050, 0x8890A0 };
		int blots = (int) Math.round(L * L * 20 * k);
		for (int i = 0; i < blots; i++) {
			int bw = 10 + rnd.nextInt(Math.max(1, (int) (w * 0.12))), bh = 6 + rnd.nextInt(Math.max(1, (int) (h * 0.08)));
			int bx = rnd.nextInt(Math.max(1, w)) - bw / 2, by = rnd.nextInt(Math.max(1, h)) - bh / 2;
			int a = 10 + (int) (rnd.nextInt(26) * (0.4 + L));
			g.fill(Math.max(0, bx), Math.max(0, by), Math.min(w, bx + bw), Math.min(h, by + bh), (a << 24) | tint[rnd.nextInt(tint.length)]);
		}

		// 4) 노이즈 알갱이 (TV 지글거림)
		int grains = (int) Math.round(Math.pow(L, 1.15) * 1200 * k);
		for (int i = 0; i < grains; i++) {
			int gx = rnd.nextInt(Math.max(1, w)), gy = rnd.nextInt(Math.max(1, h));
			int s = rnd.nextInt(5) == 0 ? 2 : 1;
			int v = 110 + rnd.nextInt(146);
			int a = 22 + (int) (rnd.nextInt(80) * L);
			g.fill(gx, gy, Math.min(w, gx + s), Math.min(h, gy + s), (a << 24) | (v << 16) | (v << 8) | v);
		}

		// 5) 가로 줄 · 찢어짐 (가까울수록 자주)
		if (L > 0.3) {
			int lines = 1 + (int) (L * 4 * k);
			for (int i = 0; i < lines; i++) {
				if (rnd.nextDouble() > 0.35 + 0.5 * L) continue;
				int ly = rnd.nextInt(Math.max(1, h));
				g.fill(0, ly, w, Math.min(h, ly + 1 + rnd.nextInt(2)), ((40 + rnd.nextInt(70)) << 24) | 0xD8DCE8);
			}
		}
		if (L > 0.65 && rnd.nextDouble() < 0.35 * L) {
			int ty = rnd.nextInt(Math.max(1, h)), th = 6 + rnd.nextInt(Math.max(1, h / 12));
			g.fill(0, ty, w, Math.min(h, ty + th), ((14 + rnd.nextInt(18)) << 24) | 0xFFFFFF);
		}
	}
}
