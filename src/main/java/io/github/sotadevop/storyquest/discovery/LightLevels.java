package io.github.sotadevop.storyquest.discovery;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Light levels read from the game: the lowest and highest light any state of an item's block gives
 * (candles 3 to 12, a redstone lamp 0 or 15, a torch 14). Works for blocks from other mods too.
 */
public final class LightLevels {
	private LightLevels() {
	}

	/** {min, max} of the light the block gives in its states that give any, or null if it never glows. */
	public static int[] of(Item item) {
		if (!(item instanceof BlockItem blockItem)) {
			return null;
		}
		int min = Integer.MAX_VALUE;
		int max = 0;
		boolean dark = false;
		for (BlockState state : blockItem.getBlock().getStateDefinition().getPossibleStates()) {
			int light = state.getLightEmission();
			if (light > 0) {
				min = Math.min(min, light);
				max = Math.max(max, light);
			} else {
				dark = true;
			}
		}
		if (max == 0) {
			return null;
		}
		return new int[] {dark ? 0 : min, max};
	}

	/** "15", "3 to 12" or "15 when on" (a state without light, like an unlit lamp). */
	public static String describe(int[] range) {
		if (range[0] == range[1]) {
			return String.valueOf(range[1]);
		}
		if (range[0] == 0) {
			return "up to " + range[1] + " (depends on its state, e.g. lit or powered)";
		}
		return range[0] + " to " + range[1];
	}
}
