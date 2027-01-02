package io.github.verplent.skyblockplanner.client.mixin;

import io.github.verplent.skyblockplanner.client.PlannerClient;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Without the sounds that Hypixel plays for rare loot, until the case is open. */
@Mixin(ClientPacketListener.class)
abstract class SoundMixin {
	@Inject(method = "handleSoundEvent", at = @At("HEAD"), cancellable = true)
	private void keepQuiet(ClientboundSoundPacket packet, CallbackInfo info) {
		if (PlannerClient.cases() != null && PlannerClient.cases().silent(packet.getSound().value().location(), packet.getSource())) info.cancel();
	}
}
