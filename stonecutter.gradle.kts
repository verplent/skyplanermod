plugins {
	id("dev.kikugie.stonecutter")
}

// The version that the sources in src are written for, and that the IDE shows. `./gradlew "Set active project to 26.2"`
// switches them, but commit them only for 26.3.
stonecutter active "26.3" /* [SC] DO NOT EDIT */

stonecutter parameters {
	// 26.2 has the same render calls under com.mojang.blaze3d, and a few other names. Those are swapped here; everything
	// else that differs is in `//? if` blocks: 26.3 has SDL for keys and windows, 26.2 still has GLFW.
	replacements {
		val newer = current.parsed >= "26.3"
		/** Text that reads [old] on 26.2 and [new] from 26.3. */
		fun rename(old: String, new: String) = string(newer) { replace(old, new) }

		rename("com.mojang.blaze3d.GpuFormat;", "com.mojang.renderpearl.api.GpuFormat;")
		rename("com.mojang.blaze3d.textures.FilterMode;", "com.mojang.renderpearl.api.textures.FilterMode;")
		rename("com.mojang.blaze3d.textures.GpuTexture;", "com.mojang.renderpearl.api.textures.GpuTexture;")
		rename("com.mojang.blaze3d.textures.GpuTextureView;", "com.mojang.renderpearl.api.textures.GpuTextureView;")
		rename("com.mojang.blaze3d.pipeline.RenderPipeline;", "com.mojang.renderpearl.api.pipeline.RenderPipeline;")
		rename("InputConstants.Type.KEYSYM", "InputConstants.Type.KEYBOARD")
		rename("InputConstants.isKeyDown(Minecraft.getInstance().getWindow(), ", "InputConstants.isKeyDown(")
		rename("Util.getPlatform().openUri(", "Blaze3D.openUri(")
		rename("import net.minecraft.util.Util;", "import com.mojang.blaze3d.Blaze3D;")
		rename("textInputManager().startTextInput()", "textInputManager().startTextInput(this)")
		rename("textInputManager().stopTextInput()", "textInputManager().stopTextInput(this)")
	}
}
