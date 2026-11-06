package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.discovery.LightLevels;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Searching items by what they do instead of by name: "light sources", "food", "fuel". The values
 * are read from the game (block light, food component, furnace fuel), so items from other mods
 * are found too. Each match shows its value after the name, best first.
 */
final class PropertySearch {
	private PropertySearch() {
	}

	private record Match(ClientDiscoveries.ListEntry entry, double sort) {
	}

	/** The items matching a property query, best first, or null if the query is no property. */
	static List<ClientDiscoveries.ListEntry> search(String query, List<ClientDiscoveries.ListEntry> items) {
		String q = query.toLowerCase(Locale.ROOT).trim();
		List<Match> matches = new ArrayList<>();
		if (q.equals("light") || q.startsWith("light source")) {
			for (ClientDiscoveries.ListEntry e : items) {
				int[] light = LightLevels.of(e.icon());
				if (light != null) {
					matches.add(new Match(with(e, "light " + LightLevels.describe(light).replaceFirst(" \\(.*", "")), light[1]));
				}
			}
		} else if (q.equals("food") || q.equals("foods")) {
			for (ClientDiscoveries.ListEntry e : items) {
				FoodProperties food = new ItemStack(e.icon()).get(DataComponents.FOOD);
				if (food != null && food.nutrition() > 0) {
					matches.add(new Match(with(e, food.nutrition() + " food, " + round(food.saturation()) + " saturation"),
						food.nutrition() + food.saturation() / 100.0));
				}
			}
		} else if (q.equals("fuel") || q.equals("fuels")) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) {
				return null;
			}
			for (ClientDiscoveries.ListEntry e : items) {
				int ticks = mc.level.fuelValues().burnDuration(new ItemStack(e.icon()));
				if (ticks > 0) {
					matches.add(new Match(with(e, "smelts " + round(ticks / 200.0) + " items"), ticks));
				}
			}
		} else {
			return null;
		}
		matches.sort(Comparator.comparingDouble(Match::sort).reversed());
		return matches.stream().map(Match::entry).toList();
	}

	private static ClientDiscoveries.ListEntry with(ClientDiscoveries.ListEntry e, String value) {
		return new ClientDiscoveries.ListEntry(e.key(), e.name().copy().append(Component.literal(" (" + value + ")")), e.icon());
	}

	private static String round(double value) {
		double r = Math.round(value * 10) / 10.0;
		return r == Math.rint(r) ? String.valueOf((long) r) : String.valueOf(r);
	}

	/** Whether this item is in the list at all (used to skip it in the name matches below). */
	static boolean contains(List<ClientDiscoveries.ListEntry> list, ClientDiscoveries.ListEntry entry) {
		for (ClientDiscoveries.ListEntry e : list) {
			if (e.key().equals(entry.key())) {
				return true;
			}
		}
		return false;
	}
}
