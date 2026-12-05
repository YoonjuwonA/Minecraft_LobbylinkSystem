package com.yoon.lobbylink;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.rendertype.RenderTypes;
import net.minecraft.resources.Identifier;

/**
 * 'UFO 납치' 모션 중인 사람 머리 위에 UFO · 초록 빔 · 외계인 고양이를 3D 엔티티 모델로 그려요 (모델은 UfoModel, 위치 · 빔 세기는 Emotes.ufo 가 정함).
 * 그리는 자리는 괴물과 같아요: LivingEntityRenderer.submit 에서 몸을 그린 직후(mixin/LivingEntityRendererMixin → afterBody).
 * 이 버전에서 그리기에 실패하면 한 번 로그만 남기고 꺼요 — 그때는 Emotes.tickUfo 의 파티클 UFO 가 대신 나와요.
 */
public final class UfoFx {
	private static final Identifier TEX = Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "textures/entity/ufo.png");
	private static final Identifier TEX_CAT = Identifier.fromNamespaceAndPath(LobbyLink.MOD_ID, "textures/entity/ufo_cat.png");
	private static final int FULL_BRIGHT = 0xF000F0;

	/** 3D 모델 그리기에 실패해서 껐는지 (참이면 파티클로 대신해요) */
	public static volatile boolean broken = false;
	private static UfoModel hull, glow, beam, cat;

	private UfoFx() {}

	public static void afterBody(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes) {
		if (broken || !(state instanceof AvatarRenderState a)) return;
		Emotes.Pose p = Emotes.poseFor(a.id);
		if (p == null || !p.hasUfo) return;
		try {
			if (hull == null) {
				hull = UfoModel.create(UfoModel.Kind.HULL); glow = UfoModel.create(UfoModel.Kind.GLOW);
				beam = UfoModel.create(UfoModel.Kind.BEAM); cat = UfoModel.create(UfoModel.Kind.CAT);
			}
			int overlay = LivingEntityRenderer.getOverlayCoords(state, 0f);
			MonsterFx.submit(nodes, hull, a, pose, RenderTypes.entityCutout(TEX), state.lightCoords, overlay, 0xFFFFFFFF, state.outlineColor);
			MonsterFx.submit(nodes, cat, a, pose, RenderTypes.entityCutout(TEX_CAT), state.lightCoords, overlay, 0xFFFFFFFF, state.outlineColor);
			MonsterFx.submit(nodes, glow, a, pose, RenderTypes.entityTranslucentEmissive(TEX), FULL_BRIGHT, overlay, 0xFFFFFFFF, state.outlineColor);
			if (p.beam > 0.02) {   // 빔은 세기에 따라 투명도로 서서히 나타나고 사라져요
				int alpha = (int) Math.round(255 * Math.min(1.0, p.beam));
				MonsterFx.submit(nodes, beam, a, pose, RenderTypes.entityTranslucentEmissive(TEX), FULL_BRIGHT, overlay, (alpha << 24) | 0xFFFFFF, state.outlineColor);
			}
		} catch (Throwable t) {
			broken = true;
			LobbyLink.LOGGER.error("UFO 3D 모델을 그리지 못해서 끄고 파티클로 대신해요: {}", t.toString(), t);
		}
	}
}
