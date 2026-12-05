package com.yoon.lobbylink;

import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.network.chat.Component;

import java.util.function.Supplier;

/**
 * 게임 안에서 쓰는 명령어 (서버에는 전송되지 않는 클라이언트 전용 명령어)
 *   /lobbylink status           연결 상태 보기
 *   /lobbylink key <연동키>      사이트 '모드 연동' 창에서 복사한 키 저장
 *   /lobbylink url <주소>        로비 사이트 주소 저장 (예: http://192.168.0.5)
 *   /lobbylink reconnect        지금 설정으로 다시 연결
 *   /lobbylink on | off         기능 켜기/끄기
 *   /lobbylink zonetitle        구역 이름 표시 상태 (on | off 로 켜고 끄기, test <이름> 으로 모양 미리 보기)
 *   /code <코드>  (또는 /코드 <코드>)  미션 코드를 마크에서 바로 내기\r\n *   /lobbylink help            처음 접속 때 뜨는 안내창 다시 보기\r\n *   /lobbylink fear on|off|volume <0~100>|noise <0~100>|test   엔티티가 가까워질 때의 심장 소리 + 화면 노이즈\r\n *   /lobbylink hud edit         타이머 · 구역 거리 · 리더보드 · 킬로그 · 미션의 위치/크기/굵기/색/테두리를 마우스로 조정하는 화면
 *   /lobbylink hud board|killlog|mission on|off · reset   리더보드 · 킬로그 · 미션 카드 켜고 끄기 · 모양 처음으로
 */
public final class LinkCommands {
	private LinkCommands() {}

	/** 미션 코드를 서버로 보냄 (/code <코드>). 결과는 서버가 화면과 채팅으로 알려 줘요 */
	private static int sendCode(CommandContext<FabricClientCommandSource> ctx, LobbyBridge bridge) {
		String code = StringArgumentType.getString(ctx, "코드").trim();
		if (code.isEmpty()) { say(ctx, "/code <코드> 처럼 코드를 같이 써 주세요."); return 0; }
		if (!bridge.isReady()) { say(ctx, "로비 서버에 연결돼 있지 않아요. (/lobbylink status)"); return 0; }
		JsonObject o = new JsonObject();
		o.addProperty("t", "missionCode");
		o.addProperty("code", code.length() > 40 ? code.substring(0, 40) : code);
		bridge.send(o);
		return 1;
	}

	public static void register(Supplier<LobbyConfig> config, Runnable saveConfig, LobbyBridge bridge, GameHud hud) {
		// 짧은 미션 코드 명령어: /code ABC123  (한글로 /코드 ABC123 도 가능)
		for (String name : new String[] { "code", "코드" }) {
			ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(
				ClientCommands.literal(name)
					.executes(ctx -> { say(ctx, "미션 코드를 내려면 /code <코드> 처럼 써 주세요. 예) /code ABC123"); return 1; })
					.then(ClientCommands.argument("코드", StringArgumentType.greedyString()).executes(ctx -> sendCode(ctx, bridge)))));
		}
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) -> dispatcher.register(
			ClientCommands.literal("lobbylink")
				.executes(ctx -> status(ctx, config, bridge))
				.then(ClientCommands.literal("help").executes(ctx -> { WelcomeScreen.openSoon(); return 1; }))
				.then(ClientCommands.literal("code")
					.then(ClientCommands.argument("코드", StringArgumentType.greedyString()).executes(ctx -> sendCode(ctx, bridge))))
				.then(ClientCommands.literal("coming")
					.executes(ctx -> { say(ctx, "'곧 엔티티가 등장합니다' 연출: " + (config.get().comingFx ? "켜짐" : "꺼짐") + " · 화면 어둡기 " + config.get().comingDark + "% — /lobbylink coming on | off | dark <0~100> | test"); return 1; })
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().comingFx = true; saveConfig.run(); say(ctx, "'곧 엔티티가 등장합니다' 연출을 켰어요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().comingFx = false; saveConfig.run(); say(ctx, "'곧 엔티티가 등장합니다' 연출을 껐어요."); return 1; }))
					.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "'곧 엔티티가 등장합니다' 연출을 미리 보여 줘요. (20초 → 15초, 약 6초)"); hud.comingFx.test(); return 1; }))
					.then(ClientCommands.literal("dark").then(ClientCommands.argument("값", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
						config.get().comingDark = IntegerArgumentType.getInteger(ctx, "값"); saveConfig.run();
						say(ctx, "화면 어둡기: " + config.get().comingDark + "% (낮출수록 게임 화면이 잘 보여요)"); return 1; }))))
				.then(ClientCommands.literal("emote")   // 캐릭터 모션 'L을 가져가' + 음악
					.executes(ctx -> { Emotes.toggle(bridge); return 1; })
					.then(ClientCommands.literal("stop").executes(ctx -> { Emotes.stopSelf(bridge); return 1; }))
					.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "나만 보이는 미리 보기예요. (서버에 알리지 않아요)"); Emotes.test(); return 1; })
							.then(ClientCommands.argument("모션", StringArgumentType.word()).executes(ctx -> {
								String id = StringArgumentType.getString(ctx, "모션");
								if (Emotes.def(id) == null) { say(ctx, "그런 모션이 없어요: " + id + " (" + emoteIds() + ")"); return 0; }
								say(ctx, "나만 보이는 미리 보기예요. (서버에 알리지 않아요)"); Emotes.test(id); return 1; })))
						.then(ClientCommands.literal("play").then(ClientCommands.argument("모션", StringArgumentType.word()).executes(ctx -> {
							String id = StringArgumentType.getString(ctx, "모션");
							if (Emotes.def(id) == null) { say(ctx, "그런 모션이 없어요: " + id + " (" + emoteIds() + ")"); return 0; }
							Emotes.start(bridge, id); return 1; })))
					.then(ClientCommands.literal("status").executes(ctx -> { say(ctx, "캐릭터 모션: 다른 사람 것 " + (config.get().emoteFx ? "보임" : "안 봄") + " · 음악 " + config.get().emoteVolume + "% · 시작하면 3인칭 " + (config.get().emoteFrontCam ? "앞모습" : "뒷모습") + " — 키: 이모트 키(기본 H)를 누르고 있으면 휠이 열려요 · /lobbylink emote [play <" + emoteIds() + ">|stop|test [모션]|others on|off|volume <0~100>|camera front|back]"); return 1; }))
					.then(ClientCommands.literal("others")
						.then(ClientCommands.literal("on").executes(ctx -> { config.get().emoteFx = true; saveConfig.run(); say(ctx, "다른 사람의 모션과 음악을 보고 들어요."); return 1; }))
						.then(ClientCommands.literal("off").executes(ctx -> { config.get().emoteFx = false; saveConfig.run(); say(ctx, "다른 사람의 모션과 음악을 안 봐요. (내 모션은 그대로 나와요)"); return 1; })))
					.then(ClientCommands.literal("volume").then(ClientCommands.argument("값", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
						config.get().emoteVolume = IntegerArgumentType.getInteger(ctx, "값"); saveConfig.run();
						say(ctx, "모션 음악 크기: " + config.get().emoteVolume + "%"); return 1; })))
					.then(ClientCommands.literal("camera")
						.then(ClientCommands.literal("front").executes(ctx -> { config.get().emoteFrontCam = true; saveConfig.run(); say(ctx, "모션을 시작하면 3인칭 앞모습으로 바꿔요."); return 1; }))
						.then(ClientCommands.literal("back").executes(ctx -> { config.get().emoteFrontCam = false; saveConfig.run(); say(ctx, "모션을 시작하면 3인칭 뒷모습으로 바꿔요."); return 1; }))))
				.then(ClientCommands.literal("ghost")   // 사망자(유령) 표시
						.executes(ctx -> { say(ctx, "사망자 유령 표시: " + (config.get().ghostFx ? "켜짐" : "꺼짐") + " — /lobbylink ghost on | off | test (test 는 내 캐릭터를 15초 동안 유령으로 보여 줘요. F5 로 3인칭을 켜세요)"); return 1; })
						.then(ClientCommands.literal("on").executes(ctx -> { config.get().ghostFx = true; saveConfig.run(); say(ctx, "죽은 사람을 유령으로 표시해요."); return 1; }))
						.then(ClientCommands.literal("off").executes(ctx -> { config.get().ghostFx = false; saveConfig.run(); say(ctx, "죽은 사람을 평범하게 그려요."); return 1; }))
						.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "15초 동안 내 캐릭터가 유령으로 보여요. (F5 로 3인칭을 켜 보세요)"); Ghosts.testSelf(); return 1; })))
				.then(ClientCommands.literal("monster")   // (테스트 빌드) 엔티티 괴물 모습 · 변신 연출
						.executes(ctx -> { say(ctx, "엔티티 괴물: " + (config.get().entityFx ? "켜짐" : "꺼짐") + " · 소리 " + config.get().entityVolume + "% · 변신할 때 3인칭 " + (config.get().entityCam ? (config.get().entityCamKeep ? "(끝나도 유지)" : "(끝나면 원래대로)") : "안 바꿈") + " — /lobbylink monster on | off | volume <0~100> | cam on|off|keep | test | stop"); return 1; })
						.then(ClientCommands.literal("on").executes(ctx -> { config.get().entityFx = true; saveConfig.run(); say(ctx, "엔티티를 괴물 모습으로 그려요."); return 1; }))
						.then(ClientCommands.literal("off").executes(ctx -> { config.get().entityFx = false; saveConfig.run(); say(ctx, "엔티티를 평범한 사람 모습으로 그려요."); return 1; }))
						.then(ClientCommands.literal("volume").then(ClientCommands.argument("값", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
							config.get().entityVolume = IntegerArgumentType.getInteger(ctx, "값"); saveConfig.run();
							say(ctx, "괴물 소리 크기: " + config.get().entityVolume + "%"); return 1; })))
						.then(ClientCommands.literal("cam")
							.then(ClientCommands.literal("on").executes(ctx -> { config.get().entityCam = true; config.get().entityCamKeep = false; saveConfig.run(); say(ctx, "변신하는 순간 3인칭으로 바꾸고, 변신이 끝나면 원래대로 돌아와요."); return 1; }))
							.then(ClientCommands.literal("keep").executes(ctx -> { config.get().entityCam = true; config.get().entityCamKeep = true; saveConfig.run(); say(ctx, "변신하는 순간 3인칭으로 바꾸고, 끝나도 3인칭을 유지해요."); return 1; }))
							.then(ClientCommands.literal("off").executes(ctx -> { config.get().entityCam = false; saveConfig.run(); say(ctx, "변신해도 시점을 바꾸지 않아요."); return 1; })))
						.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "내가 90초 동안 괴물이 돼요. 변신 연출(약 5.6초)부터 시작해요. 끝내려면 /lobbylink monster stop"); MonsterFx.testSelf(); return 1; }))
						.then(ClientCommands.literal("stop").executes(ctx -> { say(ctx, "테스트를 끝냈어요."); MonsterFx.stopTest(); return 1; })))
					.then(ClientCommands.literal("countdown")
					.executes(ctx -> { say(ctx, "시작 · 종료 카운트다운 연출: " + (config.get().countdownFx ? "켜짐" : "꺼짐") + " — /lobbylink countdown on | off | test"); return 1; })
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().countdownFx = true; saveConfig.run(); say(ctx, "시작 · 종료 카운트다운 연출을 켰어요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().countdownFx = false; saveConfig.run(); say(ctx, "시작 · 종료 카운트다운 연출을 껐어요."); return 1; }))
					.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "카운트다운 연출을 미리 보여 줘요: 5·4·3·2·1·GO → 5·4·3·2·1·GAME (약 14초)"); hud.countdownFx.test(); return 1; })))
				.then(ClientCommands.literal("endscreen")
					.executes(ctx -> { say(ctx, "게임 종료 화면: " + (config.get().showEndScreen ? "켜짐" : "꺼짐") + " — /lobbylink endscreen on | off | test"); return 1; })
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().showEndScreen = true; saveConfig.run(); say(ctx, "게임 종료 화면을 켰어요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().showEndScreen = false; saveConfig.run(); say(ctx, "게임 종료 화면을 껐어요."); return 1; }))
					.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "게임 종료 화면을 미리 보여 줘요. (약 18초)"); hud.endFx.test(); return 1; })))
				.then(ClientCommands.literal("entitycue")
					.executes(ctx -> { say(ctx, "엔티티 감각(가까운 생존자를 느끼는 맥박): " + (config.get().entityCue ? "켜짐" : "꺼짐") + " — /lobbylink entitycue on | off | test"); return 1; })
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().entityCue = true; saveConfig.run(); say(ctx, "엔티티 감각을 켰어요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().entityCue = false; saveConfig.run(); say(ctx, "엔티티 감각을 껐어요."); return 1; }))
					.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "12초 동안 생존자가 가까워지는 감각을 미리 보여 줘요."); hud.prey.test(); return 1; })))
				.then(ClientCommands.literal("emergency")
					.executes(ctx -> { say(ctx, "긴급 이벤트 연출: " + (config.get().emergencyFx ? "켜짐" : "꺼짐") + " · 경고 화면 어둡기 " + config.get().emergencyDark + "% — /lobbylink emergency on | off | dark <0~100> | test"); return 1; })
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().emergencyFx = true; saveConfig.run(); say(ctx, "긴급 이벤트 경고 화면 · 전용 타이머를 켰어요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().emergencyFx = false; saveConfig.run(); say(ctx, "긴급 이벤트 경고 화면 · 전용 타이머를 껐어요. (결과 문구는 계속 떠요)"); return 1; }))
					.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "긴급 이벤트 연출을 미리 보여 줘요: 경고 화면 6초 → 타이머 10초 → 결과 문구."); hud.emergencyFx.test(); return 1; }))
					.then(ClientCommands.literal("dark").then(ClientCommands.argument("값", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
						config.get().emergencyDark = IntegerArgumentType.getInteger(ctx, "값"); saveConfig.run();
						say(ctx, "경고 화면 어둡기: " + config.get().emergencyDark + "% (100 = 완전히 검게)"); return 1; }))))
				.then(ClientCommands.literal("fear")
					.executes(ctx -> { say(ctx, "엔티티 접근 연출: " + (config.get().fearFx ? "켜짐" : "꺼짐") + " · 소리 " + config.get().fearVolume + "% · 노이즈 " + config.get().fearNoise + "% — /lobbylink fear on | off | volume <0~100> | noise <0~100> | test"); return 1; })
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().fearFx = true; saveConfig.run(); say(ctx, "엔티티가 가까워질 때의 심장 소리와 노이즈를 켰어요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().fearFx = false; saveConfig.run(); say(ctx, "엔티티 접근 연출을 껐어요."); return 1; }))
					.then(ClientCommands.literal("test").executes(ctx -> { say(ctx, "12초 동안 엔티티가 멀리서 다가오는 연출을 미리 보여 줘요."); hud.fear.test(); return 1; }))
					.then(ClientCommands.literal("volume").then(ClientCommands.argument("값", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
						config.get().fearVolume = IntegerArgumentType.getInteger(ctx, "값"); saveConfig.run();
						say(ctx, "심장 소리 크기: " + config.get().fearVolume + "%"); return 1; })))
					.then(ClientCommands.literal("noise").then(ClientCommands.argument("값", IntegerArgumentType.integer(0, 100)).executes(ctx -> {
						config.get().fearNoise = IntegerArgumentType.getInteger(ctx, "값"); saveConfig.run();
						say(ctx, "화면 노이즈 세기: " + config.get().fearNoise + "%"); return 1; }))))
				.then(ClientCommands.literal("status").executes(ctx -> status(ctx, config, bridge)))
				.then(ClientCommands.literal("reconnect").executes(ctx -> {
					bridge.restart();
					say(ctx, "다시 연결을 시도해요. (/lobbylink status 로 확인)");
					return 1;
				}))
				.then(ClientCommands.literal("on").executes(ctx -> {
					config.get().enabled = true;
					saveConfig.run();
					bridge.restart();
					say(ctx, "로비 연동을 켰어요.");
					return 1;
				}))
				.then(ClientCommands.literal("off").executes(ctx -> {
					config.get().enabled = false;
					saveConfig.run();
					bridge.restart();
					say(ctx, "로비 연동을 껐어요.");
					return 1;
				}))
				.then(ClientCommands.literal("zonetitle")
					.executes(ctx -> {
						say(ctx, "구역 이름 표시: " + (config.get().showZoneTitle ? "켜짐" : "꺼짐") + " · 모양: " + (config.get().useSiteStyle ? "사이트 설정을 따름" : "기본 모양(" + config.get().zoneTitleSeconds + "초)") + " — /lobbylink zonetitle on | off | test <이름>");
						return 1;
					})
					.then(ClientCommands.literal("on").executes(ctx -> {
						config.get().showZoneTitle = true;
						saveConfig.run();
						say(ctx, "구역 이름 표시를 켰어요.");
						return 1;
					}))
					.then(ClientCommands.literal("off").executes(ctx -> {
						config.get().showZoneTitle = false;
						saveConfig.run();
						say(ctx, "구역 이름 표시를 껐어요.");
						return 1;
					}))
					.then(ClientCommands.literal("test")
						.then(ClientCommands.argument("이름", StringArgumentType.greedyString()).executes(ctx -> {
							ZoneTitle.show(StringArgumentType.getString(ctx, "이름").trim(), config.get().useSiteStyle ? ZoneTitle.lastStyle() : ZoneStyle.local(config.get().zoneTitleSeconds));   // 모양 확인용 (서버가 없어도 됨 · 사이트에서 마지막으로 받은 모양을 씀)
							return 1;
						}))))
				.then(ClientCommands.literal("hud")   // 게임 화면 표시(역할 · 남은 시간 · 구역 거리 · 생존자 현황 · 사망/준비 안내)
					.executes(ctx -> { say(ctx, "게임 화면 표시: " + (config.get().showGameHud ? "켜짐" : "꺼짐") + " — /lobbylink hud on | off | edit | board on|off | killlog on|off | mission on|off | reset"); return 1; })
					.then(ClientCommands.literal("edit").executes(ctx -> { HudEditScreen.openSoon(); say(ctx, "위치 · 굵기 · 색 · 테두리를 마우스로 조정하는 화면을 열어요."); return 1; }))
					.then(ClientCommands.literal("board")
						.executes(ctx -> { say(ctx, "리더보드 표시: " + (config.get().showBoard ? "켜짐" : "꺼짐") + " — /lobbylink hud board on | off"); return 1; })
						.then(ClientCommands.literal("on").executes(ctx -> { config.get().showBoard = true; saveConfig.run(); say(ctx, "리더보드를 표시해요."); return 1; }))
						.then(ClientCommands.literal("off").executes(ctx -> { config.get().showBoard = false; saveConfig.run(); say(ctx, "리더보드 표시를 껐어요."); return 1; })))
					.then(ClientCommands.literal("killlog")
						.executes(ctx -> { say(ctx, "킬로그 표시: " + (config.get().showKillLog ? "켜짐" : "꺼짐") + " — /lobbylink hud killlog on | off"); return 1; })
						.then(ClientCommands.literal("on").executes(ctx -> { config.get().showKillLog = true; saveConfig.run(); say(ctx, "킬로그를 표시해요."); return 1; }))
						.then(ClientCommands.literal("off").executes(ctx -> { config.get().showKillLog = false; saveConfig.run(); say(ctx, "킬로그 표시를 껐어요."); return 1; })))
					.then(ClientCommands.literal("mission")
						.executes(ctx -> { say(ctx, "미션 카드 표시: " + (config.get().showMission ? "켜짐" : "꺼짐") + " — /lobbylink hud mission on | off"); return 1; })
						.then(ClientCommands.literal("on").executes(ctx -> { config.get().showMission = true; saveConfig.run(); say(ctx, "미션 카드를 표시해요."); return 1; }))
						.then(ClientCommands.literal("off").executes(ctx -> { config.get().showMission = false; saveConfig.run(); say(ctx, "미션 카드 표시를 껐어요."); return 1; })))					.then(ClientCommands.literal("reset").executes(ctx -> {   // 타이머 · 구역 거리 · 생존자 현황 · 리더보드의 위치 · 크기 · 굵기 · 색 · 박스를 처음으로
						config.get().hudTimer = LobbyConfig.defTimer();
						config.get().hudZones = LobbyConfig.defZones();
						config.get().hudKill = LobbyConfig.defKill();
						config.get().hudMission = LobbyConfig.defMission();
						config.get().hudBoard = LobbyConfig.defBoard();
						saveConfig.run();
						say(ctx, "화면 표시 모양을 처음 상태로 되돌렸어요.");
						return 1;
					}))
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().showGameHud = true; saveConfig.run(); say(ctx, "게임 화면 표시를 켰어요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().showGameHud = false; saveConfig.run(); say(ctx, "게임 화면 표시를 껐어요."); return 1; })))
				.then(ClientCommands.literal("chat")   // 사이트 채팅을 마크 채팅창에
					.executes(ctx -> { say(ctx, "사이트 채팅 표시: " + (config.get().showSiteChat ? "켜짐" : "꺼짐") + " — /lobbylink chat on | off"); return 1; })
					.then(ClientCommands.literal("on").executes(ctx -> { config.get().showSiteChat = true; saveConfig.run(); say(ctx, "사이트 채팅을 마크 채팅창에 표시해요."); return 1; }))
					.then(ClientCommands.literal("off").executes(ctx -> { config.get().showSiteChat = false; saveConfig.run(); say(ctx, "사이트 채팅 표시를 껐어요."); return 1; })))
				.then(ClientCommands.literal("key")
					.then(ClientCommands.argument("연동키", StringArgumentType.word()).executes(ctx -> {
						config.get().modKey = StringArgumentType.getString(ctx, "연동키").trim();
						saveConfig.run();
						bridge.restart();
						say(ctx, "연동 키를 저장하고 연결을 시도해요. (/lobbylink status)");
						return 1;
					})))
				.then(ClientCommands.literal("url")
					.then(ClientCommands.argument("주소", StringArgumentType.greedyString()).executes(ctx -> {
						config.get().serverUrl = StringArgumentType.getString(ctx, "주소").trim();
						saveConfig.run();
						bridge.restart();
						say(ctx, "사이트 주소를 저장하고 연결을 시도해요: " + config.get().serverUrl);
						return 1;
					})))
		));
	}

	private static int status(CommandContext<FabricClientCommandSource> ctx, Supplier<LobbyConfig> config, LobbyBridge bridge) {
		LobbyConfig c = config.get();
		String state = switch (bridge.state()) {
			case CONNECTED -> "연결됨";
			case CONNECTING -> "연결 중";
			case WAITING -> "재연결 대기";
			case AUTH_FAILED -> "거절됨";
			case NO_KEY -> "설정 필요";
			case OFF -> "꺼짐";
		};
		say(ctx, "[" + state + "] " + bridge.detail());
		say(ctx, "사이트: " + c.serverUrl + " · 연동 키: " + (c.modKey.isEmpty() ? "없음" : "설정됨 (" + c.modKey.substring(0, Math.min(4, c.modKey.length())) + "…)"));
		return 1;
	}

	/** 'takel|shaco' 처럼 쓸 수 있는 모션 id 목록 (안내 문구용) */
	private static String emoteIds() {
		StringBuilder sb = new StringBuilder();
		for (Emotes.Def d : Emotes.DEFS) { if (sb.length() > 0) sb.append('|'); sb.append(d.id()); }
		return sb.toString();
	}

	private static void say(CommandContext<FabricClientCommandSource> ctx, String text) {
		ctx.getSource().sendFeedback(Component.literal("[로비 연동] " + text));
	}
}
