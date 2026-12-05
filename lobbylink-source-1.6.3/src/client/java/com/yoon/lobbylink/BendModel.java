package com.yoon.lobbylink;

import java.util.EnumSet;
import java.util.Set;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.MeshDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.Direction;

/**
 * 팔꿈치 · 무릎이 꺾이는 팔다리 — '꺾임이 들어간 모션'(Pose.hasBend)을 하는 동안만 바닐라 팔다리 대신 이걸 그려요.
 * 팔 · 다리를 위 6칸 / 아래 6칸 두 토막으로 나눈 같은 모양(스킨도 그대로, 겉옷 · 바지 층 포함)이고, 아랫토막이 팔꿈치 · 무릎을 축으로 돌아요.
 * 위 토막은 바닐라 팔다리가 모션 때문에 취한 위치 · 회전을 그대로 따라 하고(Emotes.bendSnap), 아랫토막만 Pose 의 rae · raez · lae · laez · rle · lle 로 꺾여요.
 * 토막 사이가 벌어지는 자리는 스킨의 한 칸 색으로 채운 아주 얇은 뚜껑(cap)으로 막아요 — 크기가 0.01 인 상자를 늘려서(scale) 써요.
 * 팔 모양(굵은 팔 / 얇은 팔)마다 모델이 따로 있어요.
 */
public final class BendModel extends EntityModel<AvatarRenderState> {
	private static final float TINY = 0.01f;
	private static final Set<Direction> NO_DOWN = EnumSet.complementOf(EnumSet.of(Direction.DOWN));
	private static final Set<Direction> NO_UP = EnumSet.complementOf(EnumSet.of(Direction.UP));

	/** 0 오른팔 · 1 왼팔 · 2 오른다리 · 3 왼다리 */
	private static final String[] IDS = { "ra", "la", "rl", "ll" };

	private final ModelPart[] limb = new ModelPart[4], lower = new ModelPart[4], ovUp = new ModelPart[4], ovLo = new ModelPart[4], capUp = new ModelPart[4], capLo = new ModelPart[4];
	/** 바닐라 모델과 똑같이 자세를 잡아 보는 보조 모델 — 모션이 입힌 팔다리 위치 · 회전을 여기서 읽어요 (Emotes.apply 가 PlayerModelMixin 을 통해 여기에도 적용돼요) */
	private final PlayerModel scratch;

	public static BendModel create(boolean slim) {
		MeshDefinition mesh = new MeshDefinition();
		PartDefinition root = mesh.getRoot();
		int aw = slim ? 3 : 4;
		// 이름, 상자 시작 x(피벗 기준), 너비, 스킨 위치(u v), 겉옷 위치(u v), 윗 y, 팔꿈치 y
		addLimb(root, "ra", slim ? -2 : -3, aw, 40, 16, 40, 32, -2, 4);
		addLimb(root, "la", -1, aw, 32, 48, 48, 48, -2, 4);
		addLimb(root, "rl", -2, 4, 0, 16, 0, 32, 0, 6);
		addLimb(root, "ll", -2, 4, 16, 48, 0, 48, 0, 6);
		PlayerModel sc = new PlayerModel(LayerDefinition.create(PlayerModel.createMesh(CubeDeformation.NONE, slim), 64, 64).bakeRoot(), slim);
		return new BendModel(LayerDefinition.create(mesh, 64, 64).bakeRoot(), sc, slim);
	}

	private static void addLimb(PartDefinition root, String id, float x0, int w, int u, int v, int ou, int ov, float y0, float ey) {
		float cx = x0 + w / 2f;
		PartDefinition p = root.addOrReplaceChild(id, CubeListBuilder.create().texOffs(u, v).addBox(x0, y0, -2, w, 6, 4, NO_DOWN), PartPose.ZERO);
		p.addOrReplaceChild("ov", CubeListBuilder.create().texOffs(ou, ov).addBox(x0, y0, -2, w, 6, 4, new CubeDeformation(0.25f)), PartPose.ZERO);
		p.addOrReplaceChild("cap", CubeListBuilder.create().texOffs(u + 4 + w / 2, v + 9).addBox(-TINY / 2, 0, -TINY / 2, TINY, TINY, TINY), PartPose.offset(cx, ey, 0));   // 윗토막 밑 뚜껑: 앞면 맨 아래 줄 색
		PartDefinition lo = p.addOrReplaceChild("lo", CubeListBuilder.create().texOffs(u, v + 6).addBox(x0, 0, -2, w, 6, 4, NO_UP), PartPose.offset(0, ey, 0));
		lo.addOrReplaceChild("ov", CubeListBuilder.create().texOffs(ou, ov + 6).addBox(x0, 0, -2, w, 6, 4, new CubeDeformation(0.25f)), PartPose.ZERO);
		lo.addOrReplaceChild("cap", CubeListBuilder.create().texOffs(u + 4 + w / 2, v + 10).addBox(-TINY / 2, 0, -TINY / 2, TINY, TINY, TINY), PartPose.offset(cx, 0, 0));   // 아랫토막 위 뚜껑
	}

	private final boolean slim;

	private BendModel(ModelPart root, PlayerModel scratch, boolean slim) {
		super(root);
		this.scratch = scratch; this.slim = slim;
		for (int i = 0; i < 4; i++) {
			limb[i] = root.getChild(IDS[i]);
			lower[i] = limb[i].getChild("lo");
			ovUp[i] = limb[i].getChild("ov");
			ovLo[i] = lower[i].getChild("ov");
			capUp[i] = limb[i].getChild("cap");
			capLo[i] = lower[i].getChild("cap");
		}
	}

	@Override
	public void setupAnim(AvatarRenderState s) {
		super.setupAnim(s);
		Emotes.Pose p = Emotes.poseFor(s.id);
		boolean on = p != null && p.hasBend;
		root.visible = on;
		if (!on) return;
		scratch.setupAnim(s);   // 바닐라와 똑같은 순서로 자세를 잡아 봄
		ModelPart sr = scratch.root();
		root.x = sr.x; root.y = sr.y; root.z = sr.z; root.xRot = sr.xRot; root.yRot = sr.yRot; root.zRot = sr.zRot;
		ModelPart[] vp = { scratch.rightArm, scratch.leftArm, scratch.rightLeg, scratch.leftLeg };
		double[] e = { p.rae, p.lae, p.rle, p.lle }, ez = { p.raez, p.laez, 0, 0 };
		boolean[] shown = { s.showRightSleeve, s.showLeftSleeve, s.showRightPants, s.showLeftPants };
		float w = slim ? 3 : 4;
		for (int i = 0; i < 4; i++) {
			ModelPart v = vp[i];
			limb[i].x = v.x; limb[i].y = v.y; limb[i].z = v.z; limb[i].xRot = v.xRot; limb[i].yRot = v.yRot; limb[i].zRot = v.zRot;
			Emotes.elbowRot(lower[i], e[i], ez[i]);
			ovUp[i].visible = shown[i]; ovLo[i].visible = shown[i];
			float cw = i < 2 ? w : 4;   // 뚜껑: 한 변 0.01 짜리 상자를 팔 · 다리 단면 크기(너비 × 깊이 4)로 늘림
			capUp[i].xScale = cw / TINY; capUp[i].zScale = 4 / TINY;
			capLo[i].xScale = cw / TINY; capLo[i].zScale = 4 / TINY;
		}
	}
}