package io.github.sotadevop.storyquest.progress;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.arrow.AbstractArrow;

/**
 * Counts the combat lessons' moves. Critical and sweep hits come from the game's own attack code
 * (see the PlayerCombatMixin), so they count exactly when the game does them; the rest are seen
 * through Fabric's attack and damage events.
 *
 * <p>If a Minecraft update changes how combat works, these can stop counting without an error,
 * so the server self-test checks that the hooks are in place.
 */
public final class CombatEvents {

	/** The game counts an attack as fully charged from 90% of the bar (the same as for critical hits). */
	private static final float FULL_CHARGE = 0.9f;

	private CombatEvents() {
	}

	public static void register() {
		CombatStats.register();
		// Before the hit lands, while the attack bar still shows how charged it was.
		AttackEntityCallback.EVENT.register((player, level, hand, entity, hitResult) -> {
			if (player instanceof ServerPlayer server && entity instanceof LivingEntity && entity.isAttackable()
					&& !player.isSpectator() && player.getAttackStrengthScale(0.5f) > FULL_CHARGE) {
				CombatStats.add(server, CombatStats.FULL_CHARGE_HIT);
			}
			return InteractionResult.PASS;
		});
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			// A shield block: the player was hit by a mob or a projectile and blocked it.
			if (blocked && entity instanceof ServerPlayer player && source.getEntity() != null) {
				CombatStats.add(player, CombatStats.BLOCK_HIT);
			}
			// A fully drawn bow shoots a "critical" arrow (the one with the sparkle trail).
			if (source.getDirectEntity() instanceof AbstractArrow arrow && arrow.isCritArrow()
					&& source.getEntity() instanceof ServerPlayer shooter && entity != shooter) {
				CombatStats.add(shooter, CombatStats.FULL_BOW_HIT);
			}
		});
	}
}
