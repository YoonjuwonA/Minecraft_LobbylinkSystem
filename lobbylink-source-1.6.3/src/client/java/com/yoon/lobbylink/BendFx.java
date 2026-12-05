package com.yoon.lobbylink;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.world.entity.player.PlayerModelType;

/**
 * 팔꿈치 · 무릎이 꺾이는 모션(Pose.hasBend)을 하는 사람은, 바닐라 팔다리(Emotes.bendUpdate 가 숨겨 둠) 대신 BendModel 을 몸 바로 뒤에 그려요.
 * 그리는 자리는 UfoFx · MonsterFx 와 같아요 (mixin/LivingEntityRendererMixin → afterBody).
 * 이 버전에서 그리기에 실패하면 한 번 로그만 남기고 꺼요 — 그 뒤로는 바닐라 팔다리를 숨기지 않아서 모션은 꺾임 없이 나와요.
 */
public final class BendFx {
	/** 꺾이는 팔다리 그리기에 실패해서 껐는지 */
	public static volatile boolean broken = false;
	private static BendModel wide, slim;

	private BendFx() {}

	public static void afterBody(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes) {
		if (broken || !(state instanceof AvatarRenderState a) || state.isInvisible || a.skin == null) return;
		Emotes.Pose p = Emotes.poseFor(a.id);
		if (p == null || !p.hasBend) return;
		try {
			boolean isSlim = a.skin.model() == PlayerModelType.SLIM;
			if (isSlim && slim == null) slim = BendModel.create(true);
			if (!isSlim && wide == null) wide = BendModel.create(false);
			int overlay = LivingEntityRenderer.getOverlayCoords(state, 0f);
			MonsterFx.submit(nodes, isSlim ? slim : wide, a, pose, RenderTypes.entityCutout(a.skin.body().texturePath()), state.lightCoords, overlay, 0xFFFFFFFF, state.outlineColor);
		} catch (Throwable t) {
			broken = true;
			LobbyLink.LOGGER.error("꺾이는 팔다리를 그리지 못해서 꺾임 없이 움직여요: {}", t.toString(), t);
		}
	}
}
