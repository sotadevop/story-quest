package io.github.sotadevop.storyquest.discovery;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.sotadevop.storyquest.StoryQuest;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiConsumer;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.util.StrictJsonParser;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Facts read from the game's own data files: recipes, loot tables, villager trades and the mob
 * lists of biomes. Reading the raw JSON (the same files a data pack contains) is robust against
 * Minecraft's internal classes changing, and automatically includes data packs.
 *
 * <p>Built once, on the first Discoveries request after a world start or /reload (takes well under
 * a second), then cached.
 */
public final class FactIndex {

	/** One way to make an item: inputs, the station and how many come out. */
	public record Recipe(String station, List<Icon> inputs, Item result, int count) {
	}

	/** An item with a count, for icon rows. */
	public record Icon(Item item, int count) {
	}

	private static volatile FactIndex cached;

	final Map<Item, List<Recipe>> makes = new HashMap<>();
	final Map<Item, Set<Item>> usedIn = new HashMap<>();
	final Map<Item, Map<String, Component>> sources = new HashMap<>();
	final Map<String, Set<Item>> structureLoot = new HashMap<>();
	final Map<String, Set<Identifier>> structureBiomes = new HashMap<>();
	final Map<Identifier, Set<String>> biomeStructures = new HashMap<>();
	final Map<Identifier, Set<EntityType<?>>> biomeMobs = new HashMap<>();
	final Map<EntityType<?>, Set<Identifier>> mobBiomes = new HashMap<>();
	final Map<EntityType<?>, Set<Item>> mobDrops = new HashMap<>();

	private FactIndex() {
	}

	public static void invalidate() {
		cached = null;
	}

	public static FactIndex get(MinecraftServer server, DiscoveryBook book) {
		FactIndex index = cached;
		if (index == null) {
			long start = System.nanoTime();
			index = new FactIndex();
			index.build(server, book);
			cached = index;
			StoryQuest.LOGGER.info("Built discovery facts in {} ms", (System.nanoTime() - start) / 1_000_000);
		}
		return index;
	}

	// ------------------------------------------------------------------ building

	private void build(MinecraftServer server, DiscoveryBook book) {
		ResourceManager resources = server.getResourceManager();
		forEachJson(resources, "recipe", (id, json) -> readRecipe(json));
		forEachJson(resources, "loot_table", (id, json) -> readLootTable(id, json, book));
		forEachJson(resources, "villager_trade", this::readTrade);
		forEachJson(resources, "worldgen/biome", this::readBiome);
		readStructures(server, book);
	}

	private static void forEachJson(ResourceManager resources, String folder, BiConsumer<Identifier, JsonObject> reader) {
		FileToIdConverter files = FileToIdConverter.json(folder);
		for (Map.Entry<Identifier, Resource> file : files.listMatchingResources(resources).entrySet()) {
			try (Reader in = file.getValue().openAsReader()) {
				JsonElement json = StrictJsonParser.parse(in);
				if (json.isJsonObject()) {
					reader.accept(files.fileToId(file.getKey()), json.getAsJsonObject());
				}
			} catch (Exception e) {
				// One unreadable file must not hide all other facts.
				StoryQuest.LOGGER.debug("Skipping {} for discovery facts: {}", file.getKey(), e.getMessage());
			}
		}
	}

	private void readRecipe(JsonObject json) {
		String type = string(json, "type").orElse("");
		Optional<Icon> result = resultOf(json.get("result"));
		if (result.isEmpty()) {
			return; // special recipes (map cloning, fireworks...) have no fixed result
		}
		Map<Item, Integer> inputs = new LinkedHashMap<>();
		String station;
		switch (type) {
			case "minecraft:crafting_shaped" -> {
				JsonObject key = json.has("key") ? json.getAsJsonObject("key") : new JsonObject();
				JsonArray pattern = json.has("pattern") ? json.getAsJsonArray("pattern") : new JsonArray();
				int width = 0;
				for (JsonElement row : pattern) {
					String line = row.getAsString();
					width = Math.max(width, line.length());
					for (char c : line.toCharArray()) {
						JsonElement ingredient = key.get(String.valueOf(c));
						firstItem(ingredient).ifPresent(item -> inputs.merge(item, 1, Integer::sum));
						allItems(ingredient).forEach(item -> usedBy(item, result.get().item()));
					}
				}
				station = pattern.size() <= 2 && width <= 2 ? "Crafting (also in your inventory)" : "Crafting table";
			}
			case "minecraft:crafting_shapeless" -> {
				JsonArray ingredients = json.has("ingredients") ? json.getAsJsonArray("ingredients") : new JsonArray();
				for (JsonElement ingredient : ingredients) {
					firstItem(ingredient).ifPresent(item -> inputs.merge(item, 1, Integer::sum));
					allItems(ingredient).forEach(item -> usedBy(item, result.get().item()));
				}
				station = ingredients.size() <= 4 ? "Crafting (also in your inventory)" : "Crafting table";
			}
			case "minecraft:crafting_transmute" -> {
				station = "Crafting";
				addInputs(json, inputs, result.get().item(), "input", "material");
			}
			case "minecraft:smelting" -> station = singleInput(json, inputs, result.get().item(), "Furnace");
			case "minecraft:blasting" -> station = singleInput(json, inputs, result.get().item(), "Blast furnace");
			case "minecraft:smoking" -> station = singleInput(json, inputs, result.get().item(), "Smoker");
			case "minecraft:campfire_cooking" -> station = singleInput(json, inputs, result.get().item(), "Campfire");
			case "minecraft:stonecutting" -> station = singleInput(json, inputs, result.get().item(), "Stonecutter");
			case "minecraft:smithing_transform" -> {
				station = "Smithing table";
				addInputs(json, inputs, result.get().item(), "template", "base", "addition");
			}
			default -> {
				return;
			}
		}
		if (inputs.isEmpty()) {
			return;
		}
		List<Icon> icons = new ArrayList<>();
		inputs.forEach((item, count) -> icons.add(new Icon(item, count)));
		makes.computeIfAbsent(result.get().item(), k -> new ArrayList<>())
			.add(new Recipe(station, icons, result.get().item(), result.get().count()));
	}

	private String singleInput(JsonObject json, Map<Item, Integer> inputs, Item result, String station) {
		addInputs(json, inputs, result, "ingredient");
		return station;
	}

	private void addInputs(JsonObject json, Map<Item, Integer> inputs, Item result, String... fields) {
		for (String field : fields) {
			JsonElement ingredient = json.get(field);
			firstItem(ingredient).ifPresent(item -> inputs.merge(item, 1, Integer::sum));
			allItems(ingredient).forEach(item -> usedBy(item, result));
		}
	}

	private void usedBy(Item input, Item result) {
		if (input != result) {
			usedIn.computeIfAbsent(input, k -> new LinkedHashSet<>()).add(result);
		}
	}

	private void readLootTable(Identifier id, JsonObject json, DiscoveryBook book) {
		Set<Item> items = new LinkedHashSet<>();
		collectLootItems(json, items);
		if (items.isEmpty()) {
			return;
		}
		String path = id.getPath();

		for (DiscoveryEntry entry : book.structures()) {
			for (String prefix : entry.loot()) {
				if (path.startsWith(prefix)) {
					structureLoot.computeIfAbsent(entry.id(), k -> new LinkedHashSet<>()).addAll(items);
				}
			}
		}
		if (path.startsWith("entities/")) {
			String mob = path.substring("entities/".length()).split("/")[0];
			BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), mob))
				.ifPresent(type -> mobDrops.computeIfAbsent(type, k -> new LinkedHashSet<>()).addAll(items));
		}

		Optional<Component> label = lootLabel(id);
		if (label.isEmpty()) {
			return;
		}
		for (Item item : items) {
			if (path.startsWith("blocks/") && blockDropsItself(path.substring("blocks/".length()), id.getNamespace(), item)) {
				continue; // "stone drops stone" is not worth listing
			}
			sources.computeIfAbsent(item, k -> new LinkedHashMap<>()).putIfAbsent(label.get().getString(), label.get());
		}
	}

	private static boolean blockDropsItself(String block, String namespace, Item item) {
		return BuiltInRegistries.ITEM.getKey(item).equals(Identifier.fromNamespaceAndPath(namespace, block));
	}

	private void readTrade(Identifier id, JsonObject json) {
		Optional<Item> gives = json.has("gives") && json.get("gives").isJsonObject()
			? string(json.getAsJsonObject("gives"), "id").flatMap(FactIndex::item)
			: Optional.empty();
		if (gives.isEmpty()) {
			return;
		}
		String[] parts = id.getPath().split("/");
		Component label;
		if (parts.length >= 2 && parts[1].matches("[1-5]")) {
			label = Component.literal("Sold by villagers: ")
				.append(Component.translatable("entity.minecraft.villager." + parts[0]))
				.append(" (" + LEVELS[Integer.parseInt(parts[1]) - 1] + ")");
		} else if (parts[0].contains("wandering")) {
			label = Component.literal("Sold by the wandering trader");
		} else {
			label = Component.literal("Trade: " + pretty(id.getPath()));
		}
		sources.computeIfAbsent(gives.get(), k -> new LinkedHashMap<>()).putIfAbsent(label.getString(), label);
	}

	private static final String[] LEVELS = {"novice", "apprentice", "journeyman", "expert", "master"};

	private void readBiome(Identifier biome, JsonObject json) {
		forEachObject(json, object -> {
			if (object.has("spawns_by_category") && object.get("spawns_by_category").isJsonObject()) {
				for (Map.Entry<String, JsonElement> category : object.getAsJsonObject("spawns_by_category").entrySet()) {
					if (!category.getValue().isJsonArray()) {
						continue;
					}
					for (JsonElement spawn : category.getValue().getAsJsonArray()) {
						if (spawn.isJsonObject()) {
							string(spawn.getAsJsonObject(), "type")
								.flatMap(t -> BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(t)))
								.ifPresent(type -> {
									biomeMobs.computeIfAbsent(biome, k -> new LinkedHashSet<>()).add(type);
									mobBiomes.computeIfAbsent(type, k -> new LinkedHashSet<>()).add(biome);
								});
						}
					}
				}
			}
		});
	}

	private void readStructures(MinecraftServer server, DiscoveryBook book) {
		Registry<Structure> registry = server.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		registry.listElements().forEach(holder -> book.structureFor(holder).ifPresent(entry ->
			holder.value().biomes().forEach(biome -> biome.unwrapKey().ifPresent(key -> {
				structureBiomes.computeIfAbsent(entry.id(), k -> new LinkedHashSet<>()).add(key.identifier());
				biomeStructures.computeIfAbsent(key.identifier(), k -> new LinkedHashSet<>()).add(entry.id());
			}))));
	}

	// ------------------------------------------------------------------ labels

	/** A readable name for where a loot table's items come from, or empty to not list it. */
	static Optional<Component> lootLabel(Identifier id) {
		String path = id.getPath();
		String[] parts = path.split("/");
		String rest = parts.length > 1 ? path.substring(parts[0].length() + 1) : "";
		return switch (parts[0]) {
			case "blocks" -> BuiltInRegistries.BLOCK.getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), rest))
				.map(block -> Component.literal("Mined from: ").append(Component.translatable(((Block) block).getDescriptionId())));
			case "entities" -> BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), parts[1]))
				.map(type -> Component.literal("Dropped by: ").append(((EntityType<?>) type).getDescription()));
			case "chests" -> Optional.of(Component.literal("Chest: " + pretty(rest)));
			case "archaeology" -> Optional.of(Component.literal("Brushing suspicious blocks: " + pretty(rest)));
			case "shearing" -> Optional.of(Component.literal("Shearing: " + pretty(rest)));
			case "spawners" -> Optional.of(Component.literal("Trial spawner reward"));
			case "pots" -> Optional.of(Component.literal("Decorated pot: " + pretty(rest)));
			case "gameplay" -> Optional.of(Component.literal(gameplayLabel(rest)));
			case "equipment", "dispensers" -> Optional.empty(); // mob gear and trap ammo, not real sources
			default -> Optional.of(Component.literal(pretty(path)));
		};
	}

	private static String gameplayLabel(String rest) {
		if (rest.startsWith("fishing")) {
			return "Fishing";
		}
		if (rest.startsWith("hero_of_the_village")) {
			return "Gift from villagers (Hero of the Village)";
		}
		return switch (rest) {
			case "piglin_bartering" -> "Bartering with piglins (drop gold near them)";
			case "sniffer_digging" -> "Dug up by sniffers";
			case "cat_morning_gift" -> "Morning gift from a tamed cat";
			case "panda_sneeze" -> "Sneezing baby pandas";
			case "armadillo_shed" -> "Shed by armadillos";
			default -> pretty(rest);
		};
	}

	/** "trial_chambers/reward_rare" -> "Trial Chambers - Reward Rare". */
	static String pretty(String path) {
		StringBuilder out = new StringBuilder();
		for (String part : path.split("/")) {
			if (!out.isEmpty()) {
				out.append(" - ");
			}
			String[] words = part.split("_");
			for (int i = 0; i < words.length; i++) {
				if (words[i].isEmpty()) {
					continue;
				}
				if (i > 0) {
					out.append(' ');
				}
				out.append(words[i].substring(0, 1).toUpperCase(Locale.ROOT)).append(words[i].substring(1));
			}
		}
		return out.toString();
	}

	// ------------------------------------------------------------------ JSON helpers

	private static void collectLootItems(JsonElement json, Set<Item> out) {
		forEachObject(json, object -> {
			String type = string(object, "type").orElse("");
			if (type.equals("minecraft:item")) {
				string(object, "name").flatMap(FactIndex::item).ifPresent(out::add);
			} else if (type.equals("minecraft:tag")) {
				string(object, "name").ifPresent(tag -> out.addAll(tagItems(tag)));
			}
		});
	}

	private static void forEachObject(JsonElement json, java.util.function.Consumer<JsonObject> visitor) {
		if (json.isJsonObject()) {
			JsonObject object = json.getAsJsonObject();
			visitor.accept(object);
			for (Map.Entry<String, JsonElement> child : object.entrySet()) {
				forEachObject(child.getValue(), visitor);
			}
		} else if (json.isJsonArray()) {
			for (JsonElement child : json.getAsJsonArray()) {
				forEachObject(child, visitor);
			}
		}
	}

	private static Optional<Icon> resultOf(JsonElement json) {
		if (json == null) {
			return Optional.empty();
		}
		if (json.isJsonPrimitive()) {
			return item(json.getAsString()).map(item -> new Icon(item, 1));
		}
		if (json.isJsonObject()) {
			JsonObject object = json.getAsJsonObject();
			int count = object.has("count") ? object.get("count").getAsInt() : 1;
			return string(object, "id").flatMap(FactIndex::item).map(item -> new Icon(item, count));
		}
		return Optional.empty();
	}

	/** The item an ingredient shows as: the item itself, or the first item of a tag or list. */
	private static Optional<Item> firstItem(JsonElement ingredient) {
		List<Item> all = allItems(ingredient);
		return all.isEmpty() ? Optional.empty() : Optional.of(all.get(0));
	}

	private static List<Item> allItems(JsonElement ingredient) {
		List<Item> out = new ArrayList<>();
		if (ingredient == null) {
			return out;
		}
		if (ingredient.isJsonArray()) {
			for (JsonElement e : ingredient.getAsJsonArray()) {
				out.addAll(allItems(e));
			}
		} else if (ingredient.isJsonPrimitive()) {
			String value = ingredient.getAsString();
			if (value.startsWith("#")) {
				out.addAll(tagItems(value.substring(1)));
			} else {
				item(value).ifPresent(out::add);
			}
		} else if (ingredient.isJsonObject()) {
			JsonObject object = ingredient.getAsJsonObject();
			string(object, "item").flatMap(FactIndex::item).ifPresent(out::add);
			string(object, "tag").ifPresent(tag -> out.addAll(tagItems(tag)));
		}
		return out;
	}

	private static List<Item> tagItems(String tag) {
		String id = tag.startsWith("#") ? tag.substring(1) : tag;
		List<Item> out = new ArrayList<>();
		for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, Identifier.parse(id)))) {
			out.add(holder.value());
		}
		return out;
	}

	private static Optional<Item> item(String id) {
		try {
			return BuiltInRegistries.ITEM.getOptional(Identifier.parse(id)).filter(item -> item != Items.AIR);
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}

	private static Optional<String> string(JsonObject object, String field) {
		JsonElement value = object.get(field);
		return value != null && value.isJsonPrimitive() ? Optional.of(value.getAsString()) : Optional.empty();
	}
}
