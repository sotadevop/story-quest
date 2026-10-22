package io.github.sotadevop.storyquest.discovery;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

/**
 * Estimates, per loot table, how likely each item is to show up when the table is rolled once
 * (one chest opened, one mob killed, one vault opened). Used to sort loot from rare to common.
 *
 * <p>The math follows the loot table format: within a pool, an entry is picked with
 * weight / total weight per roll; a pool rolls its average number of times; random-chance
 * conditions multiply in; nested tables ("loot_table" entries) are followed. It is an estimate:
 * Looting, Luck and conditions like biome or ominous mode are treated as always or never true,
 * and items picked several ways count as independent.
 */
final class LootChances {

	private final Map<Identifier, JsonObject> tables;
	private final Function<String, List<Item>> tagItems;
	private final Function<String, java.util.Optional<Item>> item;
	private final Map<Identifier, Map<Item, Double>> memo = new HashMap<>();
	private final Set<Identifier> inProgress = new HashSet<>();
	/** Tables that another table pulls in; they are part of their parent, not a source of their own. */
	final Set<Identifier> referenced = new HashSet<>();

	LootChances(Map<Identifier, JsonObject> tables, Function<String, List<Item>> tagItems,
			Function<String, java.util.Optional<Item>> item) {
		this.tables = tables;
		this.tagItems = tagItems;
		this.item = item;
		tables.values().forEach(this::collectReferences);
	}

	/** Item -> chance (0..1) to get at least one per roll of the table. Empty for unknown tables. */
	Map<Item, Double> of(Identifier id) {
		Map<Item, Double> known = memo.get(id);
		if (known != null) {
			return known;
		}
		JsonObject json = tables.get(id);
		if (json == null || !inProgress.add(id)) {
			return Map.of(); // missing, or a table that (indirectly) contains itself
		}
		Map<Item, Double> result = table(json);
		inProgress.remove(id);
		memo.put(id, result);
		return result;
	}

	private Map<Item, Double> table(JsonObject json) {
		Map<Item, Double> out = new LinkedHashMap<>();
		JsonArray pools = json.has("pools") && json.get("pools").isJsonArray() ? json.getAsJsonArray("pools") : new JsonArray();
		for (JsonElement pool : pools) {
			if (pool.isJsonObject()) {
				pool(pool.getAsJsonObject()).forEach((item, p) -> combine(out, item, p));
			}
		}
		return out;
	}

	private Map<Item, Double> pool(JsonObject pool) {
		double rolls = number(pool.get("rolls"), 1);
		double gate = conditions(pool);
		JsonArray entries = pool.has("entries") && pool.get("entries").isJsonArray() ? pool.getAsJsonArray("entries") : new JsonArray();
		double totalWeight = 0;
		for (JsonElement entry : entries) {
			totalWeight += weight(entry);
		}
		Map<Item, Double> perRoll = new LinkedHashMap<>();
		for (JsonElement entry : entries) {
			if (!entry.isJsonObject() || totalWeight <= 0) {
				continue;
			}
			double share = weight(entry) / totalWeight;
			entry(entry.getAsJsonObject()).forEach((item, p) -> combine(perRoll, item, share * p));
		}
		Map<Item, Double> out = new LinkedHashMap<>();
		perRoll.forEach((item, q) -> out.put(item, gate * (1 - Math.pow(1 - Math.min(1, q), rolls))));
		return out;
	}

	/** Chance per item, given that this entry was picked. */
	private Map<Item, Double> entry(JsonObject entry) {
		double gate = conditions(entry);
		Map<Item, Double> out = new LinkedHashMap<>();
		String type = string(entry, "type");
		switch (type) {
			case "minecraft:item" -> item.apply(string(entry, "name")).ifPresent(i -> out.put(i, gate * countChance(entry)));
			case "minecraft:tag" -> {
				List<Item> items = tagItems.apply(string(entry, "name"));
				// "expand": one random item of the tag; otherwise every item of it.
				boolean expand = entry.has("expand") && entry.get("expand").getAsBoolean();
				double each = expand && !items.isEmpty() ? gate / items.size() : gate;
				items.forEach(i -> combine(out, i, each));
			}
			case "minecraft:loot_table" -> {
				JsonElement value = entry.get("value");
				Map<Item, Double> nested = value == null ? Map.of()
					: value.isJsonPrimitive() ? of(Identifier.parse(value.getAsString()))
					: value.isJsonObject() ? table(value.getAsJsonObject()) : Map.of();
				nested.forEach((i, p) -> combine(out, i, gate * p));
			}
			case "minecraft:alternatives", "minecraft:group", "minecraft:sequence" -> {
				if (entry.has("children") && entry.get("children").isJsonArray()) {
					for (JsonElement child : entry.getAsJsonArray("children")) {
						if (child.isJsonObject()) {
							entry(child.getAsJsonObject()).forEach((i, p) -> combine(out, i, gate * p));
						}
					}
				}
			}
			default -> {
				// "empty" and unknown types give nothing
			}
		}
		return out;
	}

	// ------------------------------------------------------------------ conditions and numbers

	/**
	 * Some entries set a count that can be zero (wither skeleton coal: -1 to 1), so the item is
	 * often not there even when the entry is picked. Chance that a uniform count is at least 1.
	 */
	private static double countChance(JsonObject entry) {
		for (String field : new String[] {"modifier", "functions"}) {
			JsonElement list = entry.get(field);
			if (list == null) {
				continue;
			}
			for (JsonElement f : list.isJsonArray() ? list.getAsJsonArray() : asArray(list)) {
				if (f.isJsonObject() && "minecraft:set_count".equals(string(f.getAsJsonObject(), "type"))
						&& !f.getAsJsonObject().has("add")) {
					JsonElement count = f.getAsJsonObject().get("count");
					if (count != null && count.isJsonObject() && "minecraft:uniform".equals(string(count.getAsJsonObject(), "type"))) {
						double min = number(count.getAsJsonObject().get("min"), 1);
						double max = number(count.getAsJsonObject().get("max"), 1);
						if (min < 1 && max > min) {
							return Math.clamp((max - 0.5) / (max - min), 0, 1);
						}
					} else if (count != null && count.isJsonPrimitive() && count.getAsDouble() < 1) {
						return 0;
					}
				}
			}
		}
		return 1;
	}

	private static JsonArray asArray(JsonElement single) {
		JsonArray array = new JsonArray();
		array.add(single);
		return array;
	}

	/** Product of the chances of a holder's conditions ("condition" in 26.3, "conditions" before). */
	private static double conditions(JsonObject holder) {
		double chance = 1;
		if (holder.has("condition")) {
			chance *= condition(holder.get("condition"));
		}
		if (holder.has("conditions") && holder.get("conditions").isJsonArray()) {
			for (JsonElement c : holder.getAsJsonArray("conditions")) {
				chance *= condition(c);
			}
		}
		return chance;
	}

	private static double condition(JsonElement json) {
		if (json.isJsonArray()) {
			double chance = 1;
			for (JsonElement c : json.getAsJsonArray()) {
				chance *= condition(c);
			}
			return chance;
		}
		if (!json.isJsonObject()) {
			return 1; // a reference like "minecraft:tool/can_shear": a requirement, not a chance
		}
		JsonObject c = json.getAsJsonObject();
		return switch (string(c, "type")) {
			case "minecraft:random_chance" -> number(c.get("chance"), 1);
			case "minecraft:random_chance_with_enchanted_bonus" -> number(c.get("unenchanted_chance"), 1);
			case "minecraft:table_bonus" -> c.has("chances") && c.get("chances").isJsonArray()
				&& !c.getAsJsonArray("chances").isEmpty() ? c.getAsJsonArray("chances").get(0).getAsDouble() : 1;
			case "minecraft:all_of" -> condition(c.has("terms") ? c.get("terms") : new JsonArray());
			case "minecraft:any_of" -> {
				double best = 0;
				if (c.has("terms") && c.get("terms").isJsonArray()) {
					for (JsonElement term : c.getAsJsonArray("terms")) {
						best = Math.max(best, condition(term));
					}
				}
				yield c.has("terms") ? best : 1;
			}
			default -> 1;
		};
	}

	private static double weight(JsonElement entry) {
		return entry.isJsonObject() && entry.getAsJsonObject().has("weight")
			? entry.getAsJsonObject().get("weight").getAsDouble() : 1;
	}

	/** A number or a number provider (constant, uniform, binomial) as its average. */
	private static double number(JsonElement json, double fallback) {
		if (json == null) {
			return fallback;
		}
		if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isNumber()) {
			return json.getAsDouble();
		}
		if (json.isJsonObject()) {
			JsonObject o = json.getAsJsonObject();
			return switch (string(o, "type")) {
				case "minecraft:uniform" -> (number(o.get("min"), 0) + number(o.get("max"), 0)) / 2;
				case "minecraft:binomial" -> number(o.get("n"), 0) * number(o.get("p"), 0);
				case "minecraft:constant" -> number(o.get("value"), fallback);
				default -> o.has("value") ? number(o.get("value"), fallback) : fallback;
			};
		}
		return fallback;
	}

	private static void combine(Map<Item, Double> map, Item item, double p) {
		map.merge(item, Math.min(1, p), (a, b) -> 1 - (1 - a) * (1 - b));
	}

	private void collectReferences(JsonElement json) {
		if (json.isJsonObject()) {
			JsonObject o = json.getAsJsonObject();
			if ("minecraft:loot_table".equals(string(o, "type")) && o.has("value") && o.get("value").isJsonPrimitive()) {
				Identifier id = Identifier.tryParse(o.get("value").getAsString());
				if (id != null) {
					referenced.add(id);
				}
			}
			o.entrySet().forEach(e -> collectReferences(e.getValue()));
		} else if (json.isJsonArray()) {
			json.getAsJsonArray().forEach(this::collectReferences);
		}
	}

	private static String string(JsonObject object, String field) {
		JsonElement value = object.get(field);
		return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
	}
}
