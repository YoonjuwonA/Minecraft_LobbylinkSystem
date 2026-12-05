package com.yoon.lobbylink;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.resources.Identifier;

import java.util.function.Supplier;

/**
 * 단축키 (마인크래프트 설정 → 조작 → "Backrooms Lobby" 에서 바꿀 수 있어요)
 *  · 사망 시 명령어 키 (기본 B) : 게임 중 죽었을 때 누르면 설정한 명령어(기본 /back)를 자동으로 보냄 — 죽은 상태가 아니면 아무것도 안 보냄
 *  · 준비 완료/취소 키 (기본 R)  : 사이트의 '준비 완료' 버튼을 누른 것과 같음 (대기실에서)
 *  · 관전/참가 전환 키 (기본 G)  : 사이트의 '관전하기 / 게임에 참가하기' 버튼과 같음 (대기실에서)
 * 사이트 조작은 로비 서버로 {"t":"action","a":"toggleReady" | "toggleSpectator"} 를 보내서 하고, 서버가 결과를 채팅으로 알려 줘요.
 */
public final class Keys {
	private static KeyMapping back, ready, spectate, hudEdit, emote;

	private Keys() {}

	public static void register(Supplier<LobbyConfig> config, LobbyBridge bridge, GameHud hud) {
		KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "main"));
		back = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lobbylink.back", InputConstants.KEY_B, cat));
		ready = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lobbylink.ready", InputConstants.KEY_R, cat));
		spectate = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lobbylink.spectate", InputConstants.KEY_G, cat));
		emote = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lobbylink.emote", InputConstants.KEY_H, cat));   // 이모트 휠 (누르는 동안 열려 있고, 떼면 고른 모션 시작)
		hudEdit = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.lobbylink.hudedit", InputConstants.UNKNOWN.getValue(), cat));   // 기본은 비어 있음 (/lobbylink hud edit 로도 열 수 있어요)

		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			GameHud.backKeyLabel = back.getTranslatedKeyMessage().getString();
			Runnable save = () -> config.get().save(FabricLoader.getInstance().getConfigDir().resolve("lobbylink.json"));
			HudEditScreen.tick(mc, config, save, hud);
			WelcomeScreen.tick(mc, config, save, bridge);
			hud.tick(mc);
			if (mc.player == null) return;
			while (back.consumeClick()) sendBack(mc, config.get(), hud);
			while (ready.consumeClick()) action(bridge, "toggleReady");
			while (spectate.consumeClick()) action(bridge, "toggleSpectator");
			while (hudEdit.consumeClick()) HudEditScreen.openSoon();
			boolean emotePressed = false;
			while (emote.consumeClick()) emotePressed = true;
			if (emotePressed && mc.gui.screen() == null) openEmoteWheel(mc, bridge);
		});
	}

	/**
	 * 이모트 키를 누르면 휠을 열어요. 화면을 열면 마크가 눌린 키를 전부 놓은 것으로 처리하니, 열기 전에 아직 누르고 있는지 먼저 봐 둬요:
	 * 이미 뗀 뒤(아주 짧게 톡 친 경우)라면 휠을 열지 않고, 모션 중이었으면 멈추기만 해요 (예전 'H 한 번 = 껐다 켰다' 느낌 그대로).
	 */
	private static void openEmoteWheel(Minecraft mc, LobbyBridge bridge) {
		if (emote.isDown()) mc.setScreenAndShow(new EmoteWheelScreen(emote, bridge));
		else if (Emotes.selfActive()) Emotes.stopSelf(bridge);
	}

	private static void sendBack(Minecraft mc, LobbyConfig c, GameHud hud) {
		if (!hud.isDeadInGame()) { GameHud.say("사망했을 때만 쓸 수 있어요. (/" + c.deathCommand + " 자동 입력)"); return; }
		ClientPacketListener conn = mc.getConnection();
		if (conn == null) return;
		conn.sendCommand(c.deathCommand);   // 맨 앞의 / 없이 보냄
	}

	private static void action(LobbyBridge bridge, String name) {
		if (!bridge.isReady()) { GameHud.say("로비 서버에 연결돼 있지 않아요. (/lobbylink status)"); return; }
		JsonObject o = new JsonObject();
		o.addProperty("t", "action");
		o.addProperty("a", name);
		bridge.send(o);
	}
}
