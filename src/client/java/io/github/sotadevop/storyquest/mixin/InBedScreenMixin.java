package io.github.sotadevop.storyquest.mixin;

import io.github.sotadevop.storyquest.client.IntroOverlay;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** During the story intro, vanilla's "Leave Bed" chat doesn't open (no cursor, no way to skip it). */
@Mixin(Gui.class)
public abstract class InBedScreenMixin {
	@Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
	private void storyquest$noLeaveBedDuringIntro(Screen screen, CallbackInfo ci) {
		if (screen instanceof InBedChatScreen && IntroOverlay.running()) {
			ci.cancel();
		}
	}
}
