package io.github.sotadevop.storyquest.mixin.common;

import io.github.sotadevop.storyquest.progress.CombatStats;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Counts critical and sweep hits where the game decides them, inside the player's attack, so the
 * combat lessons agree exactly with what happened (particles, damage).
 */
@Mixin(Player.class)
abstract class PlayerCombatMixin {

	/** Called by the attack code when a hit is critical (and from nowhere else on the server). */
	@Inject(method = "crit", at = @At("HEAD"))
	private void storyquest$countCritical(Entity target, CallbackInfo ci) {
		if ((Object) this instanceof ServerPlayer player) {
			CombatStats.add(player, CombatStats.CRITICAL_HIT);
		}
	}

	/** The attack code asks this once per hit; true means the hit sweeps. */
	@Inject(method = "isSweepAttack", at = @At("RETURN"))
	private void storyquest$countSweep(boolean fullCharge, boolean critical, boolean knockback,
			CallbackInfoReturnable<Boolean> cir) {
		if (cir.getReturnValueZ() && (Object) this instanceof ServerPlayer player) {
			CombatStats.add(player, CombatStats.SWEEP_HIT);
		}
	}
}
