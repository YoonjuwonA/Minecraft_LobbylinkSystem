package com.yoon.lobbylink.mixin;

import com.yoon.lobbylink.MonsterFx;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundEngine;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 괴물로 변한 엔티티 가까이에서 나는 바닐라 발소리(block.*.step)는 재생하지 않음 — 괴물 발소리만 들리게 (MonsterFx.suppressVanillaStep) */
@Mixin(SoundEngine.class)
public abstract class SoundEngineMixin {
	@Inject(method = "play(Lnet/minecraft/client/resources/sounds/SoundInstance;)Lnet/minecraft/client/sounds/SoundEngine$PlayResult;", at = @At("HEAD"), cancellable = true)
	private void lobbylink$noVanillaStep(SoundInstance sound, CallbackInfoReturnable<SoundEngine.PlayResult> cir) {
		if (MonsterFx.suppressVanillaStep(sound)) cir.setReturnValue(SoundEngine.PlayResult.NOT_STARTED);
	}
}
