package io.github.sotadevop.storyquest.discovery;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.sotadevop.storyquest.StoryQuest;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
	/** Structure (or underground feature) entry id -> loot group ("Vault", "Chest: Supply") -> item -> chance. */
	final Map<String, Map<String, Map<Item, Double>>> structureLoot = new HashMap<>();
	final Map<String, Set<Identifier>> structureBiomes = new HashMap<>();
	final Map<Identifier, Set<String>> biomeStructures = new HashMap<>();
	final Map<Identifier, Set<EntityType<?>>> biomeMobs = new HashMap<>();
	final Map<EntityType<?>, Set<Identifier>> mobBiomes = new HashMap<>();
	/** Mob -> item -> chance per kill. */
	final Map<EntityType<?>, Map<Item, Double>> mobDrops = new HashMap<>();
	/** Items you only get with a certain tool: "shears" or "Silk Touch". */
	final Map<Item, String> toolNeeded = new HashMap<>();
	/** Brewing (data recipes since 26.x): result potion id -> the potion it is brewed from and the ingredient. */
	final Map<String, Brew> brewing = new HashMap<>();

	public record Brew(String from, Item ingredient) {
	}

	/** Items whose block generates in the world (ores, plants, trees...) -> biomes it generates in. */
	final Map<Item, Set<Identifier>> generatesIn = new HashMap<>();

	/** Item -> ways to get it by clicking (shears on a pumpkin). See {@link Interactions}. */
	final Map<Item, List<Interactions.Interaction>> obtainedBy = new HashMap<>();
	/** Tool or block item -> what you can do with it by clicking. */
	final Map<Item, List<Interactions.Interaction>> usesFor = new HashMap<>();
	/** Mob -> what you can do to it (shear, milk, catch in a bucket). */
	final Map<EntityType<?>, List<Interactions.Interaction>> mobInteractions = new HashMap<>();
	/** Ids in the interaction files that match nothing in this game version; reported by the self test. */
	final List<String> interactionProblems = new ArrayList<>();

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
		Map<Identifier, JsonObject> lootTables = new LinkedHashMap<>();
		forEachJson(resources, "loot_table", lootTables::put);
		LootChances chances = new LootChances(lootTables, FactIndex::tagItems, FactIndex::item);
		lootTables.forEach((id, json) -> readLootTable(id, json, book, chances));
		forEachJson(resources, "villager_trade", this::readTrade);
		forEachJson(resources, "worldgen/biome", this::readBiome);
		readGeneration(resources);
		readStructures(server, book);
		Interactions.read(resources, this);
	}

	private static void forEachJson(ResourceManager resources, String folder, BiConsumer<Identifier, JsonObject> reader) {
		forEachJsonElement(resources, folder, (id, json) -> {
			if (json.isJsonObject()) {
				reader.accept(id, json.getAsJsonObject());
			}
		});
	}

	/** Like {@link #forEachJson}, for files that are not objects (block transformers are lists). */
	static void forEachJsonElement(ResourceManager resources, String folder, BiConsumer<Identifier, JsonElement> reader) {
		FileToIdConverter files = FileToIdConverter.json(folder);
		for (Map.Entry<Identifier, Resource> file : files.listMatchingResources(resources).entrySet()) {
			try (Reader in = file.getValue().openAsReader()) {
				reader.accept(files.fileToId(file.getKey()), StrictJsonParser.parse(in));
			} catch (Exception e) {
				// One unreadable file must not hide all other facts.
				StoryQuest.LOGGER.debug("Skipping {} for discovery facts: {}", file.getKey(), e.getMessage());
			}
		}
	}

	private void readRecipe(JsonObject json) {
		String type = string(json, "type").orElse("");
		if (type.equals("minecraft:brewing")) {
			readBrewing(json);
			return;
		}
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

	/** Only drinkable potions: splash and lingering versions are the same chain plus gunpowder. */
	private void readBrewing(JsonObject json) {
		try {
			JsonObject input = json.getAsJsonObject("input");
			JsonObject output = json.getAsJsonObject("output");
			if (!"minecraft:potion".equals(string(input, "item").orElse("")) || !"minecraft:potion".equals(string(output, "id").orElse(""))) {
				return;
			}
			String from = input.getAsJsonObject("potion_contents").get("potions").getAsString();
			String to = output.getAsJsonObject("components").getAsJsonObject("minecraft:potion_contents").get("potion").getAsString();
			firstItem(json.get("reagent")).ifPresent(reagent -> brewing.putIfAbsent(to, new Brew(from, reagent)));
		} catch (RuntimeException e) {
			// Other brewing shapes (tags, lists) are skipped; the written text still explains them.
		}
	}

	/** Item id -> the potions it brews, as names ("Swiftness, Long Swiftness"), for the client's search. */
	Map<String, String> brewingIngredients() {
		Map<String, java.util.TreeSet<String>> byItem = new HashMap<>();
		brewing.forEach((potion, brew) -> {
			String path = potion.contains(":") ? potion.substring(potion.indexOf(':') + 1) : potion;
			StringBuilder name = new StringBuilder();
			for (String word : path.split("_")) {
				if (!word.isEmpty()) {
					name.append(name.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
				}
			}
			byItem.computeIfAbsent(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(brew.ingredient()).toString(),
				k -> new java.util.TreeSet<>()).add(name.toString());
		});
		Map<String, String> out = new HashMap<>();
		byItem.forEach((item, names) -> out.put(item, String.join(", ", names)));
		return out;
	}

	/** The ingredients to brew a potion, in order, starting from a water bottle; empty if unknown. */
	List<Item> brewingSteps(String potion) {
		List<Item> steps = new ArrayList<>();
		String current = potion;
		for (int guard = 0; guard < 10 && !current.equals("minecraft:water"); guard++) {
			Brew brew = brewing.get(current);
			if (brew == null) {
				return List.of();
			}
			steps.add(0, brew.ingredient());
			current = brew.from();
		}
		return current.equals("minecraft:water") ? steps : List.of();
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

	private void readLootTable(Identifier id, JsonObject json, DiscoveryBook book, LootChances chances) {
		// Items named directly in this table; a vault's table only points to other tables, so the
		// chances (which follow those) can have items even when this is empty.
		Set<Item> items = new LinkedHashSet<>();
		collectLootItems(json, items);
		String path = id.getPath();
		// Tables pulled in by another table (vault reward tiers...) are counted as part of their parent.
		boolean root = !chances.referenced.contains(id);

		if (root) {
			for (DiscoveryEntry entry : book.named()) {
				for (String prefix : entry.loot()) {
					if (path.startsWith(prefix)) {
						groupLabel(path).ifPresent(group -> merge(
							structureLoot.computeIfAbsent(entry.id(), k -> new LinkedHashMap<>())
								.computeIfAbsent(group, k -> new LinkedHashMap<>()),
							chances.of(id)));
					}
				}
			}
		}
		if (path.startsWith("entities/") && root) {
			String mob = path.substring("entities/".length()).split("/")[0];
			BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.fromNamespaceAndPath(id.getNamespace(), mob))
				.ifPresent(type -> merge(mobDrops.computeIfAbsent(type, k -> new LinkedHashMap<>()), chances.of(id)));
		}
		if (path.startsWith("blocks/")) {
			String block = path.substring("blocks/".length());
			item(id.getNamespace() + ":" + block).ifPresent(own -> {
				String tool = toolFor(json, own);
				if (tool != null) {
					toolNeeded.put(own, tool);
				}
			});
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

	private static void merge(Map<Item, Double> into, Map<Item, Double> from) {
		from.forEach((item, p) -> into.merge(item, p, (a, b) -> 1 - (1 - a) * (1 - b)));
	}

	/**
	 * Names for loot groups inside a structure. Vaults and spawners get their in-game names;
	 * everything else "Chest: Supply", "Brushing: Desert Pyramid". Empty for tables that aren't loot
	 * (what an ominous spawner throws at you).
	 */
	static Optional<String> groupLabel(String path) {
		switch (path) {
			case "chests/trial_chambers/reward":
				return Optional.of("Vault");
			case "chests/trial_chambers/reward_ominous":
				return Optional.of("Ominous vault");
			case "spawners/trial_chamber/key", "spawners/trial_chamber/consumables":
				return Optional.of("Trial spawner (beaten)");
			case "spawners/ominous/trial_chamber/key", "spawners/ominous/trial_chamber/consumables":
				return Optional.of("Ominous trial spawner (beaten)");
			case "spawners/trial_chamber/items_to_drop_when_ominous":
				return Optional.empty();
			default:
				break;
		}
		String[] parts = path.split("/");
		String kind = switch (parts[0]) {
			case "chests" -> "Chest";
			case "barrels" -> "Barrel";
			case "archaeology" -> "Brushing";
			case "pots" -> "Decorated pot";
			case "spawners" -> "Spawner";
			default -> pretty(parts[0]);
		};
		return Optional.of(kind + ": " + pretty(parts[parts.length - 1]));
	}

	/**
	 * The tool a block's own item needs ("shears", "Silk Touch"), or null when it drops without one
	 * (or not at all). Looks at every way the table can give the item and the conditions above it.
	 */
	private static String toolFor(JsonObject table, Item own) {
		Set<String> ways = new HashSet<>();
		findTool(table, own, null, ways);
		if (ways.isEmpty() || ways.contains("")) {
			return null;
		}
		return ways.contains("shears") ? "shears" : ways.iterator().next();
	}

	private static void findTool(JsonElement json, Item own, String tool, Set<String> ways) {
		if (json.isJsonArray()) {
			json.getAsJsonArray().forEach(child -> findTool(child, own, tool, ways));
			return;
		}
		if (!json.isJsonObject()) {
			return;
		}
		JsonObject object = json.getAsJsonObject();
		String here = tool;
		for (String field : new String[] {"condition", "conditions"}) {
			String found = toolCondition(object.get(field));
			if (found != null) {
				here = found;
			}
		}
		if ("minecraft:item".equals(string(object, "type").orElse(""))
				&& string(object, "name").flatMap(FactIndex::item).filter(i -> i == own).isPresent()) {
			ways.add(here == null ? "" : here);
		}
		for (Map.Entry<String, JsonElement> child : object.entrySet()) {
			if (!child.getKey().equals("condition") && !child.getKey().equals("conditions")) {
				findTool(child.getValue(), own, here, ways);
			}
		}
	}

	private static String toolCondition(JsonElement condition) {
		if (condition == null || condition.isJsonObject()
				&& "minecraft:inverted".equals(string(condition.getAsJsonObject(), "type").orElse(""))) {
			return null; // "without Silk Touch" is the opposite of a requirement
		}
		String text = condition.toString();
		if (text.contains("can_shear") || text.contains("minecraft:shears")) {
			return "shears";
		}
		if (text.contains("silk_touch")) {
			return "Silk Touch";
		}
		return null;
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

	/** Biome id -> its "features" list, for {@link #readGeneration}. */
	private final Map<Identifier, JsonElement> biomeFeatures = new LinkedHashMap<>();

	private void readBiome(Identifier biome, JsonObject json) {
		if (json.has("features")) {
			biomeFeatures.put(biome, json.get("features"));
		}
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

	/**
	 * Which blocks the biomes' world generation places: biome -> placed features -> features ->
	 * block states ({"id": ...} in 26.3, "Name" before) and block state providers. Covers ores,
	 * plants, trees, seagrass... Surface blocks like grass and sand come from surface rules, not
	 * features, so they aren't listed.
	 */
	private void readGeneration(ResourceManager resources) {
		Map<String, JsonObject> features = new HashMap<>();
		forEachJson(resources, "worldgen/placed_feature", (id, json) -> features.put("placed:" + id, json));
		// 26.3 keeps configured features in worldgen/feature; older versions in worldgen/configured_feature.
		forEachJson(resources, "worldgen/feature", (id, json) -> features.put("configured:" + id, json));
		forEachJson(resources, "worldgen/configured_feature", (id, json) -> features.put("configured:" + id, json));
		forEachJson(resources, "worldgen/block_state_provider", (id, json) -> features.put("provider:" + id, json));
		Map<String, Set<Item>> memo = new HashMap<>();
		biomeFeatures.forEach((biome, list) -> {
			Set<Item> placed = new LinkedHashSet<>();
			generatedItems(list, "features", features, memo, new HashSet<>(), placed);
			placed.forEach(item -> generatesIn.computeIfAbsent(item, k -> new LinkedHashSet<>()).add(biome));
		});
	}

	/** Keys whose string values are blocks the feature places. */
	private static final Set<String> PLACED_BLOCK_KEYS = Set.of("Name", "id", "state", "states", "data", "block",
		"base_block", "pointed_block", "decor_state", "hat_state", "stem_state", "high_states", "low_states",
		"output_state", "default_state", "contents", "rim");
	/** Keys whose string values point to other (placed) features. */
	private static final Set<String> FEATURE_KEYS = Set.of("feature", "features", "default", "feature_true",
		"feature_false", "vegetation_feature", "placed_feature");

	/**
	 * Walks a feature's JSON. The key decides what a string means, because the same id can be a block
	 * in one place ("state": "minecraft:cave_vines") and a block filter in another ("blocks": [...]).
	 */
	private static void generatedItems(JsonElement json, String key, Map<String, JsonObject> features,
			Map<String, Set<Item>> memo, Set<String> visiting, Set<Item> out) {
		if (json.isJsonArray()) {
			json.getAsJsonArray().forEach(child -> generatedItems(child, key, features, memo, visiting, out));
		} else if (json.isJsonObject()) {
			for (Map.Entry<String, JsonElement> child : json.getAsJsonObject().entrySet()) {
				if (child.getKey().equals("type") && child.getValue().isJsonPrimitive()) {
					// Features that place a fixed block without naming it in the data.
					Item fixed = HARDCODED_FEATURES.get(child.getValue().getAsString());
					if (fixed != null) {
						out.add(fixed);
					}
				} else {
					generatedItems(child.getValue(), child.getKey(), features, memo, visiting, out);
				}
			}
		} else if (json.isJsonPrimitive() && json.getAsJsonPrimitive().isString() && key != null) {
			String value = json.getAsString();
			if (PLACED_BLOCK_KEYS.contains(key)) {
				blockItem(value).ifPresent(out::add);
			}
			String kind = FEATURE_KEYS.contains(key) ? "feature" : key.endsWith("provider") ? "provider" : null;
			Identifier id = kind == null ? null : Identifier.tryParse(value);
			if (id == null) {
				return;
			}
			for (String prefix : kind.equals("provider") ? new String[] {"provider:"} : new String[] {"placed:", "configured:"}) {
				String ref = prefix + id;
				JsonObject feature = features.get(ref);
				if (feature == null) {
					continue;
				}
				Set<Item> known = memo.get(ref);
				if (known == null && visiting.add(ref)) {
					known = new LinkedHashSet<>();
					generatedItems(feature, null, features, memo, visiting, known);
					memo.put(ref, known);
					visiting.remove(ref);
				}
				if (known != null) {
					out.addAll(known);
				}
			}
		}
	}

	private static final Map<String, Item> HARDCODED_FEATURES = Map.of(
		"minecraft:kelp", Items.KELP,
		"minecraft:sea_pickle", Items.SEA_PICKLE,
		"minecraft:bamboo", Items.BAMBOO,
		"minecraft:vines", Items.VINE);

	private static Optional<Item> blockItem(String blockId) {
		Identifier id = Identifier.tryParse(blockId);
		if (id == null) {
			return Optional.empty();
		}
		return BuiltInRegistries.BLOCK.getOptional(id).map(block -> ((Block) block).asItem()).filter(item -> item != Items.AIR);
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
				.map(type -> Component.literal("Dropped by: ").append(Component.translatable(((EntityType<?>) type).getDescriptionId())));
			case "chests" -> Optional.of(Component.literal(rest.startsWith("trial_chambers/reward_ominous") ? "Ominous vault (trial chambers)"
				: rest.startsWith("trial_chambers/reward") ? "Vault (trial chambers)" : "Chest: " + pretty(rest)));
			case "archaeology" -> Optional.of(Component.literal("Brushing suspicious blocks: " + pretty(rest)));
			case "shearing" -> Optional.of(Component.literal("Shearing: " + pretty(rest)));
			case "spawners" -> rest.contains("items_to_drop_when_ominous") ? Optional.empty()
				: Optional.of(Component.literal(rest.startsWith("ominous") ? "Ominous trial spawner reward" : "Trial spawner reward"));
			case "pots" -> Optional.of(Component.literal("Decorated pot: " + pretty(rest)));
			case "gameplay" -> Optional.of(Component.literal(gameplayLabel(rest)));
			case "harvest" -> Optional.of(Component.literal("Picked from: " + pretty(rest) + " (right-click it)"));
			case "brush" -> Optional.of(Component.literal("Brushing: " + pretty(rest)));
			case "carve" -> Optional.of(Component.literal("Carving with shears: " + pretty(rest)));
			case "till" -> Optional.of(Component.literal("Tilling with a hoe: " + pretty(rest)));
			case "charged_creeper" -> Optional.of(Component.literal("Killed by a charged creeper's explosion: " + pretty(rest)));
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
			case "turtle_grow" -> "Dropped when a baby turtle grows up";
			case "chicken_lay" -> "Laid by chickens";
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
