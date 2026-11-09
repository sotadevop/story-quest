package io.github.sotadevop.storyquest.mixin;

import io.github.sotadevop.storyquest.client.IntroOverlay;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The story intro's camera flight: while it runs, the camera is placed and aimed by IntroOverlay. */
@Mixin(Camera.class)
public abstract class IntroCameraMixin {
	@Shadow
	private boolean detached;

	@Shadow
	protected abstract void setPosition(Vec3 position);

	@Shadow
	protected abstract void setRotation(float yRot, float xRot);

	@Inject(method = "update", at = @At("TAIL"))
	private void storyquest$introFlight(DeltaTracker deltaTracker, CallbackInfo ci) {
		IntroOverlay.Shot shot = IntroOverlay.shot();
		if (shot != null) {
			this.detached = true;
			this.setPosition(shot.position());
			this.setRotation(shot.yRot(), shot.xRot());
		}
	}
}
