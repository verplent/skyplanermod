package io.github.verplent.skyblockplanner.client.mixin;

import java.util.ArrayList;
import java.util.List;
import net.dimaskama.mcef.impl.MCEFApiImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyArg;

/** MCEF has no setting for the options that the browser starts with. */
@Mixin(value = MCEFApiImpl.class, remap = false)
abstract class BrowserStartMixin {
	@ModifyArg(method = "<init>", at = @At(value = "INVOKE", target = "Lme/friwi/jcefmaven/CefAppBuilder;addJcefArgs([Ljava/lang/String;)V"))
	private String[] addOptions(String[] options) {
		List<String> all = new ArrayList<>(List.of(options));
		// About every half an hour, the browser measures the memory of the whole game for its statistics, which nobody
		// gets. On Linux it uses a function whose number turns negative once the game has more than 2 GB outside of Java's
		// memory, and then it ends the game. This is the delay until the first time: ten years.
		all.add("--test-memory-log-delay-in-minutes=5256000");
		// On a Wayland desktop the browser connects to Wayland, although it never opens a window there, and crashes when
		// the game quits. Through X11, which nearly all of these desktops have too, it does not.
		String display = System.getenv("DISPLAY");
		if (System.getProperty("os.name").equals("Linux") && display != null && !display.isEmpty()) all.add("--ozone-platform=x11");
		return all.toArray(String[]::new);
	}
}
