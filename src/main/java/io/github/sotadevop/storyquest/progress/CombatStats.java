package io.github.sotadevop.storyquest.progress;

import com.mojang.serialization.Codec;
import io.github.sotadevop.storyquest.StoryQuest;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * How often a player did the fighting moves the combat lessons teach. Vanilla keeps no statistic
 * for these, so the mod counts them itself (see {@link CombatEvents}). Saved, kept on death, not
 * synced: the quest status that the client sees already includes the numbers.
 */
public record CombatStats(Map<String, Integer> counts) {

	/** A hit with the attack bar (nearly) full. */
	public static final String FULL_CHARGE_HIT = "full_charge_hit";
	/** A jump attack while falling: 50% more damage and star particles. */
	public static final String CRITICAL_HIT = "critical_hit";
	/** A hit blocked with a shield. */
	public static final String BLOCK_HIT = "block_hit";
	/** A sword hit that also swept the mobs around the target. */
	public static final String SWEEP_HIT = "sweep_hit";
	/** A fully drawn bow arrow that hit something. */
	public static final String FULL_BOW_HIT = "full_bow_hit";

	public static final Set<String> ACTIONS = Set.of(FULL_CHARGE_HIT, CRITICAL_HIT, BLOCK_HIT, SWEEP_HIT, FULL_BOW_HIT);

	public static final CombatStats EMPTY = new CombatStats(Map.of());

	public static final Codec<CombatStats> CODEC = Codec.unboundedMap(Codec.STRING, Codec.INT)
		.xmap(CombatStats::new, CombatStats::counts);

	public static final AttachmentType<CombatStats> ATTACHMENT = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "combat"),
		builder -> builder
			.persistent(CODEC)
			.copyOnDeath()
			.initializer(() -> EMPTY));

	public CombatStats {
		counts = Map.copyOf(counts);
	}

	public int count(String action) {
		return counts.getOrDefault(action, 0);
	}

	public static void add(ServerPlayer player, String action) {
		if (CreativePause.isPaused(player)) {
			return; // combat lessons don't count in Creative
		}
		CombatStats before = player.getAttachedOrElse(ATTACHMENT, EMPTY);
		Map<String, Integer> next = new HashMap<>(before.counts);
		// Capped well above any quest target, so the number can never overflow.
		next.merge(action, 1, (a, b) -> Math.min(a + b, 1_000_000));
		player.setAttached(ATTACHMENT, new CombatStats(next));
	}

	/** Makes sure the class is loaded, which registers the attachment type. */
	public static void register() {
	}
}
