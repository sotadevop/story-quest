package io.github.sotadevop.storyquest.mixin.options;

import com.llamalad7.mixinextras.sugar.Local;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.layouts.GridLayout;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A button for this mod's settings in vanilla's Options screen, as the last cell of its button
 * grid, so the settings open without Mod Menu. Other mods adding cells the same way just get
 * the next free cell.
 */
@Mixin(OptionsScreen.class)
public abstract class OptionsScreenMixin extends Screen {
	protected OptionsScreenMixin(Component title) {
		super(title);
	}

	@Inject(method = "init", at = @At(value = "INVOKE",
			target = "Lnet/minecraft/client/gui/layouts/HeaderAndFooterLayout;addToContents(Lnet/minecraft/client/gui/layouts/LayoutElement;)Lnet/minecraft/client/gui/layouts/LayoutElement;"))
	private void storyquest$addSettingsButton(CallbackInfo ci, @Local GridLayout.RowHelper rows) {
		Screen self = this;
		rows.addChild(Button.builder(Component.translatable("storyquest.options.button"),
				button -> this.minecraft.gui.setScreen(new io.github.sotadevop.storyquest.client.StoryQuestSettingsScreen(self))).build());
	}
}
