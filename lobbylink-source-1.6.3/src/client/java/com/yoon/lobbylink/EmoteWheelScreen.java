package com.yoon.lobbylink;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;

import java.util.List;

/**
 * 이모트 휠 — 이모트 키(기본 H)를 누르고 있는 동안만 떠 있는 동그란 선택창
 *  · 마우스를 움직여 고르고, 키를 떼면 그 칸의 모션이 시작돼요 (지금 하고 있는 모션을 다시 고르면 멈춰요)
 *  · 가운데 동그라미 안에서 키를 떼면 '취소' (모션 중이었다면 '멈추기')
 *  · 키를 계속 누르기 힘들면 마우스 왼쪽 클릭으로도 고를 수 있고, Esc 는 아무것도 안 하고 닫아요
 * 이 화면이 열려 있는 동안 게임은 멈추지 않아요 (싱글플레이에서도 다른 사람의 모션이 계속 움직여요).
 */
public final class EmoteWheelScreen extends Screen {
	private static final int INNER = 30, OUTER = 112;   // 안쪽/바깥쪽 반지름 (GUI 픽셀)
	private static final int COL_NORMAL = 0xB0141A24, COL_HOT = 0xE03C7BD9, COL_ACTIVE = 0xD0806A1E, COL_HOT_ACTIVE = 0xE0C79A2C, COL_CENTER = 0xB0101010;

	private final KeyMapping key;
	private final LobbyBridge bridge;
	private final List<Emotes.Def> defs = Emotes.DEFS;
	private int sel = -1;
	private boolean done = false;

	public EmoteWheelScreen(KeyMapping key, LobbyBridge bridge) {
		super(Component.literal("이모트"));
		this.key = key;
		this.bridge = bridge;
	}

	@Override public boolean isPauseScreen() { return false; }

	// ------------------------------------------------------------------ 칸 계산

	/** 칸 i 의 가운데 방향 (라디안, 위쪽 = 0, 시계 방향). 2칸이면 왼쪽/오른쪽으로 나눠요 */
	private double centerAngle(int i) {
		double step = 2 * Math.PI / defs.size();
		return (defs.size() == 2 ? -Math.PI / 2 : 0) + i * step;
	}

	/** 가운데에서 (dx, dy) 만큼 떨어진 점이 속한 칸 (안쪽 원 안이면 -1) */
	private int slotAt(double dx, double dy) {
		if (Math.hypot(dx, dy) < INNER) return -1;
		return slotOfAngle(Math.atan2(dx, -dy));
	}

	private int slotOfAngle(double ang) {
		int n = defs.size();
		double step = 2 * Math.PI / n;
		double rel = (ang - centerAngle(0) + step / 2) % (2 * Math.PI);
		if (rel < 0) rel += 2 * Math.PI;
		return Math.min(n - 1, (int) (rel / step));
	}

	// ------------------------------------------------------------------ 그리기

	@Override
	public void extractBackground(GuiGraphicsExtractor g, int mx, int my, float delta) {
		g.fill(0, 0, width, height, 0x40000000);   // 흐림 없이 살짝만 어둡게
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mx, int my, float delta) {
		extractBackground(g, mx, my, delta);
		int cx = width / 2, cy = height / 2, n = defs.size();
		sel = slotAt(mx - cx, my - cy);
		String cur = Emotes.selfId();
		double step = 2 * Math.PI / n;

		// 고리: 한 줄(가로 1px)씩 훑으면서 같은 칸 색이 이어지는 구간을 한 번에 칠함. 칸 사이는 1px 틈
		for (int y = -OUTER; y <= OUTER; y++) {
			double yy = y + 0.5;
			int xMax = (int) Math.ceil(Math.sqrt(OUTER * (double) OUTER - yy * yy));
			int runStart = -xMax, runCol = 0;
			for (int x = -xMax; x <= xMax + 1; x++) {   // 마지막(+1)은 남은 구간을 마무리하려고 일부러 한 칸 더
				int col = 0;
				if (x <= xMax) {
					double xx = x + 0.5, r = Math.hypot(xx, yy);
					if (r <= OUTER && r >= INNER) {
						double ang = Math.atan2(xx, -yy);
						int s = slotOfAngle(ang);
						double rel = ang - centerAngle(s);
						rel = Math.atan2(Math.sin(rel), Math.cos(rel));   // -π ~ π
						boolean gap = n > 1 && r * Math.sin(step / 2 - Math.abs(rel)) < 1.0;
						if (!gap) {
							boolean hot = s == sel, act = cur != null && cur.equals(defs.get(s).id());
							col = hot ? (act ? COL_HOT_ACTIVE : COL_HOT) : (act ? COL_ACTIVE : COL_NORMAL);
						}
					}
				}
				if (col != runCol) {
					if (runCol != 0) g.fill(cx + runStart, cy + y, cx + x, cy + y + 1, runCol);
					runStart = x; runCol = col;
				}
			}
		}

		// 가운데 동그라미 (가로 줄로 채움)
		for (int y = -INNER + 3; y < INNER - 3; y++) {
			double w = Math.sqrt((INNER - 3.0) * (INNER - 3.0) - (y + 0.5) * (y + 0.5));
			g.fill(cx - (int) w, cy + y, cx + (int) w, cy + y + 1, COL_CENTER);
		}
		String mid = sel >= 0 ? "고르기" : (Emotes.selfActive() ? "멈추기" : "취소");
		g.centeredText(font, mid, cx, cy - 4, sel >= 0 ? 0xFFFFD54A : 0xFFD0D0D0);

		// 칸 이름 (고리의 가운데 지점)
		int rm = (INNER + OUTER) / 2;
		for (int i = 0; i < n; i++) {
			double a = centerAngle(i);
			int tx = cx + (int) Math.round(Math.sin(a) * rm), ty = cy - (int) Math.round(Math.cos(a) * rm);
			boolean hot = i == sel;
			g.centeredText(font, defs.get(i).name(), tx, ty - 4, hot ? 0xFFFFFFFF : 0xFFC8C8C8);
		}

		// 아래 안내: 고른 칸의 설명, 없으면 사용법
		String help = sel >= 0
			? defs.get(sel).name() + " — " + defs.get(sel).hint() + (defs.get(sel).id().equals(cur) ? " (지금 하는 중 · 다시 고르면 멈춰요)" : "")
			: key.getTranslatedKeyMessage().getString() + " 키를 떼면 고른 모션이 시작돼요";
		g.centeredText(font, help, cx, cy - OUTER - 16, 0xFFE8E8E8);   // 고리 위쪽 (아래쪽은 작은 창에서 핫바와 겹쳐요)
		super.extractRenderState(g, mx, my, delta);
	}

	// ------------------------------------------------------------------ 키 · 마우스

	@Override
	public boolean keyReleased(KeyEvent e) {
		if (key.matches(e)) { choose(); return true; }
		return super.keyReleased(e);
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent e, boolean doubleClick) {
		if (e.button() == 0) { choose(); return true; }
		return super.mouseClicked(e, doubleClick);
	}

	/** 지금 가리키는 칸으로 확정하고 닫음 */
	private void choose() {
		if (done) return;
		done = true;
		int s = sel;
		onClose();
		if (s < 0) { if (Emotes.selfActive()) Emotes.stopSelf(bridge); return; }
		String id = defs.get(s).id();
		if (id.equals(Emotes.selfId())) Emotes.stopSelf(bridge);   // 하던 걸 다시 고르면 멈춤
		else Emotes.start(bridge, id);
	}
}
