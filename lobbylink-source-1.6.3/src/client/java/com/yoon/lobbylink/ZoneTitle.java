package com.yoon.lobbylink;

import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

/**
 * 구역 효과음 구역에 들어가면 화면 위쪽에 구역 이름을 띄움 (서버가 {"t":"zone","name":"…","style":{…}} 로 알려 줄 때).
 * 모양(등장 효과 · 줄/테두리 · 글꼴 · 색 · 크기 · 위치 · 시간)은 사이트 어드민에서 정한 {@link ZoneStyle} 을 그대로 따라요.
 *  · 마인크래프트 기본 제목(/title)을 쓰지 않고 따로 그려서, 서버가 쓰는 제목과 겹치지 않아요.
 *  · 새 이름이 오면 처음부터 다시. 마인크래프트 기본 HUD 에 끼워 넣은 것이라 F1(화면 숨기기)을 켜면 같이 숨겨져요.
 */
public final class ZoneTitle {
	private static final long FADE_IN_MS = 450, FADE_OUT_MS = 900, TYPE_MS = 800, LINE_MS = 700;
	private static volatile String name = "";
	private static volatile ZoneStyle style = ZoneStyle.DEFAULT;
	private static volatile long startMs = 0;

	private ZoneTitle() {}

	public static void register() {
		HudElementRegistry.attachElementAfter(VanillaHudElements.TITLE_AND_SUBTITLE,
			Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "zone_title"), ZoneTitle::draw);
	}

	/** 어느 스레드에서 불러도 안전 (그릴 때 현재 값을 읽어 감) */
	public static void show(String text, ZoneStyle s) {
		if (text == null || text.isBlank()) return;
		style = s == null ? ZoneStyle.DEFAULT : s;
		name = text;
		startMs = System.currentTimeMillis();
	}

	/** 가장 최근에 쓴 모양 (/lobbylink zonetitle test 가 사이트에서 받은 모양으로 보여 주기 위해) */
	public static ZoneStyle lastStyle() { return style; }

	private static float easeOut(float p) { float q = 1f - Math.max(0f, Math.min(1f, p)); return 1f - q * q * q; }

	private static void draw(GuiGraphicsExtractor g, DeltaTracker delta) {
		String text = name;
		ZoneStyle s = style;
		if (text.isEmpty()) return;
		boolean none = s.anim == ZoneStyle.Anim.NONE;
		long inMs = none ? 0 : FADE_IN_MS, outMs = none ? 0 : FADE_OUT_MS, hold = Math.round(s.seconds * 1000), total = inMs + hold + outMs;
		long el = System.currentTimeMillis() - startMs;
		if (el < 0 || el > total) return;

		// 보이는 정도(알파): 효과 없음=계속 100%, 한 글자씩=처음부터 보이고 끝에서만 사라짐, 그 밖에는 서서히
		boolean fadeIn = s.anim != ZoneStyle.Anim.NONE && s.anim != ZoneStyle.Anim.TYPEWRITER;
		float a = 1f;
		if (fadeIn && el < inMs) a = el / (float) inMs;
		if (el > inMs + hold) a = 1f - (el - inMs - hold) / (float) outMs;
		if (a < 0.03f) return;
		int alpha = Math.max(4, Math.min(255, Math.round(a * 255)));   // 알파가 너무 작으면 마인크래프트가 불투명으로 그려서 최소 4

		float p = inMs > 0 ? Math.min(1f, el / (float) inMs) : 1f, e = easeOut(p);
		float scaleMul = s.anim == ZoneStyle.Anim.ZOOM ? 1f + (1f - e) * 0.8f : 1f;          // 커지며 등장: 1.8배 → 1배
		float dy = s.anim == ZoneStyle.Anim.SLIDE ? -(1f - e) * 14f : 0f;                      // 위에서 내려옴: 14픽셀 위 → 제자리

		Minecraft mc = Minecraft.getInstance();   // F1(화면 숨기기)일 때는 마인크래프트가 HUD 전체를 안 그려서 따로 확인하지 않아도 돼요
		Font font = mc.font;
		Style st = Style.EMPTY.withColor(s.color);
		if (s.bold) st = st.withBold(true);
		Identifier fid = Identifier.tryParse(s.font);
		if (fid != null) st = st.withFont(new FontDescription.Resource(fid));
		if (s.shadow) st = st.withShadowColor(((alpha / 2) << 24) | 0x000000); else st = st.withShadowColor(0);
		MutableComponent full = Component.literal(text).withStyle(st);

		int width = g.guiWidth(), height = g.guiHeight();
		float scale = Math.max(1.6f, Math.min(3.2f, width / 300f)) * (float) (s.size / 100.0);
		int tw = font.width(full), lh = font.lineHeight, x0 = -tw / 2;
		int rgba = (alpha << 24) | s.color, lineRgba = (Math.max(4, Math.round(alpha * 0.85f)) << 24) | s.lineColor;

		MutableComponent shown = full;
		if (s.anim == ZoneStyle.Anim.TYPEWRITER) {   // 한 글자씩 (왼쪽에서 오른쪽으로)
			int cps = text.codePointCount(0, text.length());
			int n = (int) Math.ceil(cps * Math.min(1f, el / (float) TYPE_MS));
			shown = Component.literal(text.substring(0, text.offsetByCodePoints(0, Math.min(cps, n)))).withStyle(st);
		}

		var pose = g.pose();
		pose.pushMatrix();
		pose.translate(width / 2f, height * (s.y / 100f) + dy);
		pose.scale(scale * scaleMul, scale * scaleMul);
		pose.translate(0f, -lh / 2f);   // 글자 가운데를 중심으로 (커지는 효과가 가운데에서 퍼지도록)
		g.text(font, shown, x0, 0, rgba, s.shadow);

		float lp = none ? 1f : Math.min(1f, el / (float) LINE_MS);   // 줄이 가운데에서 양옆으로 펼쳐짐
		switch (s.line) {
			case UNDERLINE -> {
				int half = Math.round((tw / 2f + 16) * easeOut(lp));
				if (half > 0) g.fill(-half, lh + 3, half, lh + 4, lineRgba);
			}
			case BOX -> {   // 글자 둘레 테두리 상자 (가로로 펼쳐짐)
				int px = 8, py = 4, half = Math.round((tw / 2f + px) * easeOut(lp)), top = -py, bot = lh + py - 1;
				if (half > 0) {
					g.fill(-half, top, half, top + 1, lineRgba);
					g.fill(-half, bot, half, bot + 1, lineRgba);
					g.fill(-half, top, -half + 1, bot + 1, lineRgba);
					g.fill(half - 1, top, half, bot + 1, lineRgba);
				}
			}
			case BRACKETS -> {   // 양옆 꺾쇠 「 」
				int gap = 10, top = -4, bot = lh + 3, len = 5, off = Math.round((1f - easeOut(lp)) * 10f);
				int xl = -tw / 2 - gap - off, xr = tw / 2 + gap + off;
				g.fill(xl, top, xl + 1, bot, lineRgba); g.fill(xl, top, xl + len, top + 1, lineRgba); g.fill(xl, bot - 1, xl + len, bot, lineRgba);
				g.fill(xr - 1, top, xr, bot, lineRgba); g.fill(xr - len, top, xr, top + 1, lineRgba); g.fill(xr - len, bot - 1, xr, bot, lineRgba);
			}
			case NONE -> { }
		}
		pose.popMatrix();
	}
}
