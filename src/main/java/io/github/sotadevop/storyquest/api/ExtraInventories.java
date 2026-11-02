package io.github.sotadevop.storyquest.api;

import io.github.sotadevop.storyquest.StoryQuest;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * Items a player carries outside the normal inventory, provided by other mods (a backpack, extra
 * equipment slots). Item quests and "Not in your inventory" count them too.
 *
 * <p>A mod adds itself with a Fabric entrypoint named {@value #ENTRYPOINT} whose class implements
 * {@code java.util.function.Function<Player, List<ItemStack>>}. Only Java and Minecraft types, so
 * that mod doesn't need StoryQuest to compile and works without it. It must answer on both sides
 * (the client checks "Not in your inventory" itself) and must not change the stacks.
 */
public final class ExtraInventories {

	public static final String ENTRYPOINT = "storyquest:inventory";

	private static List<Function<Player, List<ItemStack>>> providers;

	private ExtraInventories() {
	}

	@SuppressWarnings({"unchecked", "rawtypes"})
	private static List<Function<Player, List<ItemStack>>> providers() {
		if (providers == null) {
			List<Function<Player, List<ItemStack>>> found = new ArrayList<>();
			try {
				for (Function provider : FabricLoader.getInstance().getEntrypoints(ENTRYPOINT, Function.class)) {
					found.add(provider);
				}
			} catch (RuntimeException e) {
				StoryQuest.LOGGER.warn("Could not load {} entrypoints", ENTRYPOINT, e);
			}
			providers = List.copyOf(found);
		}
		return providers;
	}

	/** Every extra stack of the player; a provider that fails is skipped, never breaks quests. */
	public static List<ItemStack> of(Player player) {
		List<ItemStack> out = new ArrayList<>();
		for (Function<Player, List<ItemStack>> provider : providers()) {
			try {
				List<ItemStack> stacks = provider.apply(player);
				if (stacks != null) {
					out.addAll(stacks);
				}
			} catch (RuntimeException e) {
				StoryQuest.LOGGER.debug("Extra inventory provider {} failed", provider.getClass().getName(), e);
			}
		}
		return out;
	}
}
