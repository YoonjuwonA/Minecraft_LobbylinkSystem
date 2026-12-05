package com.yoon.lobbylink;

import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/**
 * 캐릭터 모션('L을 가져가') — 사이트(public/skin3d.js)의 같은 모션을 인 게임 캐릭터에 입히고, 음원(take_l.ogg)을 같이 틀어요.
 *  · 내가 시작하면: 화면이 3인칭으로 바뀌고(끝나면 원래대로), 모션 + 음악이 나와요. 움직이거나 웅크리면 멈춰요.
 *  · 로비 서버를 거쳐서 같은 월드에 있는 다른 모드 사용자에게도 보이고 들려요 (멀수록 작게, 32칸 밖은 안 들림).
 *  · 서버는 상점에서 '모션: L을 가져가'를 산 사람만 시작하게 해 줘요.
 * 모든 상태 변경은 게임 스레드에서만 해요 (서버 메시지도 mc.execute 로 넘겨서 처리).
 */
public final class Emotes {
	public static final String ID = "takel";
	/** 음원 길이(초). 이 시간이 지나면 모션도 같이 끝나요 */
	public static final double SONG_SEC = 12.88;
	private static final Identifier SOUND_ID = Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "emote.takel");
	/** Let's Groove Tonight 노래 길이(초, 5분 14.86초) — 노래가 끝나면 두 춤도 같이 끝나요 */
	public static final double GROOVE_SEC = 314.8;
	private static final Identifier GROOVE_SOUND_ID = Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "emote.groove");
	private static final Identifier UFO_SOUND_ID = Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "emote.ufo");   // UFO 납치 효과음 (8.1초, 10초 주기마다 다시)
	private static final double HEARD_RANGE = 32.0;
	/** 이 거리(칸) 안에서 같은 모션이 이미 나오고 있으면 그 박자를 따라가고 음악을 또 틀지 않아요 */
	private static final double SYNC_RANGE = 16.0;

	private Emotes() {}

	// ------------------------------------------------------------------ 모션 목록 (이모트 휠에 이 순서대로 나와요)

	/** 모션 하나: 서버와 주고받는 id · 휠에 보이는 이름/설명 · 길이(초) · 시간 → 자세 · 음악 여부 */
	public record Def(String id, String name, String hint, double durSec, java.util.function.DoubleFunction<Pose> pose, boolean music) {}

	/** 끝없이 이어지는 모션의 길이 (움직이거나 웅크리거나 다시 고르면 멈춰요) */
	private static final double FOREVER = 3600.0;
	public static final List<Def> DEFS = List.of(
		new Def("takel", "L을 가져가", "음악 + 옆차기 점프", SONG_SEC, Emotes::takeL, true),
		new Def("shaco", "샤코의 춤", "지렁이 춤 — 엎드려서 몸을 파도처럼", FOREVER, Emotes::shacoWave, false),
		new Def("tantrum", "떼쓰기", "바닥에 누워 버둥버둥", FOREVER, Emotes::tantrum, false),
		new Def("spin", "빙글빙글", "두 팔을 벌리고 팽그르르", FOREVER, Emotes::spin, false),
		new Def("dance", "댄스", "리듬에 맞춰 신나게", FOREVER, Emotes::dance, false),
		new Def("flap", "꼬꼬 날갯짓", "두 팔을 파닥파닥", FOREVER, Emotes::flap, false),
		new Def("penguin", "펭귄 댄스", "club penguin dance", FOREVER, Emotes::penguin, false),
		new Def("robot", "로봇 춤", "뚝뚝 끊기는 동작", FOREVER, Emotes::robot, false),
		new Def("victory", "승리 포즈", "한 팔을 번쩍", FOREVER, Emotes::victory, false),
		new Def("ufo", "UFO 납치", "빛줄기에 끌려 떠오르며 버둥버둥", FOREVER, Emotes::ufo, false),
		new Def("groove_l", "Let's Groove (왼쪽)", "노래 + 왼쪽 댄서 — 무릎 통통, 팔꿈치 접어 휘휘", GROOVE_SEC, Emotes::grooveL, true),
		new Def("groove_r", "Let's Groove (오른쪽)", "노래 + 오른쪽 댄서 — 숙이고 펌프질", GROOVE_SEC, Emotes::grooveR, true)
	);

	public static Def def(String id) {
		for (Def d : DEFS) if (d.id().equals(id)) return d;
		return null;
	}

	// ------------------------------------------------------------------ 자세 (사이트의 skin3d.js 모션을 그대로 옮김)

	/** 한 순간의 자세. 각도는 라디안, bob 은 위로 올라간 픽셀 수. 부호는 사이트(y 가 위쪽) 기준이고 apply() 에서 마크 모델에 맞게 바꿔요 */
	public static final class Pose {
		public double bob, sx, tilt, lean, twist;   // sx: 좌우로 옮겨 간 픽셀 수
		/** 눕기: lie −1(엎드림)~0(서 있음)~+1(등을 대고 누움), lift 누운 채 몸 전체를 띄운 높이(픽셀), spin 바닥에서 빙글 도는 각도 */
		public double lie, lift, spin;
	/** UFO 납치: UFO 가운데 위치(발바닥 기준 칸 · 월드 방향)와 빔 세기(0~1). hasUfo 가 참일 때만 */
	public double ux, uy, uz, beam;
	public boolean hasUfo;
		public double hx, hy, hz;
		public double rax, raz, lax, laz, rlx, rlz, llx, llz;
		/** 꺾이는 모션: 팔꿈치(앞뒤 rae · lae, 옆 raez · laez) · 무릎(rle · lle) 각도. hasBend 가 참이면 BendFx 가 꺾이는 팔다리를 그려요 */
		public double rae, raez, lae, laez, rle, lle;
		public boolean hasBend;
	}

	/**
	 * 샤코의 춤 (지렁이 춤 'The Worm', 0.95초 반복): 엎드려서 몸을 파도처럼 움직여요.
	 * 가슴이 번쩍 들렸다(팔을 쭉 펴 코브라 자세) → 가슴이 내려가며 엉덩이가 올라오고 → 엉덩이가 내려가며 다리가 위로 들리고 → 다리가 떨어지며 다시 가슴이 들려요.
	 * 가슴(lean) → 엉덩이(lift) → 다리(rlx/llx) 순서로 같은 물결이 한 박자씩 늦게 지나가요. lie 가 음수면 엎드림.
	 * ※ public/skin3d.js 의 shacoWave 와 같은 식이에요 — 바꾸면 둘 다 맞춰 주세요.
	 */
	static Pose shacoWave(double t) {
		double k = Math.max(0, Math.min(1, t / 0.3)), a = k * k * (3 - 2 * k), u = t * 2 * Math.PI / 0.95;   // a: 엎드리는 정도 (0.3초 동안 0 → 1)
		double head = 0.5 + 0.5 * Math.sin(u + 1.2), chest = 0.5 + 0.5 * Math.sin(u), hips = 0.5 + 0.5 * Math.sin(u - 1.3), legs = 0.5 + 0.5 * Math.sin(u - 2.6);
		double lean = a * (0.35 - 1.3 * chest), headX = a * (0.55 - 1.65 * head), arm = -2.9 * a - lean + headX;   // 팔은 앞으로 쭉 뻗은 채 머리와 똑같이 위아래로 따라가요 (몸이 젖혀진 만큼 보정)
		double legR = 0.5 + 0.5 * Math.sin(u + 0.95), legL = 0.5 + 0.5 * Math.sin(u + 1.45);   // 두 다리를 살짝 어긋나게 → 한쪽씩 먼저 차올라 꿈틀거려요
		Pose o = new Pose();
		o.lie = -a; o.lift = a * 5 * hips; o.lean = lean;
		o.tilt = a * 0.16 * Math.sin(u + 0.4); o.twist = a * 0.14 * Math.sin(u - 0.6);   // 몸통이 파도 따라 옆으로 휘고 비틀려요
		o.hx = headX; o.hz = a * 0.15 * Math.sin(u + 0.4);   // 머리가 물결의 맨 앞: 가슴보다 먼저 들리고 먼저 숙여요
		o.rax = arm; o.raz = -a * (0.2 + 0.12 * chest); o.lax = arm; o.laz = a * (0.2 + 0.12 * chest);
		o.rlx = a * (-0.85 + 1.05 * legR); o.rlz = -a * (0.05 + 0.25 * legR);
		o.llx = a * (-0.85 + 1.05 * legL); o.llz = a * (0.05 + 0.25 * legL);		return o;
	}

	/**
	 * 떼쓰기 (0.7초 반복): 털썩 바닥에 드러누워(0.35초) 등을 대고 버둥거려요.
	 * 윗몸이 옆으로 휘고(tilt) 다리는 한 박자 늦게 같은 쪽으로 쓸려 몸이 S 자로 물결치고, 엉덩이가 통통 들리고, 팔다리는 허공에서 버둥거리고, 몸은 바닥에서 살짝 빙글 돌아요.
	 * ※ public/skin3d.js 의 tantrum 과 같은 식이에요 — 바꾸면 둘 다 맞춰 주세요.
	 */
	static Pose tantrum(double t) {
		double k = Math.max(0, Math.min(1, t / 0.35)), a = k * k * (3 - 2 * k), w = t * 9;   // a: 드러눕는 정도 (0.35초 동안 0 → 1)
		double s = Math.sin(w);
		Pose o = new Pose();
		o.lie = a; o.lift = a * 1.6 * Math.abs(s); o.spin = a * 0.55 * Math.sin(w / 2);
		o.tilt = a * 0.35 * s; o.lean = a * (0.18 + 0.2 * Math.sin(w + 1.57));
		o.hz = -0.4 * a * Math.sin(w - 0.8); o.hx = -0.2 * a;
		o.rax = -(1.35 + 0.5 * a * Math.sin(w + 1.0)); o.raz = -(0.3 + 0.4 * a * Math.sin(w + 2.0));
		o.lax = -(1.35 - 0.5 * a * Math.sin(w + 1.0)); o.laz = 0.3 - 0.4 * a * Math.sin(w + 2.0);
		o.rlx = -(0.9 + 0.5 * a * s) * a; o.rlz = a * 0.45 * Math.sin(w - 1.2);
		o.llx = -(0.9 - 0.5 * a * s) * a; o.llz = a * 0.45 * Math.sin(w - 1.2);
		return o;
	}

	/** L을 가져가 (0.8초 반복): 오른손은 머리 쪽으로, 왼손은 다리 쪽으로 고정하고 0.4초마다 왼발 → 오른발 순서로 옆으로 차며 통통 점프 */
	static Pose takeL(double t) {
		double tt = ((t % 0.8) + 0.8) % 0.8;
		double p = tt / 0.4;
		boolean left = p < 1;
		double f = left ? p : p - 1;
		double hop = Math.sin(f * Math.PI);
		double kick = 0.95 * hop;
		Pose o = new Pose();
		o.bob = 1.8 * hop;
		o.tilt = (left ? 0.1 : -0.1) * hop;
		o.hx = -0.08;
		o.rax = -2.2; o.raz = 0.45;
		o.lax = -0.1; o.laz = -0.12;
		if (left) { o.llx = -0.1 * hop; o.llz = kick; }
		else { o.rlx = -0.1 * hop; o.rlz = -kick; }
		return o;
	}

	// ------------------------------------------------------------------ 그 밖의 특별 모션 (public/skin3d.js 의 같은 이름 모션을 그대로 옮김 — 바꾸면 둘 다 맞춰 주세요)

	/** 주기 per 초 중 처음 dur 초 동안 0→1→0 */
	private static double bump(double t, double per, double dur) { double p = ((t % per) + per) % per; return p < dur ? Math.sin(p / dur * Math.PI) : 0; }

	/** 빙글빙글: 두 팔을 벌리고 제자리에서 팽그르르 */
	static Pose spin(double t) {
		Pose o = new Pose();
		o.spin = t * 4; o.bob = 0.3 * Math.sin(t * 4); o.raz = -1.35; o.laz = 1.35;
		return o;
	}

	/** 댄스: 리듬에 맞춰 통통 · 좌우로 흔들며 두 팔을 번쩍 */
	static Pose dance(double t) {
		double w = t * 6, s = Math.sin(w), h = Math.sin(w / 2);
		Pose o = new Pose();
		o.bob = Math.abs(s) * 1.4; o.sx = h * 1.2; o.twist = h * 0.35; o.tilt = h * 0.08; o.hz = h * 0.2;
		o.raz = -(1.9 + s * 0.6); o.rax = -0.3; o.laz = 1.9 - s * 0.6; o.lax = -0.3;
		o.rlx = s * 0.3; o.llx = -s * 0.3;
		return o;
	}

	/** 꼬꼬 날갯짓: 두 팔을 파닥파닥, 닭처럼 */
	static Pose flap(double t) {
		double f = 1.5 + Math.sin(t * 14) * 0.7, s = Math.sin(t * 7);
		Pose o = new Pose();
		o.bob = 0.5 * Math.abs(s); o.hx = s * 0.2; o.raz = -f; o.laz = f; o.rlx = s * 0.4; o.llx = -s * 0.4;
		return o;
	}

	/** 승리 포즈: 한 팔을 높이 들어 올리는 우승 자세 */
	static Pose victory(double t) {
		Pose o = new Pose();
		o.twist = -0.15; o.bob = 0.3 * Math.sin(t * 2); o.hx = -0.2; o.hy = 0.25;
		o.raz = -0.5; o.rax = 0.2; o.laz = 2.9 - 0.35 * bump(t, 2, 0.5) + Math.sin(t * 3) * 0.05;
		return o;
	}

	private static double smooth01(double x) { x = Math.max(0, Math.min(1, x)); return x * x * (3 - 2 * x); }

	/**
	 * UFO 납치 (10초 반복): ① UFO 가 옆에서 날아와 머리 위에 멈추고(1초) ② 초록 빔을 쏘면(0.9~1.4초) 깜짝 놀라 ③ 두 팔을 번쩍 든 채 빔을 타고 떠올라(1.3~3.9초)
	 * ④ 허공에서 빙글빙글 돌며 버둥거리다가 ⑤ 8.4초부터 천천히 내려오고 빔이 꺼지면 UFO 가 날아가요. UFO · 빔은 파티클로 그려요(tickUfo).
	 * ※ public/skin3d.js 의 ufo 와 같은 식이에요 — 바꾸면 둘 다 맞춰 주세요.
	 */
	static Pose ufo(double t) {
		t = ((t % 10) + 10) % 10;
		double arr = smooth01(t), beam = smooth01((t - 0.9) / 0.5) * (1 - smooth01((t - 8.6) / 0.4));
		double L = smooth01((t - 1.3) / 2.6) * (1 - smooth01((t - 8.4) / 1.0));        // 떠오른 정도
		double act = smooth01((t - 0.8) / 0.6) * (1 - smooth01((t - 9.2) / 0.6));      // 버둥거리는 정도
		double away = Math.max(1 - arr, smooth01((t - 9.0) / 0.9));                      // 0 = UFO 가 머리 위, 1 = 멀리
		Pose o = new Pose();
		o.bob = L * (26 + 1.6 * Math.sin(t * 3)); o.spin = L * t * 1.1; o.tilt = L * 0.12 * Math.sin(t * 2.3); o.twist = L * 0.2 * Math.sin(t * 1.7); o.lean = -0.08 * L;
		o.hx = act * (-0.35 + 0.1 * Math.sin(t * 2)); o.hz = act * 0.15 * Math.sin(t * 2.9);
		o.rax = act * 0.15 * Math.sin(t * 4); o.raz = -act * (2.3 + 0.25 * Math.sin(t * 5));
		o.lax = act * 0.15 * Math.sin(t * 4 + 2); o.laz = act * (2.3 + 0.25 * Math.sin(t * 5 + 1.3));
		o.rlx = act * 0.25 * Math.sin(t * 4); o.rlz = -act * (0.18 + 0.12 * Math.sin(t * 3.1));
		o.llx = act * 0.25 * Math.sin(t * 4 + 2); o.llz = act * (0.18 + 0.12 * Math.sin(t * 3.1 + 1));
		o.hasUfo = true; o.beam = beam;
		o.ux = 70 * away + (1 - away) * 1.5 * Math.sin(t * 1.3); o.uy = 74 + 30 * away + (1 - away) * 1.2 * Math.sin(t * 2.1); o.uz = (1 - away) * 1.5 * Math.cos(t * 1.1);
		return o;
	}

	/** UFO 조종석에 앉은 외계인 고양이 (public/ufo-alien.png 를 10×11 칸으로 줄인 그림. -1 = 투명) */
	private static final int ALIEN_W = 10, ALIEN_H = 11;
	private static final int[] ALIEN = {
		-1, -1, -1, 0xBCD870, -1, -1, 0xBCD870, -1, -1, -1,
		-1, -1, -1, 0xA8C45C, -1, -1, 0xA8C45C, -1, -1, -1,
		-1, -1, -1, 0xBCCD8E, -1, -1, 0xD0DBA6, -1, -1, -1,
		-1, -1, 0xB4CC83, 0xACC473, 0xB2C978, 0xBCD284, 0xBFD286, 0xD4DFA7, -1, -1,
		0xC5D79D, 0xB2CA7F, 0x96B256, 0x9AB75E, 0x95B45B, 0xABC56E, 0xB0C874, 0xBFD183, 0xD5E0A6, -1,
		0x9FBA6F, 0x8EAF55, 0x90AF53, 0x98B65E, 0x8AAC54, 0xA1BE66, 0xB2CB79, 0xB0C879, 0xC8D995, 0xC2D79E,
		0x8CAC5F, 0x7DA248, 0x81A54B, 0x1B2E14, 0x1B2E14, 0x8DAB56, 0xADC473, 0x1B2E14, 0x1B2E14, 0xCDDDA9,
		0x75994A, 0x6B933B, 0x759C42, 0x83A84E, 0x7A9F46, 0x678535, 0x8AA250, 0xA7C270, 0xA4C16D, 0xC5DBA2,
		0x70924B, 0x618C37, 0x638D38, 0x6B9540, 0x648A38, 0x57742C, 0x5F782F, 0x95B361, 0xA5C475, 0xC4DBA8,
		-1, 0x5D8936, 0x598635, 0x5D8B39, 0x5C8637, 0x4F7229, 0x4F6F2A, 0x7DA254, 0xAAC980, 0xD0E3BA,
		0x6B8D4C, 0x537D2E, 0x4E7C2C, 0x4B7A2A, 0x4C7A2D, 0x517F30, 0x5A8937, 0x79A34E, 0xAAC77A, 0xD1E1AC
	};
	private static net.minecraft.core.particles.DustParticleOptions[] alienDust;
	/**
	 * UFO · 빔 그리기 (틱마다): 모델이 아니라 파티클로 — 접시 테두리 · 안쪽 고리 · 유리 지붕 · 깜빡이는 불빛, 그리고 UFO 밑에서 땅까지 초록 빔.
	 * 사이트의 UFO(가로 24칸 = 1.5블록)보다 1.5배 크게 그려요(파티클은 작아서). 길이는 칸(1/16 블록) → 블록으로 바꿔서 써요.
	 */
	private static void tickUfo(Minecraft mc, Active a, Pose p) {
		AbstractClientPlayer e = a.entity;
		if (e == null || mc.level == null) return;
		final double K = 1.5 / 16.0;   // 칸 → 블록 (1.5배 키움)
		double cx = e.getX() + p.ux / 16.0, cy = e.getY() + p.uy / 16.0, cz = e.getZ() + p.uz / 16.0;
		var lv = mc.level;
		int tick = (int) ((System.currentTimeMillis() - a.startMs) / 50);
		RandomSource r = lv.getRandom();
		var rim = new net.minecraft.core.particles.DustParticleOptions(0xC9D1DC, 0.7f);
		var hull = new net.minecraft.core.particles.DustParticleOptions(0x8F99A8, 0.7f);
		var dome = new net.minecraft.core.particles.DustParticleOptions(0x8FF5D2, 0.7f);
		var lightOn = new net.minecraft.core.particles.DustParticleOptions(0xFFF08A, 0.9f);
		for (int i = 0; i < 20; i++) {   // 접시 테두리
			double ang = i * Math.PI * 2 / 20;
			boolean light = i % 5 == 0;
			lv.addParticle(light && ((tick / 4 + i / 5) % 2 == 0) ? lightOn : rim, cx + Math.cos(ang) * 12 * K, cy + 0.02, cz + Math.sin(ang) * 12 * K, 0, 0, 0);
		}
		for (int i = 0; i < 10; i++) {   // 안쪽 고리 (윗판)
			double ang = i * Math.PI * 2 / 10 + 0.3;
			lv.addParticle(hull, cx + Math.cos(ang) * 7 * K, cy + 4 * K, cz + Math.sin(ang) * 7 * K, 0, 0, 0);
		}
		for (int i = 0; i < 6; i++) {    // 유리 지붕
			double ang = i * Math.PI * 2 / 6;
			lv.addParticle(dome, cx + Math.cos(ang) * 4 * K, cy + 6.5 * K, cz + Math.sin(ang) * 4 * K, 0, 0, 0);
		}
		lv.addParticle(dome, cx, cy + 9 * K, cz, 0, 0, 0);
		// 조종석의 외계인 고양이: 칸마다 파티클 하나. 늘 보는 사람 쪽을 향한 납작한 판 위에 놓아요 (카메라 방향 = 내 시선 방향, 앞모습 카메라면 반대)
		if (alienDust == null) {
			alienDust = new net.minecraft.core.particles.DustParticleOptions[ALIEN.length];
			for (int i = 0; i < ALIEN.length; i++) if (ALIEN[i] >= 0) alienDust[i] = new net.minecraft.core.particles.DustParticleOptions(ALIEN[i], 0.55f);
		}
		double vyaw = Math.toRadians(mc.player.getYRot() + (mc.options.getCameraType() == CameraType.THIRD_PERSON_FRONT ? 180 : 0));
		double rx = -Math.cos(vyaw), rz = -Math.sin(vyaw), cell = 0.062;   // 화면 오른쪽 방향(수평), 한 칸 크기(블록)
		double ay = cy + 7.4 * K;
		for (int gy = 0; gy < ALIEN_H; gy++) for (int gx = 0; gx < ALIEN_W; gx++) {
			var opt = alienDust[gy * ALIEN_W + gx];
			if (opt == null) continue;
			double off = (gx - (ALIEN_W - 1) / 2.0) * cell;
			lv.addParticle(opt, cx + rx * off, ay + ((ALIEN_H - 1) / 2.0 - gy) * cell, cz + rz * off, 0, 0, 0);
		}
		if (p.beam > 0.05) {   // 초록 빔: UFO 밑(위쪽, 좁음) → 땅(아래쪽, 넓음). 빔 세기에 따라 점 개수가 달라져요
			var green = new net.minecraft.core.particles.DustParticleOptions(0x4DFF7C, 0.6f);
			var core = new net.minecraft.core.particles.DustParticleOptions(0xB6FFC8, 0.5f);
			double top = cy - 3 * K, bot = e.getY() + 0.05;
			int n = (int) Math.round(22 * p.beam);
			for (int i = 0; i < n; i++) {
				double f = r.nextDouble();                       // 0 = 땅, 1 = UFO
				double y = bot + (top - bot) * f;
				double rad = (1.0 - 0.5 * f) * 12 * K * (0.55 + 0.45 * r.nextDouble());   // 땅 쪽이 더 넓은 원뿔
				double ang = r.nextDouble() * Math.PI * 2;
				boolean in = i % 3 == 0;
				double bx = e.getX() + (cx - e.getX()) * f, bz = e.getZ() + (cz - e.getZ()) * f;   // UFO 가 옆에 있으면 빔이 비스듬히
				lv.addParticle(in ? core : green, bx + Math.cos(ang) * rad * (in ? 0.5 : 1), y, bz + Math.sin(ang) * rad * (in ? 0.5 : 1), 0, 0, 0);
			}
			if (p.beam > 0.5) for (int i = 0; i < 8; i++) {   // 땅에 닿은 빛 고리
				double ang = r.nextDouble() * Math.PI * 2;
				lv.addParticle(green, e.getX() + Math.cos(ang) * 12 * K, bot, e.getZ() + Math.sin(ang) * 12 * K, 0, 0, 0);
			}
		}
	}

	/** 로봇 춤: 0.4초마다 뚝뚝 끊기는 동작 */
	static Pose robot(double t) {
		int q = (int) Math.floor(t * 2.5) % 4;
		double[] tw = { 0.3, -0.3, 0.3, -0.3 }, hy = { 0.6, -0.6, 0.6, -0.6 }, ra = { -1.57, -0.5, 0, -1.0 }, la = { 0, -1.57, -1.0, 0 };
		Pose o = new Pose();
		o.twist = tw[q]; o.hy = hy[q]; o.rax = ra[q]; o.lax = la[q];
		return o;
	}

	// 키프레임 모션: 한 장면 = [시각, spin bob sx lean twist tilt hx hy hz rax raz lax laz rlx rlz llx llz] (적지 않은 값은 0)
	private static final String[] KEYS = { "spin", "bob", "sx", "lean", "twist", "tilt", "hx", "hy", "hz", "rax", "raz", "lax", "laz", "rlx", "rlz", "llx", "llz" };
	private static double[] kf(double[] base, Object... kv) {
		double[] r = base.clone();
		for (int i = 0; i + 1 < kv.length; i += 2) {
			int idx = java.util.Arrays.asList(KEYS).indexOf((String) kv[i]);
			r[idx] = ((Number) kv[i + 1]).doubleValue();
		}
		return r;
	}
	private static double[] fr(double t, double[] v) { double[] r = new double[v.length + 1]; r[0] = t; System.arraycopy(v, 0, r, 1, v.length); return r; }
	private static double[] pstand(double spin, Object... kv) { return kf(kf(new double[17], "spin", spin, "lean", 0.15, "tilt", 0.1, "rax", 0.25, "lax", 0.25), kv); }
	/** 주저앉은 자세: 몸통을 바닥까지 내리고 두 다리를 앞으로 쭉 뻗음, 팔은 바닥에 짚음 */
	private static double[] psit(double spin, Object... kv) { return kf(kf(new double[17], "spin", spin, "bob", -10, "lean", 0.08, "rlx", -1.45, "llx", -1.45, "rlz", -0.2, "llz", 0.2, "rax", -0.3, "raz", -0.5, "lax", -0.3, "laz", 0.5), kv); }
	private static double[] pmid(double spin) { return kf(new double[17], "spin", spin, "bob", -5, "lean", 0.22, "rlx", -0.7, "llx", -0.7, "rlz", -0.1, "llz", 0.1, "rax", -0.5, "lax", -0.5); }
	private static final double PI2 = 6.28, PI4 = 12.57, PI6 = 18.85;   // 돌아간 각도(라디안)가 계속 이어지게 적음. 6.28 = 한 바퀴

	/** 펭귄 댄스 (클럽 펭귄 춤, 7.7초 반복, 1초에 3장면으로 뚝뚝 끊기고 장면 사이는 직선으로 이음) */
	private static final double PENGUIN_SEC = 7.7;
	private static final double[][] PENGUIN_FRAMES = {
			fr(0, pstand(0)),
			fr(0.15, pstand(0.5, "tilt", 0.15, "raz", -0.3, "laz", 0.3)),
			fr(0.3, pstand(1.0, "tilt", 0.2, "raz", -0.3, "laz", 0.3)),
			fr(0.45, pstand(1.57, "lean", 0.2, "tilt", 0.2)),
			fr(0.6, pstand(3.14, "lean", 0.25, "tilt", 0.1)),
			fr(0.8, pstand(3.14, "lean", 0.25, "tilt", 0.18)),
			fr(1.0, pstand(3.14, "lean", 0.25, "tilt", -0.18)),
			fr(1.2, pstand(3.4, "lean", 0.25, "tilt", 0.15)),
			fr(1.4, pstand(5.3, "lean", 0.2, "tilt", 0.1)),
			fr(1.6, pstand(PI2, "lean", 0.3, "tilt", -0.1, "rax", -0.5, "raz", 0.5, "lax", -0.5, "laz", -0.5, "hz", 0.2)),
			fr(1.8, pstand(PI2, "lean", 0.35, "tilt", 0.2, "rax", -0.5, "raz", 0.5, "lax", -0.5, "laz", -0.5, "hz", 0.2)),
			fr(2.0, pstand(PI2, "lean", 0.45, "tilt", -0.2, "rax", -0.7, "raz", 0.3, "lax", -0.7, "laz", -0.3, "hz", -0.2, "bob", -0.4)),
			fr(2.15, pstand(PI2, "lean", 0.4, "tilt", 0.3, "rax", -0.7, "raz", 0.3, "lax", -0.7, "laz", -0.3, "bob", -0.4)),
			fr(2.3, pstand(PI2, "lean", 0.4, "tilt", -0.3, "rax", -0.7, "raz", 0.3, "lax", -0.7, "laz", -0.3, "bob", -0.4)),
			fr(2.45, pstand(PI2, "lean", 0.4, "tilt", 0.3, "rax", -0.8, "raz", 0.4, "lax", -0.8, "laz", -0.4, "bob", -0.5)),
			fr(2.6, pstand(PI2, "lean", 0.35, "tilt", -0.25, "rax", -1, "raz", 0.6, "lax", -1, "laz", -0.6, "bob", -0.6)),
			fr(2.75, pstand(PI2, "lean", 0.35, "tilt", 0.25, "rax", -1, "raz", 0.6, "lax", -1, "laz", -0.6, "bob", -0.6)),
			fr(2.9, pstand(PI2, "lean", 0.35, "tilt", -0.2, "rax", -1, "raz", 0.6, "lax", -1, "laz", -0.6, "bob", -0.7)),
			fr(3.0, pmid(PI2)),
			fr(3.15, psit(PI2, "bob", -10.8)),
			fr(3.3, psit(PI2)),
			fr(3.5, psit(PI2, "tilt", 0.18, "hz", 0.15)),
			fr(3.7, psit(PI2, "tilt", -0.18, "hz", -0.15)),
			fr(3.85, psit(PI2, "tilt", 0.1, "lax", 0, "laz", 2.7)),
			fr(4.0, psit(PI2, "tilt", 0.2, "lax", 0, "laz", 2.9)),
			fr(4.2, psit(PI2, "tilt", -0.1)),
			fr(4.4, psit(PI2, "tilt", -0.18)),
			fr(4.6, psit(PI2, "tilt", 0.18)),
			fr(4.8, psit(PI2, "tilt", -0.18)),
			fr(5.0, psit(PI2, "tilt", -0.1, "rax", 0, "raz", -2.9)),
			fr(5.2, psit(PI2, "tilt", 0.15)),
			fr(5.4, psit(PI2, "tilt", -0.15)),
			fr(5.6, psit(PI2, "tilt", 0.1)),
			fr(5.75, pmid(PI2)),
			fr(5.85, pstand(PI2, "lean", 0.3)),
			fr(6.0, pstand(9.42, "lean", 0.25, "tilt", 0.1)),
			fr(6.2, pstand(10.9, "lean", 0.3, "tilt", 0.15)),
			fr(6.4, psit(PI4, "bob", -10.5)),
			fr(6.8, psit(PI4, "tilt", 0.15)),
			fr(6.95, pmid(PI4)),
			fr(7.05, pstand(PI4, "lean", 0.3)),
			fr(7.2, pstand(15.7, "lean", 0.3, "tilt", 0.1)),
			fr(7.4, pstand(17.0, "lean", 0.25, "tilt", 0.15)),
			fr(7.6, pstand(18.3, "lean", 0.2, "tilt", 0.1)),
			fr(7.7, pstand(PI6))
	};

	static Pose penguin(double t) {
		t = ((t % PENGUIN_SEC) + PENGUIN_SEC) % PENGUIN_SEC;
		t = Math.floor(t * 3 + 1e-6) / 3;
		double[][] f = PENGUIN_FRAMES;
		int i = 0;
		while (i < f.length - 2 && t >= f[i + 1][0]) i++;
		double[] a = f[i], b = f[i + 1];
		double u = Math.max(0, Math.min(1, (t - a[0]) / (b[0] - a[0])));
		double[] g = new double[17];
		for (int k = 0; k < 17; k++) g[k] = a[k + 1] + (b[k + 1] - a[k + 1]) * u;
		Pose o = new Pose();
		o.spin = g[0]; o.bob = g[1]; o.sx = g[2]; o.lean = g[3]; o.twist = g[4]; o.tilt = g[5];
		o.hx = g[6]; o.hy = g[7]; o.hz = g[8]; o.rax = g[9]; o.raz = g[10]; o.lax = g[11]; o.laz = g[12];
		o.rlx = g[13]; o.rlz = g[14]; o.llx = g[15]; o.llz = g[16];
		return o;
	}
	// ------------------------------------------------------------------ Let's Groove Tonight 밈 춤 (팔꿈치 · 무릎이 꺾여요)

	/**
	 * Let's Groove Tonight (마크 애니메이션 밈, 한 박자 0.48초 · 한 바퀴 0.96초) — 왼쪽 댄서: 앞을 보고(고개는 살짝 왼쪽) 무릎을 통통 굽히며 몸을 좌우로 흔들고,
	 * 팔꿈치를 굽힌 두 팔을 가슴 앞에서 같이 좌우로 휘저어요. 팔꿈치(rae · lae · raez · laez) · 무릎(rle · lle)이 꺾이는 모션이라 BendFx 가 꺾이는 팔다리를 그려요.
	 * 무릎을 굽힌 만큼 몸(bob)이 내려가서 발은 바닥에 붙어 있어요.
	 * ※ public/skin3d.js 의 grooveL 과 같은 식이에요 — 바꾸면 둘 다 맞춰 주세요.
	 */
	static Pose grooveL(double t) {
		double w = t * 2 * Math.PI / 0.96, s = Math.sin(w), c = Math.cos(w), c2 = Math.cos(2 * w), a = 0.32 + 0.22 * c2;
		Pose o = new Pose();
		o.hasBend = true;
		o.bob = -12 * (1 - Math.cos(a)); o.sx = 1.4 * s; o.twist = 0.28 * s; o.tilt = 0.05 * s;
		o.hy = 0.45 - 0.1 * s; o.hz = 0.1 * c;   // 고개는 살짝 왼쪽(캐릭터 기준)을 향해요
		o.rax = -0.6; o.raz = 0.15 + 0.45 * s; o.rae = -1.3 - 0.25 * c2;
		o.lax = -0.6; o.laz = 0.15 + 0.45 * s; o.lae = -1.3 - 0.25 * c2;
		o.rlx = -a + 0.1 * s; o.rlz = -0.12; o.rle = 2 * a;
		o.llx = -a - 0.1 * s; o.llz = 0.12; o.lle = 2 * a;
		return o;
	}

	/**
	 * Let's Groove Tonight — 오른쪽 댄서: 상체를 숙인 채 고정하고 고개만 살짝 들어 앞을 보며, 다리를 벌려 무릎을 굽히고, 팔꿈치를 굽힌 두 팔을 한쪽이 앞이면 다른 쪽은 완전히 뒤로 번갈아 펌프질해요.
	 * ※ public/skin3d.js 의 grooveR 과 같은 식이에요 — 바꾸면 둘 다 맞춰 주세요.
	 */
	static Pose grooveR(double t) {
		double w = t * 2 * Math.PI / 0.96, s = Math.sin(w), c2 = Math.cos(2 * w), a = 0.42 + 0.2 * c2, d = 0.18 * s, ra = a + d, la = a - d, q = Math.tanh(2.2 * s) / Math.tanh(2.2);   // q: s 를 끝에서 오래 머물게 다듬은 값
		Pose o = new Pose();
		o.hasBend = true;
		o.bob = -6 * ((1 - Math.cos(ra)) + (1 - Math.cos(la))); o.lean = 0.5;   // 상체는 숙인 채 고정
		o.hx = -0.4;   // 고개만 살짝 들어 앞을 봐요
		o.rax = -0.1 - 0.95 * q; o.raz = -0.12; o.rae = -1.15 + 0.2 * q;   // 한쪽이 앞이면 다른 쪽은 완전히 뒤로
		o.lax = -0.1 + 0.95 * q; o.laz = 0.12; o.lae = -1.15 - 0.2 * q;
		o.rlx = -ra; o.rlz = -0.22; o.rle = 2 * ra;
		o.llx = -la; o.llz = 0.22; o.lle = 2 * la;
		return o;
	}

	// ------------------------------------------------------------------ 꺾이는 팔다리 (BendFx · BendModel)

	/** 꺾이는 모션을 하는 동안 바닐라 팔다리를 숨긴 모델들 — 모션이 끝나면 다시 보이게 해요 */
	private static final java.util.Set<PlayerModel> bendHidden = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

	/** 아랫토막(팔꿈치 · 무릎)의 회전: 사이트의 'z 로 옆으로 ∘ x 로 앞뒤로' 와 같은 순서 (마크 쪽 z 는 부호 반대) */
	static void elbowRot(net.minecraft.client.model.geom.ModelPart part, double e, double ez) {
		setEuler(part, mul(rz(-ez), rx(e)));
	}

	/** PlayerModelMixin 이 setupAnim 끝에서 부름: 꺾이는 모션이면 바닐라 팔다리(와 겉옷 · 바지)를 숨기고, 아니면 숨겼던 걸 되돌려요 */
	public static void bendUpdate(PlayerModel m, Pose p) {
		if (p != null && p.hasBend && !BendFx.broken) {
			m.rightArm.visible = false; m.leftArm.visible = false; m.rightLeg.visible = false; m.leftLeg.visible = false;
			m.rightSleeve.visible = false; m.leftSleeve.visible = false; m.rightPants.visible = false; m.leftPants.visible = false;
			bendHidden.add(m);
		} else if (bendHidden.remove(m)) {
			m.rightArm.visible = true; m.leftArm.visible = true; m.rightLeg.visible = true; m.leftLeg.visible = true;
		}
	}
	// ------------------------------------------------------------------ 자세를 마크 플레이어 모델에 입히기 (PlayerModelMixin 이 부름)

	private static double[][] mul(double[][] a, double[][] b) {
		double[][] r = new double[3][3];
		for (int i = 0; i < 3; i++) for (int j = 0; j < 3; j++) r[i][j] = a[i][0] * b[0][j] + a[i][1] * b[1][j] + a[i][2] * b[2][j];
		return r;
	}
	private static double[][] rx(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][] { { 1, 0, 0 }, { 0, c, -s }, { 0, s, c } }; }
	private static double[][] rz(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][] { { c, -s, 0 }, { s, c, 0 }, { 0, 0, 1 } }; }

	/** 회전 행렬 → 마크 ModelPart 가 쓰는 순서(Z·Y·X)의 오일러 각 */
	private static void setEuler(net.minecraft.client.model.geom.ModelPart part, double[][] m) {
		double sy = Math.max(-1, Math.min(1, -m[2][0]));
		double beta = Math.asin(sy), alpha, gamma;
		if (Math.abs(sy) < 0.99999) { alpha = Math.atan2(m[2][1], m[2][2]); gamma = Math.atan2(m[1][0], m[0][0]); }
		else { alpha = Math.atan2(-m[1][2], m[1][1]); gamma = 0; }
		part.xRot = (float) alpha; part.yRot = (float) beta; part.zRot = (float) gamma;
	}

	private static double[][] ry(double a) { double c = Math.cos(a), s = Math.sin(a); return new double[][] { { c, 0, s }, { 0, 1, 0 }, { -s, 0, c } }; }
	private static final double[][] IDENT = { { 1, 0, 0 }, { 0, 1, 0 }, { 0, 0, 1 } };

	/** 팔·다리: 사이트는 'x 로 앞뒤 흔들기 ∘ z 로 옆으로 벌리기' 순서. 마크 쪽 z 방향은 반대라 부호를 뒤집고, 상체 회전(torso)을 그 위에 더함 */
	private static void limb(net.minecraft.client.model.geom.ModelPart part, double x, double z, double[][] torso) {
		setEuler(part, mul(torso, mul(rx(x), rz(-z))));
	}

	/** 상체가 골반(모델 좌표 y=12)을 축으로 숙이거나 기울면 각 부분의 위치도 같이 돌아요 */
	private static void orbit(net.minecraft.client.model.geom.ModelPart part, double[][] r) {
		double dx = part.x, dy = part.y - 12, dz = part.z;
		part.x = (float) (r[0][0] * dx + r[0][1] * dy + r[0][2] * dz);
		part.y = (float) (12 + r[1][0] * dx + r[1][1] * dy + r[1][2] * dz);
		part.z = (float) (r[2][0] * dx + r[2][1] * dy + r[2][2] * dz);
	}

	public static void apply(PlayerModel m, Pose p) {
		// 상체 회전 = 옆 기울임(z) ∘ 비틀기(y) ∘ 숙임(x), 골반이 축. 마크 모델은 y 가 아래쪽이라 z · y 회전 방향이 사이트와 반대 (숙임(x)은 같음)
		double[][] torso = mul(rz(-p.tilt), mul(ry(-p.twist), rx(p.lean)));
		m.root().y -= (float) p.bob;   // 몸 전체가 위로 (다리 포함)
		if (p.lie != 0) {
			// 드러눕기: 모델 전체를 x 축으로 -90° 눕혀서(얼굴이 위로, 머리는 뒤쪽) 몸 한가운데 c=(0,8,0)가 바닥(모델 y=24) 위 2px 에 오게 옮김. spin 은 그 가운데를 지나는 세로축 회전
			double[][] rot = mul(ry(-p.spin), rx(-Math.PI / 2 * p.lie));
			double cy = 8, cwx = rot[0][1] * cy, cwy = rot[1][1] * cy, cwz = rot[2][1] * cy;
			double ty = 8 + 14 * Math.abs(p.lie) - p.lift;
			m.root().xRot = (float) (-Math.PI / 2 * p.lie);   // lie<0(엎드림)이면 +90°: 얼굴이 아래로, 머리가 앞쪽으로
			m.root().yRot = (float) -p.spin;
			m.root().x = (float) -cwx; m.root().y = (float) (ty - cwy); m.root().z = (float) -cwz;
		}
		if (p.lie == 0) {   // 서 있는 채로: 제자리에서 도는 각도(spin)와 좌우로 옮겨 가기(sx)
			m.root().yRot = (float) -p.spin;
			m.root().x += (float) p.sx;
		}
		orbit(m.body, torso); orbit(m.head, torso); orbit(m.rightArm, torso); orbit(m.leftArm, torso);
		// 몸통: 원래 자세(웅크림 등)에 상체 회전을 더함 / 머리: 보는 방향(원래 yRot·xRot)에 모션의 고개 동작을 더한 뒤 상체 회전을 얹음
		setEuler(m.body, mul(torso, mul(rz(m.body.zRot), mul(ry(m.body.yRot), rx(m.body.xRot)))));
		setEuler(m.head, mul(torso, mul(rz(m.head.zRot - p.hz), mul(ry(m.head.yRot - p.hy), rx(m.head.xRot + p.hx)))));
		limb(m.rightArm, p.rax, p.raz, torso);
		limb(m.leftArm, p.lax, p.laz, torso);
		limb(m.rightLeg, p.rlx, p.rlz, IDENT);
		limb(m.leftLeg, p.llx, p.llz, IDENT);
	}

	// ------------------------------------------------------------------ 지금 모션 중인 사람들

	private static final class Active {
		final String who;          // 마크 닉네임(소문자)
		Def def;                   // 지금 하고 있는 모션
		long startMs = System.currentTimeMillis();   // 가까이서 이미 춤추는 사람이 있으면 그 사람의 시작 시각을 따라가요 (박자 · 음악이 맞음)
		boolean self;
		AbstractClientPlayer entity;
		Vec3 startPos;
		CameraType prevCam;
		EmoteSound sound;          // 음악을 직접 틀고 있는(= 그룹의 대표) 사람만 가짐. 따라가는 사람은 null
		Active leader;             // 따라가는 사람이면 그 대표 (음악은 대표 것을 같이 들어요)
		int cycle;                // UFO 납치: 지금 몇 번째 10초 주기인지 (주기가 바뀌면 효과음을 다시 틀어요)
		Active(String who) { this.who = who; }
	}

	private static final Map<String, Active> active = new HashMap<>();
	private static volatile Map<Integer, Active> byEntity = Map.of();
	private static long pendingAt = 0;   // 서버에 시작을 부탁하고 답을 기다리는 중 (0 = 아님)

	/** 이 엔티티가 지금 모션 중이면 그 자세 (렌더링 스레드에서 불림). 아니면 null */
	public static Pose poseFor(int entityId) {
		Active a = byEntity.get(entityId);
		if (a == null) return null;
		double t = (System.currentTimeMillis() - a.startMs) / 1000.0;
		return t > a.def.durSec() ? null : a.def.pose().apply(t);
	}

	public static boolean selfActive() {
		for (Active a : active.values()) if (a.self) return true;
		return false;
	}

	/** 내가 지금 하고 있는 모션의 id (없으면 null) — 이모트 휠이 '지금 하는 것'을 표시하는 데 써요 */
	public static String selfId() {
		for (Active a : active.values()) if (a.self) return a.def.id();
		return null;
	}

	// ------------------------------------------------------------------ 시작 · 끝

	private static String myName(Minecraft mc) { return mc.getUser().getName().toLowerCase(); }

	/** 명령어: 'L을 가져가' — 내 모션 중이면 끄고, 아니면 시작 */
	public static void toggle(LobbyBridge bridge) {
		if (selfActive()) { stopSelf(bridge); return; }
		start(bridge, ID);
	}

	/**
	 * 이모트 휠 / 명령어: 이 모션을 시작하라고 서버에 부탁 (서버가 허락하면 메시지가 돌아와서 그때 시작)
	 * 다른 모션을 하던 중이면 그 모션은 바로 끝내고 새 모션으로 갈아타요 (서버는 0.7초에 한 번만 받아서 '끝' 메시지는 따로 안 보내요 — 새 시작이 옛 모션을 대신해요)
	 */
	public static void start(LobbyBridge bridge, String id) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) return;
		Def d = def(id);
		if (d == null) return;
		if (!bridge.isReady()) { GameHud.say("로비 서버에 연결돼 있어야 모션을 쓸 수 있어요. (/lobbylink status)  나만 미리 보려면 /lobbylink emote test " + id); return; }
		Active cur = active.get(myName(mc));
		if (cur != null) end(cur);
		JsonObject o = new JsonObject();
		o.addProperty("t", "emote");
		o.addProperty("id", id);
		o.addProperty("on", true);
		bridge.send(o);
		pendingAt = System.currentTimeMillis();
	}

	/** 나만 보는 미리 보기 (서버에 알리지 않고, 상점 구매도 확인하지 않아요) */
	public static void test() { test(ID); }

	public static void test(String id) {
		Minecraft mc = Minecraft.getInstance();
		if (mc.player == null || mc.level == null) { GameHud.say("월드에 들어간 뒤에 써 주세요."); return; }
		Def d = def(id);
		if (d == null) { GameHud.say("그런 모션이 없어요: " + id); return; }
		begin(myName(mc), true, d);
	}

	public static void stopSelf(LobbyBridge bridge) {
		Minecraft mc = Minecraft.getInstance();
		Active a = active.get(myName(mc));
		String id = a != null ? a.def.id() : ID;
		if (a != null) end(a);
		if (bridge != null && bridge.isReady()) {
			JsonObject o = new JsonObject();
			o.addProperty("t", "emote");
			o.addProperty("id", id);
			o.addProperty("on", false);
			bridge.send(o);
		}
	}

	public static void stopAll() {
		for (Active a : new ArrayList<>(active.values())) end(a);
		pendingAt = 0;
	}

	/** 서버가 알려 주는 {"t":"emote","who":"닉네임(소문자)","id":"takel","on":true|false,"denied":true?} (네트워크 스레드에서 불림) */
	public static void onMessage(JsonObject o) {
		Minecraft mc = Minecraft.getInstance();
		mc.execute(() -> {
			if (mc.player == null || mc.level == null) return;
			String who = o.has("who") && o.get("who").isJsonPrimitive() ? o.get("who").getAsString().toLowerCase() : "";
			String id = o.has("id") && o.get("id").isJsonPrimitive() ? o.get("id").getAsString() : "";
			Def d = def(id);
			if (who.isEmpty() || d == null) return;   // 모르는 모션(모드가 더 옛 버전)이면 무시
			boolean on = !o.has("on") || !o.get("on").isJsonPrimitive() || o.get("on").getAsBoolean();
			boolean self = who.equals(myName(mc));
			if (self) pendingAt = 0;
			if (!on) { Active a = active.get(who); if (a != null && a.def == d) end(a); return; }   // 이미 다른 모션으로 갈아탔으면 옛 모션의 '끝' 소식은 무시
			if (!self && !LobbyLinkClient.config().emoteFx) return;   // 남의 모션 안 보기
			begin(who, self, d);
		});
	}

	private static void begin(String who, boolean self, Def d) {
		Minecraft mc = Minecraft.getInstance();
		Active old = active.get(who);
		if (old != null) end(old);
		Active a = new Active(who);
		a.def = d;
		a.self = self;
		a.entity = self ? mc.player : find(mc, who);
		active.put(who, a);
		rebuildIndex();   // 엔티티를 바로 찾았으면 자세 표(byEntity)에 즉시 등록 — 안 하면 틱에서 엔티티가 '바뀌었다'고 못 느껴서 모션이 안 나와요
		if (self) {
			a.prevCam = mc.options.getCameraType();
			if (a.prevCam.isFirstPerson()) mc.options.setCameraType(camera());
		}
		if (d.id().equals("ufo")) { a.sound = new EmoteSound(a, UFO_SOUND_ID); mc.getSoundManager().play(a.sound); }   // UFO 납치: 시작할 때 효과음 (주기마다 다시 — tick)
		if (!d.music()) return;   // 음악이 없는 모션은 각자 자기 박자로 (맞춤 · 소리 처리 없음)
		// 가까이(SYNC_RANGE 칸 안)에서 같은 모션이 이미 나오고 있으면 그 사람을 따라가요: 시작 시각을 맞추고 음악은 새로 틀지 않아요
		Active lead = findLeader(a);
		if (lead != null) {
			a.leader = lead;
			a.startMs = lead.startMs;
			return;
		}
		a.sound = new EmoteSound(a, soundOf(d));
		mc.getSoundManager().play(a.sound);
	}

	/** 음악을 틀고 있고 아직 한참 남은(0.8초 넘게) 가까운 사람 중 가장 가까운 사람 */
	private static Active findLeader(Active me) {
		if (me.entity == null) return null;
		Active best = null;
		double bestD = SYNC_RANGE;
		for (Active o : active.values()) {
			if (o == me || o.sound == null || o.entity == null || soundOf(o.def) != soundOf(me.def)) continue;   // 같은 노래면(왼쪽 · 오른쪽 댄서 포함) 한 그룹
			if ((System.currentTimeMillis() - o.startMs) / 1000.0 > o.def.durSec() - 0.8) continue;
			double d = o.entity.distanceTo(me.entity);
			if (d <= bestD) { best = o; bestD = d; }
		}
		return best;
	}

	/** 이 모션이 틀 노래의 소리 이름 */
	private static Identifier soundOf(Def d) { return d.id().startsWith("groove") ? GROOVE_SOUND_ID : SOUND_ID; }

	private static CameraType camera() { return LobbyLinkClient.config().emoteFrontCam ? CameraType.THIRD_PERSON_FRONT : CameraType.THIRD_PERSON_BACK; }

	private static void end(Active a) {
		Minecraft mc = Minecraft.getInstance();
		active.remove(a.who);
		if (a.sound != null) {
			Active heir = null;   // 대표가 빠졌는데 따라가던 사람이 남아 있으면, 음악을 끊지 않고 그 사람에게 넘겨요
			for (Active o : active.values()) if (o.leader == a) { heir = o; break; }
			if (heir != null) {
				heir.leader = null;
				heir.sound = a.sound;
				a.sound.owner = heir;
				for (Active o : active.values()) if (o != heir && o.leader == a) o.leader = heir;
				a.sound = null;
			} else {
				a.sound.finish();
				try { mc.getSoundManager().stop(a.sound); } catch (Exception ignored) { }
			}
		}
		if (a.self && a.prevCam != null && a.prevCam.isFirstPerson() && !mc.options.getCameraType().isFirstPerson()) mc.options.setCameraType(a.prevCam);   // 원래 1인칭이었으면 되돌림
		rebuildIndex();
	}

	private static void rebuildIndex() {
		Map<Integer, Active> m = new HashMap<>();
		for (Active a : active.values()) if (a.entity != null) m.put(a.entity.getId(), a);
		byEntity = m;
	}

	// ------------------------------------------------------------------ 틱: 누가 어느 엔티티인지 찾고, 끝낼 때가 됐는지 확인

	public static void register(Supplier<LobbyConfig> config, LobbyBridge bridge) {
		ClientTickEvents.END_CLIENT_TICK.register(mc -> tick(mc, bridge));
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(Emotes::stopAll));
	}

	private static void tick(Minecraft mc, LobbyBridge bridge) {
		if (pendingAt > 0 && System.currentTimeMillis() - pendingAt > 3000) {
			pendingAt = 0;
			GameHud.say("서버가 응답하지 않아요. (서버가 옛 버전이거나 연결이 끊겼을 수 있어요)");
		}
		if (active.isEmpty()) return;
		if (mc.player == null || mc.level == null) { stopAll(); return; }
		long now = System.currentTimeMillis();
		boolean changed = false;
		for (Active a : new ArrayList<>(active.values())) {
			if ((now - a.startMs) / 1000.0 > a.def.durSec()) {   // 음악이 끝남(음악 없는 모션은 아주 길게) → 모션도 끝
				end(a);
				continue;
			}
			AbstractClientPlayer e = a.self ? mc.player : find(mc, a.who);
			if (e == null || e.isRemoved()) { end(a); continue; }
			if (a.entity != e) { a.entity = e; changed = true; }
			if (a.def.id().equals("ufo") && UfoFx.broken) tickUfo(mc, a, a.def.pose().apply((now - a.startMs) / 1000.0));   // UFO · 빔 파티클
			if (a.def.id().equals("ufo")) { int cyc = (int) ((now - a.startMs) / 10000L); if (cyc != a.cycle) { a.cycle = cyc; restartUfoSound(mc, a); } }
			if (a.startPos == null) a.startPos = e.position();
			Vec3 d = e.position().subtract(a.startPos);
			if (a.self) {
				// 움직이거나 웅크리면 멈춤 (멈추면 서버에도 알려 다른 사람 화면에서도 끝나게)
				if (Math.hypot(d.x, d.z) > 0.15 || Math.abs(d.y) > 0.25 || mc.player.isShiftKeyDown()) { stopSelf(bridge); continue; }
				if (mc.options.getCameraType().isFirstPerson()) mc.options.setCameraType(camera());   // 1인칭으로 돌려 놔도 모션 중에는 3인칭 유지
			} else if (Math.hypot(d.x, d.z) > 0.8 || Math.abs(d.y) > 1.0) { end(a); }
		}
		if (changed) rebuildIndex();
	}

	/** UFO 납치 효과음을 처음부터 다시 */
	private static void restartUfoSound(Minecraft mc, Active a) {
		if (a.sound != null) { a.sound.finish(); try { mc.getSoundManager().stop(a.sound); } catch (Exception ignored) { } }
		a.sound = new EmoteSound(a, UFO_SOUND_ID);
		mc.getSoundManager().play(a.sound);
	}

	private static AbstractClientPlayer find(Minecraft mc, String lowerName) {
		List<AbstractClientPlayer> list = mc.level.players();
		for (AbstractClientPlayer p : list) if (p.getGameProfile().name().equalsIgnoreCase(lowerName)) return p;
		return null;
	}

	// ------------------------------------------------------------------ 음악

	/** 가까운 사람일수록 크게. 소리 위치/좌우는 따지지 않고(스테레오 음원) 볼륨만 거리에 맞춰요 */
	private static final class EmoteSound extends AbstractTickableSoundInstance {
		Active owner;   // 음악을 맡은 대표 (대표가 바뀌면 Emotes.end 가 바꿔 줘요)
		private boolean done;

		EmoteSound(Active owner) { this(owner, SOUND_ID); }

		EmoteSound(Active owner, Identifier soundId) {
			super(SoundEvent.createVariableRangeEvent(soundId), SoundSource.PLAYERS, RandomSource.create());   // 등록하지 않은 소리 이벤트 (레지스트리를 건드리지 않아서 일반 서버에서도 안전)
			this.owner = owner;
			this.looping = false;
			this.attenuation = SoundInstance.Attenuation.NONE;
			this.relative = true;
			this.volume = Math.max(0.01f, volumeNow());
		}

		/** 소리 크기가 0 으로 시작하면 마크가 아예 재생을 안 해요 → 멀리 있어서 처음엔 안 들려도 일단 시작해 두고 거리에 따라 키워요 */
		@Override
		public boolean canStartSilent() { return true; }

		void finish() { done = true; }

		/** 같은 그룹(대표 + 따라가는 사람들) 중 가장 크게 들려야 하는 사람 기준 */
		private float volumeNow() {
			float base = LobbyLinkClient.config().emoteVolume / 100f;
			Minecraft mc = Minecraft.getInstance();
			if (mc.player == null) return 0f;
			float best = 0f;
			for (Active m : active.values()) {
				if (m != owner && m.leader != owner) continue;
				if (m.self) return base;
				if (m.entity == null) continue;
				double d = m.entity.distanceTo(mc.player);
				double v = Math.max(0, 1 - d / HEARD_RANGE);
				best = Math.max(best, (float) (base * v * v));
			}
			return best;
		}

		@Override
		public void tick() {
			if (done) { stop(); return; }
			this.volume = volumeNow();
		}
	}
}
