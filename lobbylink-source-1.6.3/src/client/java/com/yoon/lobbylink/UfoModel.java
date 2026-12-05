package com.yoon.lobbylink;

import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;

/**
 * 'UFO 납치' 모션의 UFO · 초록 빔 · 조종석 외계인 고양이 — 사이트의 3D 미리보기(skin3d.js drawProps)를 마크 엔티티 모델로 옮긴 것.
 * 한 덩어리로 그리면 재질(불투명/반투명/빛남)이 섞여서, 같은 이름의 모델을 종류(Kind)별로 따로 만들어 UfoFx 가 차례로 그려요.
 *  · HULL : 접시 몸체 + 윗판 (불투명, 주변 밝기를 따라감)        · GLOW : 유리 지붕 + 가장자리 불빛 (반투명, 스스로 빛남)
 *  · BEAM : 초록 빔(바깥 · 안쪽 겹) + 땅에 닿은 빛 (반투명, 빛남, 세기는 그리는 쪽에서 투명도로 조절)
 *  · CAT  : 조종석의 외계인 고양이 (납작한 상자 두 장을 십자로 — 어느 쪽에서 봐도 보여요)
 * 위치는 모두 '발바닥 기준 칸(px)' 으로 모션(Emotes.ufo)이 정해 주고, 이 모델은 플레이어 몸의 회전(bodyRot)만 거꾸로 돌려서 월드에 고정된 것처럼 보이게 해요.
 * 마크 모델 좌표: y 아래쪽 + · 발바닥 = y 24 · 한 칸 = 1/16 블록.
 */
public final class UfoModel extends EntityModel<AvatarRenderState> {
	public enum Kind { HULL, GLOW, BEAM, CAT }

	/** UFO 를 사이트보다 키우는 배율 (사이트 가로 24칸 → 36칸 = 2.25블록) */
	static final float S = 1.5f;
	private static final int SLICES = 24;   // 빔을 몇 조각으로 쌓을지 (조각마다 폭이 달라서 원뿔처럼 보여요)

	// ufo.png 의 80×40 칸 번호 (4열): 0 밝은 금속 · 1 중간 금속 · 2 어두운 금속 · 3 유리 · 4 불빛(켜짐) · 5 불빛(꺼짐) · 6 빔 바깥 · 7 빔 안쪽 · 8 땅 빛
	private static int tu(int cell) { return (cell % 4) * 80; }
	private static int tv(int cell) { return (cell / 4) * 40; }

	private final Kind kind;
	private final ModelPart ufo;               // UFO 가운데 (HULL · GLOW · CAT)
	private final ModelPart lightsA, lightsB;  // GLOW: 번갈아 깜빡이는 불빛
	private final ModelPart[] outer = new ModelPart[SLICES], inner = new ModelPart[SLICES];   // BEAM
	private final ModelPart ground, cat0, cat1;

	/** 빔 조각: 위 · 아래 면은 빼고 옆 4면만 (안 그러면 조각마다 계단 모양 테두리가 보여요) */
	private static void side(PartDefinition p, String name, int cell, float x0, float y0, float z0, float w, float h, float d) {
		p.addOrReplaceChild(name, CubeListBuilder.create().texOffs(tu(cell), tv(cell)).addBox(x0, y0, z0, w, h, d, java.util.EnumSet.of(net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH, net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST)), PartPose.ZERO);
	}

	private static void box(PartDefinition p, String name, int cell, float x0, float y0, float z0, float w, float h, float d) {
		p.addOrReplaceChild(name, CubeListBuilder.create().texOffs(tu(cell), tv(cell)).addBox(x0, y0, z0, w, h, d), PartPose.ZERO);
	}

	public static UfoModel create(Kind kind) {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		int texW = 320, texH = 160;
		switch (kind) {
			case HULL -> {
				PartDefinition u = root.addOrReplaceChild("ufo", CubeListBuilder.create(), PartPose.ZERO);
				box(u, "bottom", 2, -5, 0, -5, 10, 3, 10);                                   // 밑바닥
				box(u, "disc1", 1, -12, -3, -6, 24, 3, 12); box(u, "disc2", 1, -6, -3, -12, 12, 3, 24); box(u, "disc3", 1, -9, -3, -9, 18, 3, 18);   // 납작한 접시 (8각형 비슷하게)
				box(u, "plate", 0, -7, -4.4f, -7, 14, 1.4f, 14);                             // 윗판
			}
			case GLOW -> {
				PartDefinition u = root.addOrReplaceChild("ufo", CubeListBuilder.create(), PartPose.ZERO);
				box(u, "dome", 3, -5.2f, -10.4f, -5.2f, 10.4f, 6f, 10.4f);                   // 유리 지붕
				float[][] lp = { { 11, 0 }, { -11, 0 }, { 0, 11 }, { 0, -11 }, { 7.8f, 7.8f }, { -7.8f, 7.8f }, { 7.8f, -7.8f }, { -7.8f, -7.8f } };
				PartDefinition a = u.addOrReplaceChild("lightsA", CubeListBuilder.create(), PartPose.ZERO), b = u.addOrReplaceChild("lightsB", CubeListBuilder.create(), PartPose.ZERO);
				for (int i = 0; i < lp.length; i++) box(i % 2 == 0 ? a : b, "l" + i, 4, lp[i][0] - 1.2f, -0.4f, lp[i][1] - 1.2f, 2.4f, 1.4f, 2.4f);
			}
			case BEAM -> {
				for (int i = 0; i < SLICES; i++) {
					side(root, "o" + i, 6, -8, -.5f, -8, 16, 1, 16);
					side(root, "i" + i, 7, -8, -.5f, -8, 16, 1, 16);
				}
				box(root, "ground", 8, -8, -.25f, -8, 16, .5f, 16);
			}
			case CAT -> {
				texW = 130; texH = 70;
				PartDefinition u = root.addOrReplaceChild("ufo", CubeListBuilder.create(), PartPose.ZERO);
				u.addOrReplaceChild("c0", CubeListBuilder.create().texOffs(0, 0).addBox(-32, -34.5f, -.5f, 64, 69, 1), PartPose.ZERO);
				u.addOrReplaceChild("c1", CubeListBuilder.create().texOffs(0, 0).addBox(-32, -34.5f, -.5f, 64, 69, 1), PartPose.rotation(0, (float) (Math.PI / 2), 0));
			}
		}
		return new UfoModel(LayerDefinition.create(mesh, texW, texH).bakeRoot(), kind);
	}

	private UfoModel(ModelPart root, Kind kind) {
		super(root);
		this.kind = kind;
		this.ufo = kind == Kind.BEAM ? null : root.getChild("ufo");
		this.lightsA = kind == Kind.GLOW ? ufo.getChild("lightsA") : null;
		this.lightsB = kind == Kind.GLOW ? ufo.getChild("lightsB") : null;
		for (int i = 0; i < SLICES && kind == Kind.BEAM; i++) { outer[i] = root.getChild("o" + i); inner[i] = root.getChild("i" + i); }
		this.ground = kind == Kind.BEAM ? root.getChild("ground") : null;
		this.cat0 = kind == Kind.CAT ? ufo.getChild("c0") : null;
		this.cat1 = kind == Kind.CAT ? ufo.getChild("c1") : null;
	}

	@Override
	public void setupAnim(AvatarRenderState s) {
		super.setupAnim(s);
		Emotes.Pose p = Emotes.poseFor(s.id);
		boolean on = p != null && p.hasUfo;
		root.visible = on;
		if (!on) return;
		// 월드 방향의 UFO 위치(px) → 몸 좌표. 몸은 (180 − bodyRot)° 돌아가 있고 x · y 가 뒤집혀 있어서 거꾸로 풀어 줘요
		double phi = Math.toRadians(180.0 - s.bodyRot), c = Math.cos(phi), sn = Math.sin(phi);
		float mx = (float) -(p.ux * c - p.uz * sn), mz = (float) (p.ux * sn + p.uz * c), my = (float) (24 - p.uy);
		double spin = (System.currentTimeMillis() % 6000L) / 6000.0 * Math.PI * 2;   // 접시가 천천히 돌아요 (불빛이 한 바퀴)
		if (kind == Kind.BEAM) {
			float topY = my + 3 * S;                     // UFO 바닥
			float sliceH = (24 - topY) / SLICES;         // 아래(땅)에서 위(UFO) 쪽이 음수 방향
			for (int i = 0; i < SLICES; i++) {
				float f = (i + .5f) / SLICES;            // 0 = 땅, 1 = UFO
				float y = 24 + (topY - 24) * f, x = mx * f, z = mz * f;
				float hw = (1 - .46f * f) * 12 * S, hwi = (1 - .46f * f) * 6.5f * S;   // 땅 쪽이 넓은 원뿔 (폭의 절반)
				float len = Math.abs(sliceH) * 1.3f;
				place(outer[i], x, y, z, hw * 2 / 16, len, hw * 2 / 16);
				place(inner[i], x, y, z, hwi * 2 / 16, len, hwi * 2 / 16);
			}
			place(ground, 0, 23.7f, 0, 12 * S * 2 / 16, 1, 12 * S * 2 / 16);
			return;
		}
		ufo.x = mx; ufo.y = my; ufo.z = mz;
		ufo.xScale = S; ufo.yScale = S; ufo.zScale = S;
		if (kind == Kind.CAT) {
			// 그림 하나 = 가로 64 · 세로 69 칸 → 조종석에 들어가게 5.2 × 5.6 칸으로 줄여서 지붕 안쪽에 둠
			ufo.y = my - 7.4f * S;   // (회전 · 크기는 각 그림 상자에서: 부모 크기를 줄이면 십자로 놓은 두 장이 찌그러져요)
			for (ModelPart pic : new ModelPart[] { cat0, cat1 }) { pic.xScale = 5.2f / 64; pic.yScale = 5.6f / 69; pic.zScale = 0.2f; }
			return;
		}
		ufo.yRot = (float) spin;
		if (kind == Kind.GLOW) {
			boolean flip = (System.currentTimeMillis() / 250L) % 2 == 0;
			lightsA.visible = flip; lightsB.visible = !flip;
		}
	}

	private static void place(ModelPart p, float x, float y, float z, float sx, float sy, float sz) {
		p.x = x; p.y = y; p.z = z; p.xScale = sx; p.yScale = sy; p.zScale = sz;
	}
}
