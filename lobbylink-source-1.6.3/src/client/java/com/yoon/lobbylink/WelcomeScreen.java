package com.yoon.lobbylink;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 모드를 설치하고 처음 월드에 들어왔을 때 한 번 뜨는 안내창 (/lobbylink help 로 다시 볼 수 있어요)
 *  · 쪽마다 한 가지씩: 연동 · 화면 표시 · 미션 코드 입력 · 엔티티가 가까워질 때 · 단축키와 명령어
 *  · ←/→ 키 또는 아래 버튼으로 넘기고, Esc 로 닫아요
 */
public final class WelcomeScreen extends Screen {
	private static int pendingTicks = 0;
	private static boolean autoChecked = false;   // 이번 게임 실행에서 자동 안내 여부를 이미 확인했는지
	private static int worldTicks = 0;

	/** 명령어(/lobbylink help)로 다시 열 때: 채팅창이 닫힌 뒤에 열도록 몇 틱 뒤에 */
	public static void openSoon() { pendingTicks = 3; }

	/** 게임 틱마다: (1) 처음 접속이면 월드에 들어와 잠깐 뒤에 자동으로 열고 (2) 명령어로 요청받았으면 열기 */
	public static void tick(Minecraft mc, Supplier<LobbyConfig> config, Runnable save, LobbyBridge bridge) {
		if (mc.player == null || mc.level == null) { worldTicks = 0; return; }
		worldTicks++;
		boolean open = false;
		if (pendingTicks > 0 && --pendingTicks == 0) open = true;
		if (!autoChecked && worldTicks > 50) {   // 월드에 들어오고 2.5초 뒤 — 로딩 화면이 끝난 다음
			autoChecked = true;
			if (!config.get().welcomeShown) {
				config.get().welcomeShown = true;
				save.run();
				open = true;
			}
		}
		if (open && !(mc.gui.screen() instanceof WelcomeScreen)) mc.setScreenAndShow(new WelcomeScreen(config, bridge));
	}

	private record Page(String title, List<String> lines) {}

	private final Supplier<LobbyConfig> config;
	private final LobbyBridge bridge;
	private int page = 0;
	private long openedAt = 0;
	private Button prev, next;

	public WelcomeScreen(Supplier<LobbyConfig> config, LobbyBridge bridge) {
		super(Component.literal("Backrooms Lobby Link 안내"));
		this.config = config;
		this.bridge = bridge;
	}

	private List<Page> pages() {
		LobbyConfig c = config.get();
		List<Page> p = new ArrayList<>();
		String link = switch (bridge.state()) {
			case CONNECTED -> "§a[연결됨] 로비 사이트와 연결돼 있어요. (" + bridge.detail() + ")";
			case NO_KEY -> "§e! 아직 연동 키가 없어요. 사이트에서 키를 복사해서 §f/lobbylink key <키>§e 로 넣어 주세요.";
			case AUTH_FAILED -> "§c[거절됨] 연동 키가 맞지 않아요. 사이트의 '모드 연동' 창에서 키를 다시 복사해 §f/lobbylink key <키>§c 로 넣어 주세요.";
			case OFF -> "§7모드가 꺼져 있어요. §f/lobbylink on§7 으로 켤 수 있어요.";
			default -> "§7로비 사이트에 연결하는 중이에요… (§f/lobbylink status§7 로 확인)";
		};
		p.add(new Page("환영해요!", List.of(
			"이 모드는 로비 사이트와 마인크래프트를 이어 줘요.",
			"게임이 시작되면 사이트에서 보던 정보를 마크 화면에서 바로 볼 수 있어요.",
			"",
			"§b연동 방법§f (한 번만 하면 돼요)",
			"1. 사이트에 로그인 → 설정 → '모드 연동' 창에서 키 복사",
			"2. 마크 채팅창에 §f/lobbylink key <복사한 키>",
			"3. 사이트 주소가 다르면 §f/lobbylink url <주소>",
			"",
			link,
			"§7(§f/lobbylink status§7 로 언제든 연결 상태를 볼 수 있어요)")));
		p.add(new Page("게임 화면", List.of(
			"게임이 시작되면 이런 정보가 화면에 떠요.",
			"",
			"§e위쪽 가운데§f  남은 시간 · 내 역할 · 능력",
			"§e왼쪽 위§f  가야 할 구역까지의 거리",
			"§e오른쪽 중앙§f  리더보드 (사이트와 같은 순위)",
			"§e오른쪽 위§f  킬로그 (킬이 나면 잠깐 떴다 사라져요)",
			"§e왼쪽 중앙§f  미션 카드 (미션 내용 · 보상 · 남은 시간)",
			"",
			"§e특별 연출§f  긴급 이벤트 경고 화면 · 전용 타이머 · 시작/종료 카운트다운 · 곧 엔티티가 등장합니다 · 게임 종료 화면",
			"",
			"위치 · 크기 · 색은 §f/lobbylink hud edit §f에서 마우스로 끌어서,",
			"효과(소리 · 노이즈 · 긴급 · 카운트다운 · 종료 화면)는 거기 §f[효과 설정]§f 에서 바꿔요.")));
		p.add(new Page("미션 코드 입력", List.of(
			"미션 코드는 사이트까지 가지 않아도 마크에서 바로 낼 수 있어요.",
			"",
			"§e/code §f코드",
			"§7예)  §f/code ABC123",
			"",
			"· 대소문자 · 띄어쓰기 · 0/O · 1/I 는 헷갈려도 같은 글자로 봐요",
			"· 아직 수락 전이어도 코드를 내면 자동으로 수락돼요",
			"· 맞으면 화면에 '미션 성공!'이 뜨고 점수가 올라가요",
			"· '/코드 코드' 로도 똑같이 쓸 수 있어요")));
		p.add(new Page("엔티티가 가까워지면", List.of(
			"§e생존자§f 엔티티가 32m 안으로 오면 몸이 먼저 알아채요.",
			"§c♥§f 심장 소리가 점점 빨라지고 커져요. 화면 가장자리가 어두워지고 노이즈가 심해져요.",
			"",
			"§e엔티티§f 가까운 생존자(16m 안)를 낮은 맥박과 약한 붉은 가장자리로 느껴요. (방향은 몰라요)",
			"",
			"소리 · 노이즈는 §f/lobbylink hud edit §f의 §f[효과 설정]§f 에서 바꾸거나,",
			"§7효과 설정 화면 아래쪽 [미리보기] 버튼으로 바로 확인할 수 있어요. (지금 소리 " + c.fearVolume + " · 노이즈 " + c.fearNoise + ")",
			"§f/lobbylink fear off§7  끄기 · §f/lobbylink entitycue off§7  엔티티 감각 끄기")));
		p.add(new Page("단축키와 명령어", List.of(
			"§e단축키§f (마크 설정 → 조작 → Backrooms Lobby 에서 바꿀 수 있어요)",
			"· §fR§f  준비 완료 / 취소      · §fG§f  관전 / 참가 전환",
			"",
			"§e자주 쓰는 명령어",
			"· §f/code <코드>§f  미션 코드 내기",
			"· §f/lobbylink status§f  연결 상태 · §f/lobbylink reconnect§f  다시 연결",
			"· §f/lobbylink hud edit§f  화면 표시 조정 · §f/lobbylink chat off§f  사이트 채팅 끄기",
			"· §f/lobbylink zonetitle off§f  구역 이름 표시 끄기",
			"",
			"§7이 안내는 §f/lobbylink help§7 로 언제든 다시 볼 수 있어요.")));
		return p;
	}

	@Override
	protected void init() {
		openedAt = System.currentTimeMillis();
		int bw = 80, y = height / 2 + 86;
		prev = addRenderableWidget(Button.builder(Component.literal("◀ 이전"), b -> go(-1)).bounds(width / 2 - 130, y, bw, 20).build());
		next = addRenderableWidget(Button.builder(Component.literal("다음 ▶"), b -> go(1)).bounds(width / 2 + 50, y, bw, 20).build());
		addRenderableWidget(Button.builder(Component.literal("닫기"), b -> onClose()).bounds(width / 2 - 40, y, 80, 20).build());
		refresh();
	}

	private void go(int d) {
		int n = pages().size();
		if (page + d >= n) { onClose(); return; }
		page = Math.max(0, page + d);
		openedAt = System.currentTimeMillis() - 120;   // 쪽이 바뀔 때도 살짝 떠오르게
		refresh();
	}

	private void refresh() {
		int n = pages().size();
		prev.active = page > 0;
		next.setMessage(Component.literal(page >= n - 1 ? "시작하기" : "다음 ▶"));
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (e.key() == InputConstants.KEY_RIGHT) { go(1); return true; }
		if (e.key() == InputConstants.KEY_LEFT) { go(-1); return true; }
		return super.keyPressed(e);
	}

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
		g.fill(0, 0, width, height, 0x90000000);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
		extractBackground(g, mx, my, delta);
		float t = Math.min(1f, (System.currentTimeMillis() - openedAt) / 260f);
		float e = 1f - (1f - t) * (1f - t) * (1f - t);
		int off = Math.round((1f - e) * 10), a = Math.max(4, Math.round(e * 255));
		int pw = Math.min(width - 16, 340), ph = 190;
		int px = (width - pw) / 2, py = height / 2 - 96 + off;
		g.fill(px - 1, py - 1, px + pw + 1, py + ph + 1, (Math.round(a * 0.6f) << 24) | 0x7FB8FF);
		g.fill(px, py, px + pw, py + ph, (Math.round(a * 0.92f) << 24) | 0x0E1118);

		List<Page> ps = pages();
		page = Math.min(page, ps.size() - 1);
		Page pg = ps.get(page);
		int white = (a << 24) | 0xFFFFFF;
		g.centeredText(font, "Backrooms Lobby Link", width / 2, py + 8 - 0, (a << 24) | 0x7FB8FF);
		g.centeredText(font, "§l" + pg.title(), width / 2, py + 20, (a << 24) | 0xFFD54A);
		int y = py + 38;
		for (String raw : pg.lines()) {
			if (raw.isEmpty()) { y += 5; continue; }
			for (String ln : wrap(raw, pw - 24)) {
				g.text(font, ln, px + 12, y, white, false);
				y += 11;
			}
		}
		// 쪽 표시 점
		int n = ps.size(), dx = width / 2 - (n * 10) / 2 + 3;
		for (int i = 0; i < n; i++) g.fill(dx + i * 10, py + ph - 9, dx + i * 10 + 5, py + ph - 4, i == page ? 0xFFFFD54A : 0x60FFFFFF);
		super.extractRenderState(g, mx, my, delta);
	}

	/** 폭에 맞게 줄바꿈 (§ 색 코드는 폭 계산에 안 들어가고, 줄이 바뀌어도 색은 이어짐) */
	private List<String> wrap(String s, int maxW) {
		List<String> out = new ArrayList<>();
		StringBuilder cur = new StringBuilder();
		String carry = "";
		for (int i = 0; i < s.length(); i++) {
			char ch = s.charAt(i);
			cur.append(ch);
			if (ch == '§' && i + 1 < s.length()) { cur.append(s.charAt(++i)); continue; }
			if (font.width(cur.toString()) > maxW) {
				int cut = cur.length() - 1;
				int sp = cur.lastIndexOf(" ");
				if (sp > cur.length() / 3) cut = sp;
				String line = cur.substring(0, cut).stripTrailing();
				out.add(carry + line);
				carry = lastColor(carry + line);
				String rest = cur.substring(cut).stripLeading();
				cur = new StringBuilder(rest);
			}
		}
		if (cur.length() > 0) out.add(carry + cur);
		return out;
	}

	private static String lastColor(String s) {
		int i = s.lastIndexOf('§');
		return i >= 0 && i + 1 < s.length() ? s.substring(i, i + 2) : "";
	}

	@Override public boolean isPauseScreen() { return false; }
}
