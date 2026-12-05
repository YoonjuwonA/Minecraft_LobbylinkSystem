package com.yoon.lobbylink.mixin;

import com.yoon.lobbylink.Ghosts;
import com.yoon.lobbylink.MonsterFx;
import net.minecraft.client.renderer.entity.player.AvatarRenderer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 유령은 갑옷 · 망토 · 손에 든 물건을 안 그림 (AvatarRenderer 가 shouldRenderLayers 를 따로 정의해서 여기서 막아요) */
@Mixin(AvatarRenderer.class)
public abstract class AvatarRendererMixin {
	@Inject(method = "shouldRenderLayers(Lnet/minecraft/client/renderer/entity/state/AvatarRenderState;)Z", at = @At("HEAD"), cancellable = true)
	private void lobbylink$ghostLayers(AvatarRenderState state, CallbackInfoReturnable<Boolean> cir) {
		if (Ghosts.rendering || MonsterFx.phase == 2) cir.setReturnValue(false);   // 괴물도 갑옷 · 망토 · 손에 든 물건은 안 그림
	}
}
