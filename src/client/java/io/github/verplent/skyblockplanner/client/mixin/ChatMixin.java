package io.github.verplent.skyblockplanner.client.mixin;

import io.github.verplent.skyblockplanner.client.PlannerClient;
import net.minecraft.client.gui.components.ChatComponent;
import net.minecraft.client.multiplayer.chat.GuiMessageSource;
import net.minecraft.client.multiplayer.chat.GuiMessageTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MessageSignature;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Holds back what would tell the loot of a case before it is open. Here, because other mods write about it too, and not through the server. */
@Mixin(ChatComponent.class)
abstract class ChatMixin {
	@Shadow
	private void addMessage(Component message, MessageSignature signature, GuiMessageSource source, GuiMessageTag tag) {
		throw new AssertionError();
	}

	@Inject(method = "addMessage", at = @At("HEAD"), cancellable = true)
	private void holdBack(Component message, MessageSignature signature, GuiMessageSource source, GuiMessageTag tag, CallbackInfo info) {
		if (PlannerClient.cases() != null && PlannerClient.cases().chat(message, () -> addMessage(message, signature, source, tag))) info.cancel();
	}
}
