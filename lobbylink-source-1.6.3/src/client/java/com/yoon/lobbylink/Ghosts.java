package com.yoon.lobbylink;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;

import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * 사망자(유령) 표시 — 게임 중 죽어서 /back 으로 돌아다니는 사람을 술래가 한눈에 알아보게 하고, 실수로 때리지 않게 해요.
 *  · 서버가 {"t":"ghosts","list":["닉네임",...]} 을 바뀔 때마다 모두에게 보냄
 *  · 그 사람들은 내 화면에서 반투명한 하늘빛 유령으로 그려지고(갑옷·손에 든 물건은 안 그려요), 이름표 앞에 회색 "[사망]" 이 붙어요
 *  · 내 화면에서만 바뀌는 표시예요 (공격을 막거나 서버 판정을 바꾸지는 않아요). 설정 ghostFx 로 끌 수 있어요.
 * 그리는 부분은 mixin/LivingEntityRendererMixin · EntityRendererMixin 이 Ghosts.isGhost(...) 를 물어봐요.
 */
public final class Ghosts {
	/** 유령 색 (ARGB): 약 55% 불투명한 옅은 하늘색 — 반투명 렌더링에서 모델 전체에 곱해져요 */
	public static final int TINT = 0x8CCDEBFF;

	/** 지금 그리고 있는 사람이 유령일 때만 true (믹스인들이 submit() 이 도는 동안 켜고 끔 — 렌더링은 한 스레드에서만 일어나요) */
	public static boolean rendering = false;

	private static volatile Set<String> names = Set.of();      // 소문자 마크 닉네임
	private static volatile Set<Integer> ids = Set.of();       // 지금 월드에 있는 사망자의 엔티티 번호 (매 틱 갱신)
	private static volatile boolean enabled = true;
	private static volatile long testUntil = 0;

	public static boolean isTesting(String lowerName) { return System.currentTimeMillis() < testUntil && lowerName != null; }

	private Ghosts() {}

	public static void register(java.util.function.Supplier<LobbyConfig> config) {
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			enabled = config.get().ghostFx;
			refresh(mc);
		});
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
	}

	/** 서버가 보낸 사망자 목록 받기 (최대 64명, 닉네임은 16자까지) */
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
		names = Set.copyOf(next);
		Minecraft.getInstance().execute(() -> refresh(Minecraft.getInstance()));
	}

	/** 서버 연결이 끊기거나 월드를 나가면 모두 지움 */
	public static void clear() {
		names = Set.of();
		ids = Set.of();
	}

	/** 미리 보기: 내 캐릭터를 15초 동안 유령으로 보여 줘요 (F5 로 3인칭을 켜면 보여요). 서버와 상관없이 나한테만 보여요. */
	public static void testSelf() {
		testUntil = System.currentTimeMillis() + 15_000;
		Minecraft.getInstance().execute(() -> refresh(Minecraft.getInstance()));
	}

	private static void refresh(Minecraft mc) {
		Set<String> n = names;
		boolean testing = System.currentTimeMillis() < testUntil && mc.getUser() != null;
		if ((n.isEmpty() && !testing) || mc.level == null) { if (!ids.isEmpty()) ids = Set.of(); return; }
		String me = testing ? mc.getUser().getName().toLowerCase(Locale.ROOT) : null;
		Set<Integer> next = new HashSet<>();
		for (AbstractClientPlayer p : mc.level.players()) {
			String nm = p.getGameProfile().name().toLowerCase(Locale.ROOT);
			if (n.contains(nm) || nm.equals(me)) next.add(p.getId());
		}
		ids = next;
	}

	public static boolean isGhost(int entityId) {
		return enabled && ids.contains(entityId);
	}

	public static boolean isGhostName(String mcName) {
		if (!enabled || mcName == null) return false;
		String low = mcName.toLowerCase(Locale.ROOT);
		if (names.contains(low)) return true;
		Minecraft mc = Minecraft.getInstance();
		return isTesting(low) && mc.getUser() != null && mc.getUser().getName().equalsIgnoreCase(mcName);
	}
}
