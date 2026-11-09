package io.github.sotadevop.storyquest.mixin.common;

import io.github.sotadevop.storyquest.intro.StoryIntro;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While the story intro plays, the player stays in the straw bed: the game checks the bed's rule
 * every tick and would otherwise wake him after a few seconds. Only the intro itself wakes him.
 */
@Mixin(LivingEntity.class)
public abstract class IntroSleepMixin {
	/** All ways of waking up end here, on the server and on the client. */
	@Inject(method = "stopSleeping", at = @At("HEAD"), cancellable = true)
	private void storyquest$stayInBedDuringIntro(CallbackInfo ci) {
		if (StoryIntro.holdsInBed((LivingEntity) (Object) this)) {
			ci.cancel();
		}
	}
}
