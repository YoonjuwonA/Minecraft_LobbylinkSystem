package com.yoon.lobbylink;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.blaze3d.vertex.PoseStack;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.model.Model;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.Vec3;

import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * (테스트 빌드) 엔티티 괴물화 — 게임 중 '살아 있는 엔티티'를 사람 대신 「스포트라이트 헤드」 괴물로 그리고,
 * 게임이 시작될 때 사람 → 괴물로 변신하는 연출(약 5.6초)을 보여 줘요.
 *  · 서버가 {"t":"entities","list":["닉네임",...],"start":true?} 를 보냄 — start 가 있으면 그때 변신 연출 시작, 없으면 이미 괴물인 상태로 (중간 합류 · 목록 갱신)
 *  · 변신 연출: 0~2.95초 사람이 부들부들 떨며 키가 늘어나고 검게 물듦 → 2.95초 섬광과 함께 괴물로 교체 → 괴물이 웅크린 채 펴지며 깨어남 (5.6초에 끝)
 *  · 내가 변신하는 순간(연출 시작) 자동으로 3인칭으로 바뀌고, 끝나면 원래대로 (설정 entityCam / entityCamKeep)
 *  · 소리: 변신(사이트 미리보기와 같은 합성음) · 발소리(걸음마다) · 가까이 가면 작게 깔리는 지직 소리 — 소리 크기는 설정 entityVolume
 *  · 그리는 부분은 mixin/LivingEntityRendererMixin · AvatarRendererMixin 이 이 클래스를 불러요. 모델은 MonsterModel.
 * 내 화면에서만 바뀌는 표시예요 (서버 판정 · 크기 · 충돌 상자는 그대로).
 */
public final class MonsterFx {
	/** 변신 연출 길이 (초) · 사람 모습이 괴물로 바뀌는 순간 (초) */
	public static final double TF_END = 5.6, HUMAN_END = 2.95;
	/** 변신 시작 후 몇 초에 3인칭으로 바꿀지 (0 = 변신이 시작되는 순간) */
	private static final double CAM_AT = 0.0;

	private static final Identifier TEX = Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "textures/entity/monster.png");
	private static final Identifier GLOW = Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "textures/entity/monster_glow.png");
	// 등록하지 않은 소리 이벤트 (레지스트리를 건드리지 않아서 일반 서버에서도 안전)
	private static final SoundEvent STEP = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "monster.step"));
	private static final SoundEvent GLITCH = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "monster.glitch"));
	private static final SoundEvent TRANSFORM = SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "monster.transform"));

	private static final double AMB_MAX = .22, AMB_NEAR = 2.2, AMB_FAR = 12;   // 주변 소리: 이 거리 안에서 가까울수록 커짐

	/** 지금 그리고 있는 사람의 단계: 0 = 보통 · 1 = 변신 중 사람 모습 · 2 = 괴물 (렌더링은 한 스레드에서만 일어나요) */
	public static int phase = 0;
	private static boolean humanPushed = false;
	private static boolean broken = false;

	private static volatile Set<String> names = Set.of();   // 소문자 마크 닉네임
	private static final Map<String, Long> startAt = new ConcurrentHashMap<>();   // 닉네임 → 변신 시작 시각(ms)
	private static final Map<Integer, Info> infos = new ConcurrentHashMap<>();    // 엔티티 번호 → 상태
	private static volatile String testName = null;
	private static volatile long testUntil = 0;

	private static MonsterModel model;
	private static Method submitMethod;

	private MonsterFx() {}

	/** 한 괴물(엔티티 역할 플레이어)의 상태 — 틱에서 갱신하고 렌더링에서 읽어요 */
	private static final class Info {
		volatile long tfStart = 0;   // 변신 시작 시각(ms), 0 = 변신 없음
		boolean self;
		Vec3 last;
		double speed;                // 칸/틱 (부드럽게 평균낸 값)
		int mode;                    // 0 서 있기 · 1 걷기 · 2 달리기
		volatile double gaitPrev, gait;
		int stepN = Integer.MIN_VALUE;
		boolean swingWas;
		volatile long atkStart = 0;

		/** 변신 시작 후 지난 초 (변신 중이 아니면 -1) */
		double tt(long now) {
			if (tfStart <= 0) return -1;
			double t = (now - tfStart) / 1000.0;
			return t > TF_END ? -1 : t;
		}
	}

	// ------------------------------------------------------------------ 등록 · 서버 메시지

	public static void register() {
		ClientTickEvents.END_CLIENT_TICK.register(MonsterFx::tick);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(MonsterFx::clear));
	}

	/** 서버가 보낸 괴물 목록 받기 (최대 64명, 닉네임은 16자까지). start 가 true 면 지금부터 변신 연출 */
	public static void onMessage(JsonObject o) {
		Set<String> next = new HashSet<>();
		JsonElement e = o.get("list");
		if (e != null && e.isJsonArray()) {
			JsonArray a = e.getAsJsonArray();
			for (int i = 0; i < a.size() && next.size() < 64; i++) {
				JsonElement x = a.get(i);
				if (x == null || !x.isJsonPrimitive()) continue;
				String s = x.getAsString().trim();
				if (s.isEmpty() || s.length() > 16) continue;
				next.add(s.toLowerCase(Locale.ROOT));
			}
		}
		boolean start = o.has("start") && o.get("start").isJsonPrimitive() && o.get("start").getAsBoolean();
		if (start) { long now = System.currentTimeMillis(); for (String n : next) startAt.put(n, now); }
		names = Set.copyOf(next);
	}

	/** 서버 연결이 끊기거나 월드를 나가면 모두 지움 */
	public static void clear() {
		names = Set.of();
		startAt.clear();
		testName = null;
		releaseCamera(Minecraft.getInstance());
		infos.clear();
		if (glitch != null) { glitch.finish(); glitch = null; }
	}

	/** 미리 보기: 내 캐릭터를 90초 동안 괴물로 — 변신 연출부터 처음부터 보여 줘요 (서버와 상관없이 나한테만 보임) */
	public static void testSelf() {
		Minecraft mc = Minecraft.getInstance();
		if (mc.getUser() == null) return;
		String me = mc.getUser().getName().toLowerCase(Locale.ROOT);
		testName = me;
		testUntil = System.currentTimeMillis() + 90_000;
		startAt.put(me, System.currentTimeMillis());
	}

	public static void stopTest() {
		testName = null;
		testUntil = 0;
		String me = Minecraft.getInstance().getUser() == null ? null : Minecraft.getInstance().getUser().getName().toLowerCase(Locale.ROOT);
		if (me != null) startAt.remove(me);
	}

	// ------------------------------------------------------------------ 틱: 누가 괴물인지 찾고, 걸음 · 소리 · 카메라 처리

	private static boolean camTaken = false;
	private static CameraType prevCam;
	private static AmbientSound glitch;

	private static void tick(Minecraft mc) {
		LobbyConfig cfg = LobbyLinkClient.config();
		if (cfg == null || mc.level == null || mc.player == null || !cfg.entityFx || broken) {
			if (!infos.isEmpty()) { releaseCamera(mc); infos.clear(); }
			if (glitch != null) { glitch.finish(); glitch = null; }
			return;
		}
		long now = System.currentTimeMillis();
		Set<String> roster = names;
		String tn = testName;
		if (tn != null && now < testUntil) { roster = new HashSet<>(roster); roster.add(tn); }
		else if (tn != null) testName = null;
		startAt.values().removeIf(t -> now - t > (long) ((TF_END + 1) * 1000));

		Set<Integer> seen = new HashSet<>();
		double nearest = Double.MAX_VALUE;
		for (AbstractClientPlayer p : mc.level.players()) {
			String nm = p.getGameProfile().name().toLowerCase(Locale.ROOT);
			if (!roster.contains(nm) || p.isRemoved()) continue;
			Info in = infos.computeIfAbsent(p.getId(), k -> new Info());
			seen.add(p.getId());
			in.self = p == mc.player;

			Long st = startAt.get(nm);
			boolean newTf = false;
			if (st != null && in.tfStart != st && now - st < (long) (TF_END * 1000)) { in.tfStart = st; newTf = true; in.stepN = Integer.MIN_VALUE; }
			double tt = in.tt(now);
			boolean monsterNow = tt < 0 || tt >= HUMAN_END;

			// 이동 → 걸음(다리 흔들림 위상) · 서 있기/걷기/달리기
			Vec3 pos = p.position();
			double d = 0;
			if (in.last != null) { d = Math.hypot(pos.x - in.last.x, pos.z - in.last.z); if (d > 2.5) d = 0; }   // 순간이동은 무시
			in.last = pos;
			in.speed += (d - in.speed) * .35;
			in.mode = tt >= 0 ? 0 : in.speed > .25 ? 2 : in.speed > .03 ? 1 : 0;
			in.gaitPrev = in.gait;
			if (in.mode > 0) in.gait += d * (in.mode == 2 ? .9 : 1.3);   // 걸음 폭에 맞춘 위상 (칸 → 라디안)
			int sn = (int) Math.floor((in.gait - Math.PI / 2) / Math.PI);   // 발이 앞쪽 끝에 닿는 순간마다 한 걸음
			if (in.stepN == Integer.MIN_VALUE) in.stepN = sn;
			if (sn != in.stepN) { in.stepN = sn; if (in.mode > 0 && monsterNow) playStep(mc, p, in.mode == 2, cfg); }

			// 공격 모션: 팔을 휘두른 순간부터 (휘두르기 · 우클릭 · 블록 부수기 모두)
			boolean sw = swinging(p);
			if (sw && !in.swingWas && monsterNow) in.atkStart = now;
			in.swingWas = sw;

			if (tt >= 0) sparks(mc, p, tt);
			if (newTf) {
				playTransform(mc, p, cfg);
				if (in.self && cfg.entityCam && CAM_AT <= 0) camBegin(mc);
			}
			if (in.self) camMaintain(mc, cfg, tt);
			if (!in.self && monsterNow) nearest = Math.min(nearest, p.distanceTo(mc.player));
		}
		infos.keySet().removeIf(id -> !seen.contains(id));
		if (!anySelf()) releaseCamera(mc);

		// 주변 소리: 가까이에 다른 괴물이 있으면 작게 깔림
		boolean any = nearest < Double.MAX_VALUE;
		if (any) {
			if (glitch == null || glitch.isStopped()) { glitch = new AmbientSound(); mc.getSoundManager().play(glitch); }
			double f = Math.max(0, Math.min(1, 1 - (nearest - AMB_NEAR) / (AMB_FAR - AMB_NEAR)));
			glitch.target = (float) (AMB_MAX * Math.pow(f, 1.5) * cfg.entityVolume / 100.0);
		} else if (glitch != null) {
			glitch.target = 0;
			if (infos.isEmpty()) { glitch.finish(); glitch = null; }
		}
	}

	/**
	 * 변신 중 스파크 (틱마다 호출): 0~2.95초 몸 주변에서 점점 더 자주 튀다가, 2.95초 교체 순간 사방으로 크게 터지고,
	 * 그 뒤 깨어나는 동안은 머리(조명) 쪽과 몸 위주로 잦아듦. 전기 불꽃(ELECTRIC_SPARK)에 가끔 노란 불똥(CRIT)을 섞어요.
	 */
	private static void sparks(Minecraft mc, AbstractClientPlayer p, double tt) {
		if (mc.level == null || p.distanceTo(mc.player) > 48) return;
		RandomSource r = p.getRandom();
		double x = p.getX(), y = p.getY(), z = p.getZ();
		int n;
		double h, spread, speed;   // h = 튀는 높이 범위(칸), spread = 몸에서 퍼지는 반경, speed = 튕겨 나가는 속도
		if (tt < HUMAN_END) {
			double k = tt / HUMAN_END;
			n = 1 + (int) Math.round(k * k * 7 + (r.nextFloat() < k ? 1 : 0));
			h = 1.9 + k * 1.1; spread = .45; speed = .12 + .12 * k;
		} else if (tt < 3.2) {   // 교체 순간의 큰 폭발
			n = 14; h = 3.6; spread = .6; speed = .45;
		} else {
			double k = Math.max(0, 1 - (tt - 3.2) / (TF_END - 3.2));
			n = (int) Math.round(k * 4 + (r.nextFloat() < k ? 1 : 0));
			h = 3.6; spread = .55; speed = .2;
		}
		for (int i = 0; i < n; i++) {
			double px = x + (r.nextDouble() - .5) * 2 * spread, pz = z + (r.nextDouble() - .5) * 2 * spread;
			double py = y + .1 + r.nextDouble() * h;
			if (tt >= 3.2 && r.nextFloat() < .5) py = y + 3.0 + r.nextDouble() * .6;   // 깨어나는 동안은 머리 조명 쪽에서 자주 튐
			double vx = (r.nextDouble() - .5) * 2 * speed, vy = (r.nextDouble() - .3) * speed, vz = (r.nextDouble() - .5) * 2 * speed;
			mc.level.addParticle(r.nextFloat() < .75 ? ParticleTypes.ELECTRIC_SPARK : ParticleTypes.CRIT, px, py, pz, vx, vy, vz);
		}
	}

	private static boolean anySelf() {
		for (Info i : infos.values()) if (i.self) return true;
		return false;
	}

	// ---- 카메라: 변신이 시작되는 순간 3인칭으로, 끝나면 원래대로

	private static void camBegin(Minecraft mc) {
		if (!camTaken) { camTaken = true; prevCam = mc.options.getCameraType(); }
		if (mc.options.getCameraType().isFirstPerson()) mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
	}

	private static void camMaintain(Minecraft mc, LobbyConfig cfg, double tt) {
		boolean active = cfg.entityCam && tt >= 0;
		if (active) {
			if (tt >= CAM_AT) camBegin(mc);   // 연출 중에는 1인칭으로 돌려 놔도 다시 3인칭 (Emotes 와 같은 방식)
		} else if (camTaken) {
			camTaken = false;
			if (!cfg.entityCamKeep && prevCam != null && prevCam.isFirstPerson() && !mc.options.getCameraType().isFirstPerson()) mc.options.setCameraType(prevCam);
			prevCam = null;
		}
	}

	private static void releaseCamera(Minecraft mc) {
		if (!camTaken) return;
		camTaken = false;
		LobbyConfig cfg = LobbyLinkClient.config();
		if (mc != null && mc.options != null && cfg != null && !cfg.entityCamKeep && prevCam != null && prevCam.isFirstPerson() && !mc.options.getCameraType().isFirstPerson()) mc.options.setCameraType(prevCam);
		prevCam = null;
	}

	// ---- 화면 섬광 (내가 변신하는 순간 2.95초에 하얗게)

	/** 지금 화면을 덮을 하얀 섬광의 세기 0~1 (내가 변신 중일 때만) */
	public static float flash() {
		if (broken) return 0;
		long now = System.currentTimeMillis();
		for (Info i : infos.values()) {
			if (!i.self) continue;
			double tt = i.tt(now);
			if (tt < 2.8 || tt >= 3.7) return 0;
			double fa = tt < HUMAN_END ? (tt - 2.8) / .15 : Math.max(0, 1 - (tt - HUMAN_END) / .75);
			return (float) (fa * .95);
		}
		return 0;
	}

	public static void drawFlash(GuiGraphicsExtractor g, int w, int h) {
		float a = flash();
		if (a <= .01f) return;
		g.fill(0, 0, w, h, (Math.min(255, Math.round(a * 255)) << 24) | 0xFFFADC);
	}

	// ------------------------------------------------------------------ 소리

	private static void playStep(Minecraft mc, AbstractClientPlayer p, boolean run, LobbyConfig cfg) {
		float v = cfg.entityVolume / 100f;
		if (v <= 0) return;
		mc.getSoundManager().play(new SimpleSoundInstance(STEP, SoundSource.HOSTILE, (run ? 1.3f : 1.0f) * v, run ? 1.15f : 1.0f, RandomSource.create(), p.getX(), p.getY(), p.getZ()));
	}

	private static void playTransform(Minecraft mc, AbstractClientPlayer p, LobbyConfig cfg) {
		float v = cfg.entityVolume / 100f;
		if (v <= 0) return;
		mc.getSoundManager().play(new SimpleSoundInstance(TRANSFORM, SoundSource.HOSTILE, 2.0f * v, 1.0f, RandomSource.create(), p.getX(), p.getY(), p.getZ()));
	}

	/** 가까이 갈수록 커지는 '지직' 소리 (위치와 상관없이 양쪽으로 들려요). 음량은 틱마다 목표값으로 부드럽게 */
	private static final class AmbientSound extends AbstractTickableSoundInstance {
		volatile float target = 0;
		private boolean done;

		AmbientSound() {
			super(GLITCH, SoundSource.HOSTILE, RandomSource.create());
			this.looping = true;
			this.attenuation = SoundInstance.Attenuation.NONE;
			this.relative = true;
			this.volume = 0.001f;
		}

		/** 소리 크기가 0 으로 시작하면 마크가 아예 재생을 안 해요 → 멀리 있어서 처음엔 안 들려도 일단 시작해 두고 거리에 따라 키워요 */
		@Override
		public boolean canStartSilent() { return true; }

		void finish() { done = true; }

		@Override
		public void tick() {
			if (done) { stop(); return; }
			volume += (Math.max(0.001f, target) - volume) * .25f;
		}
	}

	/** 괴물 모습인 엔티티 바로 근처에서 나는 바닐라 발소리(block.○○.step)인지 — 그러면 재생하지 않음 (내 발소리 · 다른 사람 발소리 모두) */
	public static boolean suppressVanillaStep(SoundInstance s) {
		if (infos.isEmpty() || broken) return false;
		try {
			Identifier id = s.getIdentifier();
			if (id == null || !"minecraft".equals(id.getNamespace())) return false;
			String path = id.getPath();
			if (!path.startsWith("block.") || !path.endsWith(".step")) return false;
			long now = System.currentTimeMillis();
			for (Info in : infos.values()) {
				if (in.last == null) continue;
				double tt = in.tt(now);
				if (tt >= 0 && tt < HUMAN_END) continue;   // 아직 사람 모습일 때는 그대로
				if (Math.hypot(s.getX() - in.last.x, s.getZ() - in.last.z) < 1.5 && Math.abs(s.getY() - in.last.y) < 2.5) return true;
			}
		} catch (Throwable ignored) { }
		return false;
	}

	// ------------------------------------------------------------------ 그리기 (믹스인이 부름)

	/** 이 사람이 지금 어느 단계로 그려질지 정함 (LivingEntityRenderer.submit 맨 앞) */
	public static void begin(LivingEntityRenderState state) {
		phase = 0;
		humanPushed = false;
		if (broken || !(state instanceof AvatarRenderState a) || infos.isEmpty()) return;
		Info in = infos.get(a.id);
		if (in == null) return;
		double tt = in.tt(System.currentTimeMillis());
		phase = tt >= 0 && tt < HUMAN_END ? 1 : 2;
	}

	public static void end() {
		phase = 0;
		humanPushed = false;
	}

	/** 괴물 단계에서는 바닐라 몸을 그리지 않아요 (렌더 타입이 null 이면 바닐라가 몸 그리기를 건너뜀) */
	public static boolean hideVanillaBody() { return phase == 2; }

	/** 변신 중 사람 모습: 몸이 부들부들 떨리고 발을 축으로 키가 늘어나며 가늘어짐 (몸을 그리기 직전에 호출) */
	public static void humanBegin(LivingEntityRenderState state, PoseStack pose) {
		if (phase != 1 || humanPushed || !(state instanceof AvatarRenderState a)) return;
		Info in = infos.get(a.id);
		if (in == null) return;
		double tt = in.tt(System.currentTimeMillis());
		if (tt < 0 || tt >= HUMAN_END) return;
		double a1 = Math.min(1, tt / 1.4), uu = Math.max(0, Math.min(1, (tt - 1.4) / 1.5)), us = uu * uu * (3 - 2 * uu);
		double amp = .05 + .3 * a1 * a1 + .35 * us;
		double jx = Math.sin(tt * 38) * Math.sin(tt * 16.1), jz = Math.sin(tt * 45) * Math.sin(tt * 19.2);
		pose.pushPose();
		humanPushed = true;
		pose.translate((float) (jx * amp * .06), 0f, (float) (jz * amp * .06));
		pose.translate(0f, 1.5f, 0f);   // 모델 좌표에서 발 높이 (y 는 아래쪽이 +)
		pose.scale((float) (1 - .22 * us), (float) (1 + .5 * us), (float) (1 - .22 * us));
		pose.translate(0f, -1.5f, 0f);
	}

	/** 변신 중 사람 모습의 색: 점점 검게 물듦 (곱해지는 색, ARGB) */
	public static int humanTint(LivingEntityRenderState state, int original) {
		if (phase != 1 || !(state instanceof AvatarRenderState a)) return original;
		Info in = infos.get(a.id);
		if (in == null) return original;
		double tt = in.tt(System.currentTimeMillis());
		double k = Math.max(0, Math.min(.85, (tt - 1.4) / 1.5 * .85));
		int v = (int) Math.round(255 * (1 - k));
		return 0xFF000000 | (v << 16) | ((int) (v * .8) << 8) | (int) (v * .85);
	}

	/** 몸을 그린 뒤(겹쳐 그리는 것들 전): 변신 중 사람 모습의 변형을 되돌리고, 괴물 단계면 괴물을 그림 */
	public static void afterBody(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes) {
		if (humanPushed) { pose.popPose(); humanPushed = false; }
		if (phase == 2) drawMonster(state, pose, nodes);
	}

	private static void drawMonster(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes) {
		if (!(state instanceof AvatarRenderState a) || state.isInvisible) return;
		try {
			if (model == null) model = MonsterModel.create();
			int overlay = LivingEntityRenderer.getOverlayCoords(state, 0f);
			submit(nodes, model, a, pose, RenderTypes.entityCutout(TEX), state.lightCoords, overlay, 0xFFFFFFFF, state.outlineColor);
			submit(nodes, model, a, pose, RenderTypes.entityTranslucentEmissive(GLOW), 0xF000F0, overlay, 0xFFFFFFFF, state.outlineColor);   // 렌즈는 어두운 곳에서도 밝게
		} catch (Throwable t) {
			broken = true;   // 이 버전에서 그리기에 실패하면 이후로는 바닐라 모습으로 (게임이 죽지 않게)
			LobbyLink.LOGGER.error("엔티티 괴물 모델을 그리지 못해서 끄고 평범한 모습으로 그려요: {}", t.toString(), t);
		}
	}

	/**
	 * SubmitNodeCollector.submitModel 은 마인크래프트 버전마다 매개변수가 달라서(26.2 / 26.3), 실행할 때 맞는 것을 찾아 불러요.
	 *   26.3: (Model, state, PoseStack, RenderType, light, overlay, tint, UvMapping, outline)
	 *   26.2: (Model, state, PoseStack, RenderType, light, overlay, tint, TextureAtlasSprite, outline, CrumblingOverlay)
	 */
	static void submit(SubmitNodeCollector nodes, Model<?> m, Object state, PoseStack pose, RenderType rt, int light, int overlay, int tint, int outline) throws Exception {
		if (submitMethod == null) {
			for (Method me : SubmitNodeCollector.class.getMethods()) {
				Class<?>[] pt = me.getParameterTypes();
				if (!me.getName().equals("submitModel") || (pt.length != 9 && pt.length != 10)) continue;
				if (pt[0] != Model.class || pt[2] != PoseStack.class || pt[3] != RenderType.class || pt[4] != int.class || pt[5] != int.class || pt[6] != int.class || pt[8] != int.class) continue;
				submitMethod = me;
				break;
			}
			if (submitMethod == null) throw new IllegalStateException("submitModel 을 찾지 못했어요");
		}
		Object[] args = new Object[submitMethod.getParameterCount()];
		args[0] = m; args[1] = state; args[2] = pose; args[3] = rt; args[4] = light; args[5] = overlay; args[6] = tint; args[7] = null; args[8] = outline;
		submitMethod.invoke(nodes, args);
	}

	/** 모델이 이번 프레임의 자세를 정할 때 쓰는 값 (MonsterModel.setupAnim) */
	public static MonsterModel.Input input(AvatarRenderState s) {
		double t = s.ageInTicks / 20.0;
		Info in = infos.get(s.id);
		if (in == null) return new MonsterModel.Input(t, 0, 0, 0, 0, -1, -1);
		long now = System.currentTimeMillis();
		double part = s.ageInTicks - Math.floor(s.ageInTicks);
		double gait = in.gaitPrev + (in.gait - in.gaitPrev) * part;
		double ak = in.atkStart > 0 ? (now - in.atkStart) / 1000.0 : -1;
		if (ak > 1.8) ak = -1;
		double yaw = Math.toRadians(Math.max(-70, Math.min(70, s.yRot))), pitch = Math.toRadians(Math.max(-60, Math.min(60, s.xRot)));
		return new MonsterModel.Input(t, in.mode, gait, yaw, pitch, in.tt(now), ak);
	}

	// ------------------------------------------------------------------ 버전마다 다른 마인크래프트 API 를 가리는 도우미

	private static Method M_SWINGING;
	private static java.lang.reflect.Field F_SWINGING;
	private static boolean swingLooked;

	private static boolean swinging(LivingEntity e) {
		try {
			if (!swingLooked) {
				swingLooked = true;
				try { M_SWINGING = LivingEntity.class.getMethod("isSwinging"); }
				catch (Throwable t) { F_SWINGING = LivingEntity.class.getField("swinging"); }
			}
			if (M_SWINGING != null) return (boolean) M_SWINGING.invoke(e);
			if (F_SWINGING != null) return F_SWINGING.getBoolean(e);
		} catch (Throwable ignored) { }
		return false;
	}
}
