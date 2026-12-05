package com.yoon.lobbylink.mixin;

import com.yoon.lobbylink.Emotes;
import net.minecraft.client.model.player.PlayerModel;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 플레이어 모델의 자세를 다 잡은 뒤(TAIL), 모션 중인 플레이어면 그 모션의 자세로 덮어씀 */
@Mixin(PlayerModel.class)
public abstract class PlayerModelMixin {
	@Inject(method = "setupAnim(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)V", at = @At("TAIL"))
	private void lobbylink$emote(AvatarRenderState state, CallbackInfo ci) {
		Emotes.Pose p = Emotes.poseFor(state.id);
		if (p != null) Emotes.apply((PlayerModel) (Object) this, p);
		Emotes.bendUpdate((PlayerModel) (Object) this, p);   // 꺾이는 모션이면 바닐라 팔다리를 숨김 (대신 BendFx 가 그려요)
	}
}
