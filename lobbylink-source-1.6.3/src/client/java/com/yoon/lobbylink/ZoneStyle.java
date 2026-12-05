package com.yoon.lobbylink;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.Locale;

/**
 * 구역 이름을 화면에 띄울 때의 모양. 사이트(어드민 → 구역 효과음 → 마크 화면 이름 스타일)에서 정한 값이
 * 구역에 들어갈 때 서버가 보내 주는 {"t":"zone", "style":{…}} 로 와요. (마인크래프트 클래스를 쓰지 않는 순수 자바 → 게임 없이도 시험 가능)
 */
public final class ZoneStyle {
	public enum Anim { FADE, SLIDE, ZOOM, TYPEWRITER, NONE }
	public enum Line { UNDERLINE, BOX, BRACKETS, NONE }

	public final Anim anim;        // 등장 효과
	public final Line line;        // 줄/테두리
	public final String font;      // 글꼴 id (예: minecraft:default, minecraft:uniform, mypack:title)
	public final int color;        // 글자 색 0xRRGGBB
	public final int lineColor;    // 줄/테두리 색 0xRRGGBB
	public final double size;      // 크기 배율(%) 50~200
	public final double seconds;   // 완전히 보이는 시간(초) 1~10
	public final int y;            // 화면 위에서부터 위치(%) 5~60
	public final boolean shadow;
	public final boolean bold;

	public static final ZoneStyle DEFAULT = new ZoneStyle(Anim.FADE, Line.UNDERLINE, "minecraft:default", 0xFFFFFF, 0xE8E0C0, 100, 3.0, 20, true, false);

	public ZoneStyle(Anim anim, Line line, String font, int color, int lineColor, double size, double seconds, int y, boolean shadow, boolean bold) {
		this.anim = anim; this.line = line; this.font = font; this.color = color; this.lineColor = lineColor;
		this.size = clamp(size, 50, 200); this.seconds = clamp(seconds, 1, 10); this.y = (int) clamp(y, 5, 60);
		this.shadow = shadow; this.bold = bold;
	}

	/** 서버 스타일이 없을 때(또는 내 설정을 쓸 때)의 기본 모양 — 보이는 시간만 내 설정을 따름 */
	public static ZoneStyle local(double seconds) {
		ZoneStyle d = DEFAULT;
		return new ZoneStyle(d.anim, d.line, d.font, d.color, d.lineColor, d.size, seconds, d.y, d.shadow, d.bold);
	}

	/** 서버가 보낸 JSON → 모양. 빠졌거나 이상한 값은 fallback 의 값을 씀 (서버가 이미 검증하지만 모드도 한 번 더 지킴) */
	public static ZoneStyle fromJson(JsonObject o, ZoneStyle fallback) {
		ZoneStyle f = fallback == null ? DEFAULT : fallback;
		if (o == null) return f;
		return new ZoneStyle(
			enumOf(Anim.class, str(o, "anim"), f.anim),
			enumOf(Line.class, str(o, "line"), f.line),
			fontOf(str(o, "font"), f.font),
			rgb(str(o, "color"), f.color),
			rgb(str(o, "lineColor"), f.lineColor),
			num(o, "size", f.size), num(o, "seconds", f.seconds), (int) Math.round(num(o, "y", f.y)),
			bool(o, "shadow", f.shadow), bool(o, "bold", f.bold));
	}

	private static String str(JsonObject o, String k) {
		JsonElement e = o.get(k);
		return e != null && e.isJsonPrimitive() ? e.getAsString() : null;
	}
	private static double num(JsonObject o, String k, double d) {
		JsonElement e = o.get(k);
		try { return e != null && e.isJsonPrimitive() ? e.getAsDouble() : d; } catch (Exception ex) { return d; }
	}
	private static boolean bool(JsonObject o, String k, boolean d) {
		JsonElement e = o.get(k);
		return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isBoolean() ? e.getAsBoolean() : d;
	}
	private static <E extends Enum<E>> E enumOf(Class<E> c, String v, E d) {
		if (v == null) return d;
		try { return Enum.valueOf(c, v.trim().toUpperCase(Locale.ROOT)); } catch (Exception e) { return d; }
	}
	private static int rgb(String v, int d) {
		if (v == null || !v.matches("#[0-9a-fA-F]{6}")) return d;
		return Integer.parseInt(v.substring(1), 16);
	}
	private static String fontOf(String v, String d) {
		return v != null && v.trim().toLowerCase(Locale.ROOT).matches("[a-z0-9_.-]+:[a-z0-9_./-]{1,60}") ? v.trim().toLowerCase(Locale.ROOT) : d;
	}
	private static double clamp(double v, double lo, double hi) { return Double.isNaN(v) ? lo : Math.max(lo, Math.min(hi, v)); }
}
