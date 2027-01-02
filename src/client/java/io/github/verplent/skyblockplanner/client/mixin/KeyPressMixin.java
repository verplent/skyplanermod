package io.github.verplent.skyblockplanner.client.mixin;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.verplent.skyblockplanner.client.PlannerClient;
import net.minecraft.client.KeyboardHandler;
import net.minecraft.client.input.KeyEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A key without a key mapping is not reported by the game, and a short tap can be over before the next tick. */
@Mixin(KeyboardHandler.class)
abstract class KeyPressMixin {
	@Inject(method = "keyPress", at = @At("HEAD"), cancellable = true)
	private void tellThePlanner(long window, int action, KeyEvent event, CallbackInfo info) {
		if (action == InputConstants.PRESS && event.isEscape() && PlannerClient.skipCase()) info.cancel();
		else if (action == InputConstants.PRESS) PlannerClient.keyDown(event.key());
		else if (action == InputConstants.REPEAT && event.isEscape() && PlannerClient.holdsEscape()) info.cancel();
	}
}
