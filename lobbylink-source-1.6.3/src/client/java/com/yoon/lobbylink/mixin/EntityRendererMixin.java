package com.yoon.lobbylink.mixin;

import com.yoon.lobbylink.Ghosts;
import net.minecraft.ChatFormatting;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** 사망자의 이름표 앞에 회색 "[사망] " 을 붙임 (이름표가 보이는 조건은 바닐라 그대로 — 벽 너머로 더 잘 보이게 바꾸지 않아요) */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
	@Inject(method = "getNameTag(Lnet/minecraft/world/entity/Entity;)Lnet/minecraft/network/chat/Component;", at = @At("RETURN"), cancellable = true)
	private void lobbylink$ghostTag(Entity entity, CallbackInfoReturnable<Component> cir) {
		if (entity instanceof AbstractClientPlayer p && Ghosts.isGhostName(p.getGameProfile().name())) {
			cir.setReturnValue(Component.literal("[사망] ").withStyle(ChatFormatting.GRAY).append(cir.getReturnValue()));
		}
	}
}
