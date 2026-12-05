package com.yoon.lobbylink;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.function.Supplier;

/**
 * 게임 화면 표시(타이머 · 구역 거리 · 리더보드 · 킬로그 · 미션)의 모양을 게임 안에서 바꾸는 화면 — /lobbylink hud edit
 *  · 덩어리를 마우스로 끌어서 위치 이동 (방향키로 미세 조정, Shift 를 누르면 크게)
 *  · 아래 버튼: 굵게 · 글자 외곽선 · 크기 · 박스 진하기(투명도) · 글자색(견본 / #RRGGBB 직접 입력) · 이 항목 처음 모양으로
 *  · Esc 또는 [완료] 를 누르면 저장하고 닫아요
 * 이 화면이 열려 있는 동안은 실제 게임 정보 대신 견본 내용으로 보여 줘요.
 */
public final class HudEditScreen extends Screen {
	/** 이 화면이 열려 있는지 (열려 있으면 GameHud 가 실제 표시를 멈추고 이 화면이 견본을 대신 그림) */
	static volatile boolean active = false;
	private static int pendingTicks = 0;

	/** 명령어 실행 직후에 바로 열면 채팅창이 닫히면서 같이 닫혀 버려서, 몇 틱 뒤에 열어요 */
	public static void openSoon() { pendingTicks = 3; }

	public static void tick(Minecraft mc, Supplier<LobbyConfig> config, Runnable save, GameHud hud) {
		if (pendingTicks > 0 && --pendingTicks == 0 && mc.player != null) mc.setScreenAndShow(new HudEditScreen(config, save, hud));
	}

	private static final int[] SWATCH = { 0xFFFFFF, 0xFFD54A, 0x55FF7F, 0x55FFFF, 0xFF5555, 0xFF8AD8, 0xFFA94D };
	private static final String[] TAB_NAMES = { "타이머", "구역 거리", "리더보드", "킬로그", "미션" };
	private static final int ROW = 21, PANEL_H = 14 + ROW * 4 + 6;

	private final Supplier<LobbyConfig> config;
	private final Runnable save;
	private final GameHud hud;

	private GameHud.Kind sel = GameHud.Kind.TIMER, dragging = null;
	private double grabDx, grabDy;
	private boolean dirty = false, syncing = false;

	private final Button[] tabs = new Button[5];
	private Button boldBtn, outlineBtn, boardBtn, killBtn, missionBtn, fearBtn, cueBtn, emBtn, endBtn, cdBtn, comingBtn, pageBtn;
	private boolean fxPage = false;   // false = 위치 조정 · true = 효과 설정
	private final java.util.List<net.minecraft.client.gui.components.AbstractWidget> posWidgets = new java.util.ArrayList<>(), fxWidgets = new java.util.ArrayList<>();
	private <T extends net.minecraft.client.gui.components.AbstractWidget> T addPos(T w) { posWidgets.add(w); return addRenderableWidget(w); }
	private <T extends net.minecraft.client.gui.components.AbstractWidget> T addFx(T w) { fxWidgets.add(w); return addRenderableWidget(w); }
	private ValueSlider sizeSlider, boxSlider;
	private EditBox hexBox;
	private int panelX, panelY, panelW;

	public HudEditScreen(Supplier<LobbyConfig> config, Runnable save, GameHud hud) {
		super(Component.literal("화면 표시 조정"));
		this.config = config;
		this.save = save;
		this.hud = hud;
	}

	private LobbyConfig.HudItem item() { return hud.item(sel); }

	@Override
	protected void init() {
		active = true;
		panelW = Math.min(width - 4, 380);
		panelX = (width - panelW) / 2;
		panelY = height - PANEL_H - 2;
		int x, y;

		// 1줄: 항목 고르기
		y = panelY + 14;
		x = panelX;
		GameHud.Kind[] ks = GameHud.Kind.values();
		int tabW = (panelW - 8 - 70) / 5;
		for (int i = 0; i < 5; i++) {
			final GameHud.Kind k = ks[i];
			tabs[i] = addPos(Button.builder(Component.literal(TAB_NAMES[i]), b -> { sel = k; refresh(); }).bounds(x, y, tabW, 18).build());
			x += tabW + 2;
		}

		// 2줄: 굵게 · 글자 외곽선 · 크기 · 박스 진하기
		y += ROW;
		x = panelX;
		boldBtn = addPos(Button.builder(Component.empty(), b -> { item().bold = !item().bold; dirty = true; refresh(); }).bounds(x, y, 56, 18).build());
		x += 58;
		outlineBtn = addPos(Button.builder(Component.empty(), b -> { item().outline = !item().outline; dirty = true; refresh(); }).bounds(x, y, 66, 18).build());
		x += 68;
		int sw = (panelX + panelW - x - 2) / 2;
		sizeSlider = addPos(new ValueSlider(x, y, sw, 18, "크기", 50, 250, () -> item().size, v -> item().size = v));
		x += sw + 2;
		boxSlider = addPos(new ValueSlider(x, y, panelX + panelW - x, 18, "박스", 0, 100, () -> item().box, v -> item().box = v));

		// 3줄: 글자색 · 처음 모양으로
		y += ROW;
		x = panelX;
		for (int c : SWATCH) {
			final int rgb = c;
			addPos(Button.builder(Component.literal("■").withStyle(Style.EMPTY.withColor(rgb)), b -> { item().color = String.format("#%06X", rgb); dirty = true; refresh(); }).bounds(x, y, 18, 18).build());
			x += 19;
		}
		x += 1;
		addPos(Button.builder(Component.literal("기본색"), b -> { item().color = ""; dirty = true; refresh(); }).bounds(x, y, 38, 18).build());
		x += 40;
		hexBox = addPos(new EditBox(font, x, y, 58, 18, Component.literal("글자색")));
		hexBox.setMaxLength(7);
		hexBox.setHint(Component.literal("#RRGGBB"));
		hexBox.setResponder(s -> {
			if (syncing) return;
			String t = s.trim();
			if (t.startsWith("#")) t = t.substring(1);
			if (t.matches("[0-9a-fA-F]{6}")) { item().color = "#" + t.toUpperCase(); dirty = true; }
		});
		x += 60;
		addPos(Button.builder(Component.literal("처음 모양으로"), b -> {
			LobbyConfig.HudItem d = switch (sel) { case TIMER -> LobbyConfig.defTimer(); case ZONES -> LobbyConfig.defZones(); case BOARD -> LobbyConfig.defBoard(); case KILL -> LobbyConfig.defKill(); case MISSION -> LobbyConfig.defMission(); };
			item().copyFrom(d);
			dirty = true;
			refresh();
		}).bounds(x, y, panelX + panelW - x, 18).build());

		// 4줄: 리더보드 · 킬로그 · 미션 카드 켜기/끄기 · 완료
		y += ROW;
		x = panelX;
		boardBtn = addPos(Button.builder(Component.empty(), b -> { config.get().showBoard = !config.get().showBoard; dirty = true; refresh(); }).bounds(x, y, 82, 18).build());
		x += 84;
		killBtn = addPos(Button.builder(Component.empty(), b -> { config.get().showKillLog = !config.get().showKillLog; dirty = true; refresh(); }).bounds(x, y, 82, 18).build());
		x += 84;
		missionBtn = addPos(Button.builder(Component.empty(), b -> { config.get().showMission = !config.get().showMission; dirty = true; refresh(); }).bounds(x, y, 82, 18).build());
		addRenderableWidget(Button.builder(Component.literal("완료"), b -> onClose()).bounds(panelX + panelW - 62, y, 62, 18).build());
		// ---- 효과 설정 쪽 (위의 [효과 설정] 버튼으로 바꿔 봄): 심장 소리 · 노이즈 · 엔티티 감각 · 긴급 이벤트 · 종료 화면 · 미리보기
		int y1 = panelY + 14, y2 = y1 + ROW, y3 = y2 + ROW, y4 = y3 + ROW, fx = panelX;
		fearBtn = addFx(Button.builder(Component.empty(), b -> { config.get().fearFx = !config.get().fearFx; dirty = true; refresh(); }).bounds(fx, y1, 84, 18).build());
		int half = (panelW - 84 - 70 - 6) / 2;
		addFx(new ValueSlider(fx + 86, y1, half, 18, "소리", 0, 100, () -> config.get().fearVolume, v -> config.get().fearVolume = v));
		addFx(new ValueSlider(fx + 88 + half, y1, half, 18, "노이즈", 0, 100, () -> config.get().fearNoise, v -> config.get().fearNoise = v));
		cueBtn = addFx(Button.builder(Component.empty(), b -> { config.get().entityCue = !config.get().entityCue; dirty = true; refresh(); }).bounds(fx, y2, 100, 18).build());
		emBtn = addFx(Button.builder(Component.empty(), b -> { config.get().emergencyFx = !config.get().emergencyFx; dirty = true; refresh(); }).bounds(fx + 102, y2, 86, 18).build());
		addFx(new ValueSlider(fx + 190, y2, panelW - 190, 18, "경고 화면 어둡기", 0, 100, () -> config.get().emergencyDark, v -> config.get().emergencyDark = v));
		endBtn = addFx(Button.builder(Component.empty(), b -> { config.get().showEndScreen = !config.get().showEndScreen; dirty = true; refresh(); }).bounds(fx, y3, 100, 18).build());
		cdBtn = addFx(Button.builder(Component.empty(), b -> { config.get().countdownFx = !config.get().countdownFx; dirty = true; refresh(); }).bounds(fx + 102, y3, 100, 18).build());
		comingBtn = addFx(Button.builder(Component.empty(), b -> { config.get().comingFx = !config.get().comingFx; dirty = true; refresh(); }).bounds(fx + 204, y3, 84, 18).build());
		addFx(new ValueSlider(fx + 290, y3, panelW - 290, 18, "어둡기", 0, 100, () -> config.get().comingDark, v -> config.get().comingDark = v));
		// 맨 아랫줄: 연출 미리보기 (이름 버튼을 누르면 그 연출이 바로 나와요)
		String[] pv = { "공포", "감각", "긴급", "종료", "카운트", "등장" };
		Runnable[] act = { () -> hud.fear.test(), () -> hud.prey.test(), () -> hud.emergencyFx.test(), () -> hud.endFx.test(), () -> hud.countdownFx.test(), () -> hud.comingFx.test() };
		int px = fx;
		for (int i = 0; i < pv.length; i++) {
			final Runnable r = act[i];
			addFx(Button.builder(Component.literal(pv[i]), b -> r.run()).bounds(px, y4, 44, 18).build());
			px += 46;
		}		// 위치 조정 ↔ 효과 설정 전환 (맨 윗줄 오른쪽)
		pageBtn = addRenderableWidget(Button.builder(Component.empty(), b -> { fxPage = !fxPage; refresh(); }).bounds(panelX + panelW - 68, panelY + 14, 68, 18).build());
		refresh();
	}

	/** 선택한 항목의 값을 버튼 · 슬라이더 · 입력칸에 반영 */
	private void refresh() {
		LobbyConfig.HudItem it = item();
		GameHud.Kind[] ks = GameHud.Kind.values();
		for (int i = 0; i < 5; i++) tabs[i].setMessage(Component.literal((ks[i] == sel ? "▶ " : "") + TAB_NAMES[i]));
		boldBtn.setMessage(Component.literal("굵게: " + (it.bold ? "켬" : "끔")));
		outlineBtn.setMessage(Component.literal("글자 외곽선: " + (it.outline ? "켬" : "끔")));
		killBtn.setMessage(Component.literal("킬로그: " + (config.get().showKillLog ? "켬" : "끔")));
		missionBtn.setMessage(Component.literal("미션: " + (config.get().showMission ? "켬" : "끔")));
		boardBtn.setMessage(Component.literal("리더보드: " + (config.get().showBoard ? "켬" : "끔")));
		sizeSlider.syncFromItem();
		boxSlider.syncFromItem();
		fearBtn.setMessage(Component.literal("심장소리: " + (config.get().fearFx ? "켬" : "끔")));
		cueBtn.setMessage(Component.literal("엔티티 감각: " + (config.get().entityCue ? "켬" : "끔")));
		emBtn.setMessage(Component.literal("긴급 연출: " + (config.get().emergencyFx ? "켬" : "끔")));
		endBtn.setMessage(Component.literal("종료 화면: " + (config.get().showEndScreen ? "켬" : "끔")));
		comingBtn.setMessage(Component.literal("등장 문구: " + (config.get().comingFx ? "켬" : "끔")));
		cdBtn.setMessage(Component.literal("카운트다운: " + (config.get().countdownFx ? "켬" : "끔")));
		pageBtn.setMessage(Component.literal(fxPage ? "◀ 위치 조정" : "효과 설정 ▶"));
		for (var w : posWidgets) w.visible = !fxPage;
		for (var w : fxWidgets) w.visible = fxPage;
		syncing = true;
		if (!it.color.equals(hexBox.getValue())) hexBox.setValue(it.color);
		syncing = false;
	}

	/** 값 슬라이더: min~max 의 정수를 getter/setter 로 읽고 씀 (크기 %, 박스 진하기 %) */
	private final class ValueSlider extends AbstractSliderButton {
		private final String label;
		private final int min, max;
		private final java.util.function.IntSupplier get;
		private final java.util.function.IntConsumer set;

		ValueSlider(int x, int y, int w, int h, String label, int min, int max, java.util.function.IntSupplier get, java.util.function.IntConsumer set) {
			super(x, y, w, h, Component.empty(), 0);
			this.label = label; this.min = min; this.max = max; this.get = get; this.set = set;
			syncFromItem();
		}
		private int current() { return min + (int) Math.round(value * (max - min)); }
		void syncFromItem() {
			value = (get.getAsInt() - min) / (double) (max - min);
			updateMessage();
		}
		@Override protected void updateMessage() { if (label != null) setMessage(Component.literal(label + " " + current() + "%")); }
		@Override protected void applyValue() { set.accept(current()); dirty = true; }
	}

	// ------------------------------------------------------------------ 그리기

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
		g.fill(0, 0, width, height, 0x38000000);   // 흐림 없이 살짝만 어둡게 (위치를 정확히 보려고)
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
		extractBackground(g, mx, my, delta);
		for (GameHud.Kind k : GameHud.Kind.values()) {
			hud.drawKind(k, g, true);
			int[] b = hud.bounds(k, true, width, height);
			if (b == null) continue;
			if (fxPage) continue;   // 효과 설정 쪽에서는 위치 테두리를 안 그림
			int col = k == sel ? 0xFFFFD54A : 0x80FFFFFF;
			g.outline(b[0] - 1, b[1] - 1, b[2] + 2, b[3] + 2, col);
		}
		g.fill(panelX - 4, panelY, panelX + panelW + 4, height, 0xC0101010);
		g.centeredText(font, fxPage ? "바꾸면 바로 저장돼요 · 아래 줄 이름 버튼으로 연출을 미리 볼 수 있어요 · Esc 로 닫기" : "끌어서 위치 이동 · 방향키 미세 조정(Shift: 크게) · Esc 로 저장하고 닫기", width / 2, panelY + 3, 0xFFB0B0B0);
		super.extractRenderState(g, mx, my, delta);
	}

	// ------------------------------------------------------------------ 마우스 · 키보드

	private GameHud.Kind hit(double mx, double my) {
		GameHud.Kind[] ks = GameHud.Kind.values();
		for (int i = ks.length - 1; i >= 0; i--) {
			int[] b = hud.bounds(ks[i], true, width, height);
			if (b != null && mx >= b[0] - 4 && mx <= b[0] + b[2] + 4 && my >= b[1] - 4 && my <= b[1] + b[3] + 4) return ks[i];
		}
		return null;
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (super.mouseClicked(e, doubleClick)) return true;
		if (e.button() == 0 && !fxPage) {
			GameHud.Kind k = hit(e.x(), e.y());
			if (k != null) {
				sel = k;
				dragging = k;
				LobbyConfig.HudItem it = hud.item(k);
				grabDx = e.x() - width * it.x / 100.0;
				grabDy = e.y() - height * it.y / 100.0;
				refresh();
				return true;
			}
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent e, double dx, double dy) {
		if (dragging != null) {
			LobbyConfig.HudItem it = hud.item(dragging);
			it.x = clamp(Math.round((e.x() - grabDx) / width * 1000.0) / 10.0);
			it.y = clamp(Math.round((e.y() - grabDy) / height * 1000.0) / 10.0);
			dirty = true;
			return true;
		}
		return super.mouseDragged(e, dx, dy);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent e) {
		dragging = null;
		return super.mouseReleased(e);
	}

	@Override
	public boolean keyPressed(KeyEvent e) {
		if (!fxPage && !(getFocused() instanceof EditBox)) {
			double step = e.hasShiftDown() ? 2.0 : 0.5;
			LobbyConfig.HudItem it = item();
			int k = e.key();
			if (k == InputConstants.KEY_LEFT) { it.x = clamp(it.x - step); dirty = true; return true; }
			if (k == InputConstants.KEY_RIGHT) { it.x = clamp(it.x + step); dirty = true; return true; }
			if (k == InputConstants.KEY_UP) { it.y = clamp(it.y - step); dirty = true; return true; }
			if (k == InputConstants.KEY_DOWN) { it.y = clamp(it.y + step); dirty = true; return true; }
		}
		return super.keyPressed(e);
	}

	private static double clamp(double v) { return Math.max(0, Math.min(100, v)); }

	@Override public boolean isPauseScreen() { return false; }

	@Override
	public void onClose() {
		if (dirty) { save.run(); dirty = false; }
		super.onClose();
	}

	@Override
	public void removed() {
		active = false;
		if (dirty) { save.run(); dirty = false; }
		super.removed();
	}
}
