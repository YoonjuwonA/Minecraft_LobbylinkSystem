package com.yoon.lobbylink.mixin;

import com.mojang.blaze3d.vertex.PoseStack;
import com.yoon.lobbylink.Ghosts;
import com.yoon.lobbylink.MonsterFx;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.rendertype.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.entity.state.LivingEntityRenderState;
import net.minecraft.client.renderer.state.level.CameraRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 사망자(유령)를 반투명하게 그리기.
 * 바닐라는 '투명 상태지만 나에게는 보이는 몸'(예: 투명 마법에 걸린 같은 팀)을 반투명(알파 38)으로 그려요. 그 경로를 빌려 쓰고,
 *  · isBodyVisible 이 false → 반투명 렌더링 (entityTranslucent)
 *  · 반투명 색(0x26FFFFFF) 을 유령 색으로 바꿈 → 더 진하고 하늘빛
 *  · 갑옷·망토·손에 든 물건 같은 덧그리기(layers)는 건너뜀 (안 그러면 불투명하게 떠 있어요) — 플레이어용은 AvatarRendererMixin
 * submit() 이 도는 동안만 켜지는 표시(Ghosts.rendering)로 이 사람이 유령인지 전달해요.
 */
@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin {
	private static final String SUBMIT = "submit(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V";

	/** 몸을 그릴지 정하는 곳 · 겹쳐 그리는 것(갑옷 등)을 그릴지 정하는 곳 — 변신 · 괴물 그리기를 끼워 넣는 자리 (MonsterFx) */
	private static final String BODY_CALL = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;isBodyVisible(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)Z";
	private static final String LAYERS_CALL = "Lnet/minecraft/client/renderer/entity/LivingEntityRenderer;shouldRenderLayers(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)Z";

	@Inject(method = SUBMIT, at = @At("HEAD"))
	private void lobbylink$ghostBegin(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes, CameraRenderState cam, CallbackInfo ci) {
		Ghosts.rendering = state instanceof AvatarRenderState a && Ghosts.isGhost(a.id);
		MonsterFx.begin(state);
	}

	@Inject(method = SUBMIT, at = @At("RETURN"))
	private void lobbylink$ghostEnd(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes, CameraRenderState cam, CallbackInfo ci) {
		Ghosts.rendering = false;
		MonsterFx.end();
	}

	/** 변신 중인 사람: 몸을 그리기 직전에 떨림 · 늘어남을 적용 */
	@Inject(method = SUBMIT, at = @At(value = "INVOKE", target = BODY_CALL))
	private void lobbylink$monsterPre(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes, CameraRenderState cam, CallbackInfo ci) {
		MonsterFx.humanBegin(state, pose);
	}

	/** 몸을 다 그린 뒤: 변형을 되돌리고, 괴물이면 괴물 모델을 그림 */
	@Inject(method = SUBMIT, at = @At(value = "INVOKE", target = LAYERS_CALL))
	private void lobbylink$monsterPost(LivingEntityRenderState state, PoseStack pose, SubmitNodeCollector nodes, CameraRenderState cam, CallbackInfo ci) {
		MonsterFx.afterBody(state, pose, nodes);
		com.yoon.lobbylink.UfoFx.afterBody(state, pose, nodes);   // UFO 납치 중이면 머리 위에 UFO · 빔을 그림
		com.yoon.lobbylink.BendFx.afterBody(state, pose, nodes);   // 꺾이는 모션이면 꺾이는 팔다리를 그림
	}

	/** 괴물일 때는 바닐라 사람 몸을 그리지 않음 (렌더 타입이 null 이면 몸 그리기를 건너뛰어요) */
	@Inject(method = "getRenderType(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;ZZZ)Lnet/minecraft/client/renderer/rendertype/RenderType;", at = @At("HEAD"), cancellable = true)
	private void lobbylink$monsterNoBody(LivingEntityRenderState state, boolean visible, boolean invisibleToPlayer, boolean glowing, CallbackInfoReturnable<RenderType> cir) {
		if (MonsterFx.hideVanillaBody()) cir.setReturnValue(null);
	}

	/** 변신 중 사람 모습이 점점 검게 물듦 */
	@Inject(method = "getModelTint(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)I", at = @At("HEAD"), cancellable = true)
	private void lobbylink$monsterTint(LivingEntityRenderState state, CallbackInfoReturnable<Integer> cir) {
		if (MonsterFx.phase == 1) cir.setReturnValue(MonsterFx.humanTint(state, -1));
	}

	@Inject(method = "isBodyVisible(Lnet/minecraft/client/renderer/entity/state/LivingEntityRenderState;)Z", at = @At("HEAD"), cancellable = true)
	private void lobbylink$ghostBody(LivingEntityRenderState state, CallbackInfoReturnable<Boolean> cir) {
		if (Ghosts.rendering) cir.setReturnValue(false);
	}

	@ModifyConstant(method = SUBMIT, constant = @Constant(intValue = 654311423))
	private int lobbylink$ghostColor(int original) {
		return Ghosts.rendering ? Ghosts.TINT : original;
	}
}
