package io.github.verplent.skyblockplanner.client.mixin;

import io.github.verplent.skyblockplanner.client.Lens;
import net.minecraft.client.gui.render.GuiRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The lens of a case opening shows the game as it is, while everything around it is blurred. */
@Mixin(GuiRenderer.class)
abstract class GuiRendererMixin {
	@Inject(method = "render", at = @At("HEAD"))
	private void keepTheWorld(CallbackInfo info) {
		Lens.beforeGui();
	}
}
