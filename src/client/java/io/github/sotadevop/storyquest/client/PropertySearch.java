package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.discovery.LightLevels;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Searching items by what they do instead of by name: "light sources" and "food". The values
 * are read from the game (block light, food component), so items from other mods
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
			for (ClientDiscoveries.ListEntry e : items) {
				ItemStack stack = new ItemStack(e.icon());
				double ticks = firstNumber(stack.get(DataComponents.COOKING_FUEL), net.minecraft.world.item.component.CookingFuel.CODEC);
				if (ticks > 0) {
					matches.add(new Match(with(e, "smelts " + round(ticks / 200.0) + " items"), ticks));
				}
			}
		} else if (q.startsWith("compost")) {
			for (ClientDiscoveries.ListEntry e : items) {
				ItemStack stack = new ItemStack(e.icon());
				var compostable = stack.get(DataComponents.COMPOSTABLE);
				if (compostable != null) {
					double layers = firstNumber(compostable, net.minecraft.world.item.component.Compostable.CODEC);
					String value = layers > 0 && layers < 1 ? Math.round(layers * 100) + "% chance for a layer"
						: layers >= 1 ? round(layers) + " layer" + (layers == 1 ? "" : "s") : "compostable";
					matches.add(new Match(with(e, value), layers));
				}
			}
		} else if (q.startsWith("brew") || q.equals("potion ingredients")) {
			java.util.Map<String, String> brewing = ClientDiscoveries.brewing();
			for (ClientDiscoveries.ListEntry e : items) {
				String potions = brewing.get(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(e.icon()).toString());
				if (potions != null) {
					matches.add(new Match(with(e, "brews " + potions), potions.length()));
				}
			}
		} else if (q.startsWith("weapon")) {
			for (ClientDiscoveries.ListEntry e : items) {
				double[] dmg = attackStats(e.icon());
				if (dmg != null) {
					matches.add(new Match(with(e, round(dmg[0]) + " damage, " + round(dmg[0] * dmg[1]) + " per second"), dmg[0] * dmg[1]));
				}
			}
		} else if (q.equals("armor") || q.equals("armour")) {
			for (ClientDiscoveries.ListEntry e : items) {
				double[] armor = armorStats(e.icon());
				if (armor != null) {
					String tough = armor[1] > 0 ? ", " + round(armor[1]) + " toughness" : "";
					matches.add(new Match(with(e, round(armor[0]) + " armor" + tough), armor[0] + armor[1] / 100.0));
				}
			}
		} else if (q.startsWith("blast") || q.startsWith("explosion")) {
			for (ClientDiscoveries.ListEntry e : items) {
				if (e.icon() instanceof BlockItem block) {
					float resistance = block.getBlock().getExplosionResistance();
					// Creepers (power 3) and TNT (power 4) can't break blocks this strong.
					if (resistance >= 100 && resistance < 3_600_000) {
						matches.add(new Match(with(e, "blast resistance " + round(resistance)), resistance));
					}
				}
			}
		} else if (q.startsWith("flammable") || q.equals("burns")) {
			for (ClientDiscoveries.ListEntry e : items) {
				if (e.icon() instanceof BlockItem block && block.getBlock().defaultBlockState().ignitedByLava()) {
					matches.add(new Match(with(e, "catches fire"), 0));
				}
			}
		} else if (q.startsWith("spawn")) {
			Minecraft mc = Minecraft.getInstance();
			if (mc.level == null) {
				return null;
			}
			for (ClientDiscoveries.ListEntry e : items) {
				if (e.icon() instanceof BlockItem block) {
					BlockState state = block.getBlock().defaultBlockState();
					// Solid enough to stand on, but monsters can't spawn on top (slabs, glass, leaves, ...).
					if (!state.getCollisionShape(mc.level, BlockPos.ZERO).isEmpty()
							&& !state.isValidSpawn(mc.level, BlockPos.ZERO, net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("zombie")))) {
						matches.add(new Match(with(e, "no mob spawns"), 0));
					}
				}
			}
		} else {
			return null;
		}
		matches.sort(Comparator.comparingDouble(Match::sort).reversed());
		return matches.stream().map(Match::entry).toList();
	}

	/** {damage per hit, hits per second} of a weapon, from its attribute modifiers; null if it isn't one. */
	private static double[] attackStats(Item item) {
		ItemAttributeModifiers modifiers = new ItemStack(item).get(DataComponents.ATTRIBUTE_MODIFIERS);
		if (modifiers == null) {
			return null;
		}
		double[] stats = {1, 4};
		boolean[] weapon = {false};
		modifiers.forEach(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
			if (modifier.operation() != AttributeModifier.Operation.ADD_VALUE) {
				return;
			}
			if (attribute.equals(Attributes.ATTACK_DAMAGE)) {
				stats[0] += modifier.amount();
				weapon[0] = true;
			} else if (attribute.equals(Attributes.ATTACK_SPEED)) {
				stats[1] += modifier.amount();
			}
		});
		return weapon[0] && stats[1] > 0 ? stats : null;
	}

	/** {armor, toughness} of a piece of armor; null if it gives none. */
	private static double[] armorStats(Item item) {
		ItemAttributeModifiers modifiers = new ItemStack(item).get(DataComponents.ATTRIBUTE_MODIFIERS);
		if (modifiers == null) {
			return null;
		}
		double[] stats = {0, 0};
		modifiers.modifiers().forEach(entry -> {
			if (entry.modifier().operation() != AttributeModifier.Operation.ADD_VALUE) {
				return;
			}
			if (entry.attribute().equals(Attributes.ARMOR)) {
				stats[0] += entry.modifier().amount();
			} else if (entry.attribute().equals(Attributes.ARMOR_TOUGHNESS)) {
				stats[1] += entry.modifier().amount();
			}
		});
		return stats[0] > 0 ? stats : null;
	}

	/**
	 * The first number in a component's data. Fuel time and compost chance are number providers in
	 * 26.x; encoding the component and taking its first number covers plain values and simple
	 * providers without depending on the provider classes. 0 if there is none.
	 */
	private static <T> double firstNumber(T component, com.mojang.serialization.Codec<T> codec) {
		if (component == null) {
			return 0;
		}
		return codec.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, component).result()
			.map(PropertySearch::firstNumber).orElse(0.0);
	}

	private static double firstNumber(com.google.gson.JsonElement json) {
		if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isNumber()) {
			return json.getAsDouble();
		}
		if (json.isJsonObject()) {
			for (var entry : json.getAsJsonObject().entrySet()) {
				double n = firstNumber(entry.getValue());
				if (n > 0) {
					return n;
				}
			}
		}
		if (json.isJsonArray()) {
			for (var element : json.getAsJsonArray()) {
				double n = firstNumber(element);
				if (n > 0) {
					return n;
				}
			}
		}
		return 0;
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
