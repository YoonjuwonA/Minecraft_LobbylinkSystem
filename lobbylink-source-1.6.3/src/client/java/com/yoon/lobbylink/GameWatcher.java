package com.yoon.lobbylink;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Supplier;

/**
 * 게임 안에서 일어나는 일을 로비 서버로 보냄. (전부 클라이언트에서 이미 알고 있는 정보만 사용)
 *  - pos    : 내 좌표 · 시선 방향 · 차원 (움직였을 때만 + 1초마다 생존 신호)
 *  (주변 다른 플레이어의 이름 · 좌표는 보내지 않아요 — 내 정보만 보내요)
 *  - death  : 채팅으로 오는 사망/킬 메시지 (번역 키와 인자를 그대로 전달 → 언어 설정과 무관하게 정확)
 *  - join / leave : 월드(서버) 입장 · 퇴장
 */
public final class GameWatcher {
	private final LobbyBridge bridge;
	private final Supplier<LobbyConfig> config;

	private int tickCounter = 0;
	private int quietTicks = 0;
	private Vec3 lastPos;
	private float lastYaw, lastPitch;
	private String lastDim = "";
	private boolean wasReady = false;
	private boolean joinSent = false;

	public GameWatcher(LobbyBridge bridge, Supplier<LobbyConfig> config) {
		this.bridge = bridge;
		this.config = config;
	}

	public void register() {
		ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
		ClientReceiveMessageEvents.GAME.register(this::onGameMessage);
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> onLeave());
	}

	// ------------------------------------------------------------------ 틱: 내 위치

	private void onTick(Minecraft mc) {
		LocalPlayer player = mc.player;
		ClientLevel level = mc.level;
		boolean ready = bridge.isReady();

		if (player == null || level == null) {   // 월드 밖(메인 메뉴 등)
			joinSent = false;
			wasReady = ready;
			return;
		}
		if (!ready) {
			joinSent = false;
			wasReady = false;
			return;
		}
		if (!wasReady || !joinSent) {   // 새로 연결됐거나 월드에 막 들어옴 → 현재 상태를 한 번 알려줌
			sendJoin(mc);
			joinSent = true;
			lastPos = null;
			}
		wasReady = true;

		LobbyConfig c = config.get();
		tickCounter++;
		if (tickCounter % c.positionIntervalTicks != 0) return;

		// ---- 내 위치
		Vec3 p = player.position();
		float yaw = player.getYRot(), pitch = player.getXRot();
		String dim = dimensionOf(level);
		boolean moved = lastPos == null
			|| p.distanceToSqr(lastPos) > 0.0025
			|| Math.abs(yaw - lastYaw) > 2f || Math.abs(pitch - lastPitch) > 2f
			|| !dim.equals(lastDim);
		quietTicks = moved ? 0 : quietTicks + c.positionIntervalTicks;
		if ((moved || quietTicks >= 20) && !bridge.busy()) {
			JsonObject o = new JsonObject();
			o.addProperty("t", "pos");
			o.addProperty("x", round2(p.x));
			o.addProperty("y", round2(p.y));
			o.addProperty("z", round2(p.z));
			o.addProperty("yaw", round1(yaw));
			o.addProperty("pitch", round1(pitch));
			o.addProperty("dim", dim);
			o.addProperty("sneak", player.isShiftKeyDown());
			bridge.send(o);
			lastPos = p;
			lastYaw = yaw;
			lastPitch = pitch;
			lastDim = dim;
			quietTicks = 0;
		}

	}

	// ------------------------------------------------------------------ 사망 / 킬로그

	private void onGameMessage(Component message, boolean overlay) {
		if (overlay) return;   // 액션바 메시지는 제외
		LobbyConfig c = config.get();
		if (!c.sendDeaths || !bridge.isReady()) return;
		if (!(message.getContents() instanceof TranslatableContents tc)) return;
		String key = tc.getKey();
		if (!key.startsWith("death.")) return;   // death.attack.* / death.fell.* 등 모든 사망 메시지

		JsonArray args = new JsonArray();
		for (Object a : tc.getArgs()) {
			args.add(a instanceof Component comp ? comp.getString() : String.valueOf(a));
		}
		JsonObject o = new JsonObject();
		o.addProperty("t", "death");
		o.addProperty("key", key);
		o.add("args", args);                       // args[0] = 죽은 사람, args[1] = 죽인 존재(있을 때), args[2] = 무기(있을 때)
		o.addProperty("text", message.getString()); // 현재 언어로 번역된 문장 (참고용)
		bridge.send(o);
	}

	// ------------------------------------------------------------------ 입장 / 퇴장

	private void sendJoin(Minecraft mc) {
		JsonObject o = new JsonObject();
		o.addProperty("t", "join");
		var server = mc.getCurrentServer();
		o.addProperty("kind", server == null ? "singleplayer" : "multiplayer");
		// 접속한 마크 서버 주소는 보내지 않아요 (개인정보 · 서버 정보 최소화)
		if (mc.level != null) o.addProperty("dim", dimensionOf(mc.level));
		bridge.send(o);
	}

	private void onLeave() {
		JsonObject o = new JsonObject();
		o.addProperty("t", "leave");
		bridge.send(o);
		joinSent = false;
		lastPos = null;
	}

	// ------------------------------------------------------------------ 도우미

	private static String dimensionOf(ClientLevel level) {
		return level.dimension().identifier().toString();
	}

	private static double round2(double v) { return Math.round(v * 100.0) / 100.0; }
	private static double round1(double v) { return Math.round(v * 10.0) / 10.0; }
}
