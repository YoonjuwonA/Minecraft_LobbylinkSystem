package com.yoon.lobbylink;

import com.google.gson.JsonObject;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;

import java.nio.file.Path;

/**
 * Backrooms Lobby Link — 클라이언트 전용 모드.
 * 이 PC의 마인크래프트가 이미 알고 있는 정보(내 좌표 · 주변 플레이어 · 사망/킬 메시지)만
 * 로비 서버로 보냅니다. 서버 모드나 로그 파일 읽기가 필요 없고, 서버(월드)에는 아무것도 전송하지 않아요.
 */
public class LobbyLinkClient implements ClientModInitializer {
	/** 모드 ↔ 서버 메시지 규격 번호 (서버의 modbridge.js MOD_PROTO 와 비교해서 한쪽이 옛 버전이면 알려 줌). 새 메시지를 추가하면 같이 올리세요 */
	public static final int PROTO = 3;

	private static LobbyConfig config;
	private static LobbyBridge bridge;

	/** 지금 쓰는 설정 (다른 클래스에서 읽기용) */
	public static LobbyConfig config() { return config; }

	@Override
	public void onInitializeClient() {
		Path file = FabricLoader.getInstance().getConfigDir().resolve("lobbylink.json");
		config = LobbyConfig.load(file);

		String modVersion = FabricLoader.getInstance().getModContainer(LobbyLink.MOD_ID)
			.map(c -> c.getMetadata().getVersion().getFriendlyString()).orElse("dev");

		bridge = new LobbyBridge(() -> config, () -> hello(modVersion));
		new GameWatcher(bridge, () -> config).register();
		ZoneTitle.register();   // 구역 효과음 구역에 들어가면 화면에 구역 이름 띄우기
		GameHud hud = new GameHud(() -> config);   // 게임 중 역할 · 남은 시간 · 구역 거리 · 사망/준비 안내 · 사이트 채팅
		hud.register();
		bridge.setGameListener(hud::onMessage);
		Keys.register(() -> config, bridge, hud);   // 단축키: 준비 완료 · 관전 전환 · 모션
		Emotes.register(() -> config, bridge);      // 캐릭터 모션 ('L을 가져가' + 음악)
		Ghosts.register(() -> config);              // 사망자(유령) 표시
		MonsterFx.register();                       // 엔티티 괴물 모습 · 변신 연출 · 소리
		bridge.setZoneListener(msg -> {
			boolean preview = msg.has("preview") && msg.get("preview").isJsonPrimitive() && msg.get("preview").getAsBoolean();   // 어드민의 '내 마크에서 미리보기'는 내 켜기/끄기 설정과 상관없이 보여 줌
			if (!config.showZoneTitle && !preview) return;
			ZoneStyle fallback = ZoneStyle.local(config.zoneTitleSeconds);
			ZoneStyle s = config.useSiteStyle && msg.has("style") && msg.get("style").isJsonObject() ? ZoneStyle.fromJson(msg.getAsJsonObject("style"), fallback) : fallback;
			ZoneTitle.show(msg.get("name").getAsString(), s);
		});
		LinkCommands.register(() -> config, () -> config.save(file), bridge, hud);

		// 게임이 완전히 켜진 뒤에 연결 시작 (로그인 정보가 준비된 뒤)
		ClientLifecycleEvents.CLIENT_STARTED.register(client -> bridge.restart());
		ClientLifecycleEvents.CLIENT_STOPPING.register(client -> bridge.stop());

		LobbyLink.LOGGER.info("Backrooms Lobby Link {} 시작 — 설정 파일: {}", modVersion, file);
	}

	/** 연결 직후 서버에 보내는 로그인 메시지: 내 마크 닉네임 + 연동 키 */
	private static JsonObject hello(String modVersion) {
		Minecraft mc = Minecraft.getInstance();
		JsonObject o = new JsonObject();
		o.addProperty("t", "hello");
		o.addProperty("mc", mc.getUser().getName());
		// (내 UUID 도 보내지 않아요 — 닉네임 + 연동 키만으로 충분해요)
		o.addProperty("key", config.modKey);
		o.addProperty("ver", modVersion);
		o.addProperty("game", "26.3");
		o.addProperty("proto", PROTO);
		return o;
	}
}
