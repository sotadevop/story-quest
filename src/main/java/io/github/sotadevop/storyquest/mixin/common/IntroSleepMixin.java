package io.github.sotadevop.storyquest.mixin.common;

import io.github.sotadevop.storyquest.intro.StoryIntro;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the story intro plays, the player stays in the straw bed: the game checks the bed's rule
 * every tick and would otherwise wake him after a few seconds. Only the intro itself wakes him.
 */
@Mixin(Player.class)
public abstract class IntroSleepMixin {
	@Inject(method = "stopSleepInBed", at = @At("HEAD"), cancellable = true)
	private void storyquest$stayInBedDuringIntro(boolean wakeImmediately, boolean updateLevelList, CallbackInfo ci) {
		if (StoryIntro.holdsInBed((Player) (Object) this)) {
			ci.cancel();
		}
	}
}
