package io.github.sotadevop.storyquest.discovery;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;

/**
 * "Use X on Y to get Z": things you get by clicking, which are in no recipe or loot table.
 * Two sources:
 * <ul>
 *   <li>data/minecraft/block_transformer/ (since 26.3): what axes, hoes and shovels do to blocks
 *       (stripping, scraping, farmland, paths). Read like every other fact, so it follows the game.</li>
 *   <li>data/&lt;ns&gt;/storyquest/interaction/ (written in quests/interactions.toml): the hardcoded
 *       rest, like carving pumpkins with shears or catching an axolotl in a bucket.</li>
 * </ul>
 */
final class Interactions {

	/** How many source blocks a "Use a hoe on: ..." line names before "and N more". */
	private static final int NAMED_SOURCES = 4;

	private Interactions() {
	}

	/** One interaction as shown in an entry: icons (tool, target...) and the sentence. */
	record Interaction(List<Item> icons, Component how) {
	}

	static void read(ResourceManager resources, FactIndex facts) {
		FactIndex.forEachJsonElement(resources, "block_transformer", (id, json) -> readTransformer(id, json, facts));
		FactIndex.forEachJsonElement(resources, "storyquest/interaction", (id, json) -> {
			if (json.isJsonObject() && json.getAsJsonObject().get("interactions") instanceof JsonArray list) {
				for (JsonElement entry : list) {
					if (entry.isJsonObject()) {
						readWritten(id, entry.getAsJsonObject(), facts);
					}
				}
			}
		});
	}

	// ------------------------------------------------------------------ written interactions

	private static void readWritten(Identifier file, JsonObject json, FactIndex facts) {
		String how = string(json, "how").orElse("");
		Optional<String> toolId = string(json, "tool");
		Optional<String> targetId = string(json, "target");
		Optional<String> mobId = string(json, "mob");

		List<Item> tools = toolId.map(id -> items(id, file, facts)).orElse(List.of());
		List<Item> targets = targetId.map(id -> items(id, file, facts)).orElse(List.of());
		Optional<EntityType<?>> mob = mobId.flatMap(id -> {
			Optional<EntityType<?>> type = BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.tryParse(id));
			if (type.isEmpty()) {
				facts.interactionProblems.add(file + ": unknown mob " + id);
			}
			return type;
		});
		List<Item> gives = new ArrayList<>();
		if (json.get("gives") instanceof JsonArray list) {
			for (JsonElement g : list) {
				gives.addAll(items(g.getAsString(), file, facts));
			}
		}

		// Icons: what you hold, then what you click (a tag shows its first item).
		List<Item> icons = new ArrayList<>();
		if (!tools.isEmpty()) {
			icons.add(tools.get(0));
		}
		if (!targets.isEmpty()) {
			icons.add(targets.get(0));
		}
		mob.ifPresent(type -> icons.add(Catalog.mobIcon(type)));
		Interaction interaction = new Interaction(List.copyOf(icons), Component.literal(how));

		for (Item item : gives) {
			add(facts.obtainedBy, item, interaction);
		}
		for (Item item : tools) {
			add(facts.usesFor, item, interaction);
		}
		for (Item item : targets) {
			add(facts.usesFor, item, interaction);
		}
		mob.ifPresent(type -> facts.mobInteractions.computeIfAbsent(type, k -> new ArrayList<>()).add(interaction));
	}

	/** An item id, a #tag, or a pattern with * ("minecraft:exposed_*"). Unknown ids are reported by the self test. */
	private static List<Item> items(String id, Identifier file, FactIndex facts) {
		List<Item> out = new ArrayList<>();
		if (id.startsWith("#")) {
			Identifier tag = Identifier.tryParse(id.substring(1));
			if (tag != null) {
				for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, tag))) {
					out.add(holder.value());
				}
			}
		} else if (id.contains("*")) {
			Pattern pattern = Pattern.compile(Pattern.quote(id).replace("*", "\\E.*\\Q"));
			for (Item item : BuiltInRegistries.ITEM) {
				if (pattern.matcher(BuiltInRegistries.ITEM.getKey(item).toString()).matches()) {
					out.add(item);
				}
			}
		} else {
			Identifier parsed = Identifier.tryParse(id);
			if (parsed != null) {
				BuiltInRegistries.ITEM.getOptional(parsed).filter(item -> item != Items.AIR).ifPresent(out::add);
			}
		}
		if (out.isEmpty()) {
			facts.interactionProblems.add(file + ": nothing matches " + id);
		}
		return out;
	}

	// ------------------------------------------------------------------ block transformers

	/**
	 * A block_transformer file is a list of transformers; each has rules "if the block matches,
	 * turn it into this". The tools that use it are the item tag of the same name plus "s"
	 * (minecraft:axe -> #minecraft:axes), which is how the vanilla tools are grouped.
	 */
	private static void readTransformer(Identifier id, JsonElement json, FactIndex facts) {
		List<Item> tools = new ArrayList<>();
		TagKey<Item> toolTag = TagKey.create(Registries.ITEM, id.withPath(id.getPath() + "s"));
		for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(toolTag)) {
			tools.add(holder.value());
		}
		if (tools.isEmpty() || !json.isJsonArray()) {
			return;
		}
		Item toolIcon = tools.get(0);
		String toolName = article(id.getPath());
		// Several transformers can do the same thing (copper blocks, copper chests...): one line each on the tool.
		Map<String, Set<Item>> byVerb = new LinkedHashMap<>();
		for (JsonElement transformer : json.getAsJsonArray()) {
			if (!transformer.isJsonObject()) {
				continue;
			}
			JsonObject object = transformer.getAsJsonObject();
			String verb = verb(string(object, "sound").orElse(""), toolName);
			JsonElement provider = object.get("block_state_provider");
			if (provider == null || !provider.isJsonObject() || !(provider.getAsJsonObject().get("rules") instanceof JsonArray rules)) {
				continue;
			}
			Set<Item> allSources = new LinkedHashSet<>();
			for (JsonElement rule : rules) {
				if (!rule.isJsonObject()) {
					continue;
				}
				Set<Item> sources = new LinkedHashSet<>();
				blocksIn(rule.getAsJsonObject().get("if_true"), sources);
				Optional<Item> result = resultOf(rule.getAsJsonObject().get("then"));
				if (sources.isEmpty() || result.isEmpty()) {
					continue;
				}
				sources.remove(result.get());
				allSources.addAll(sources);
				List<Item> icons = new ArrayList<>(List.of(toolIcon));
				icons.add(sources.iterator().next());
				add(facts.obtainedBy, result.get(), new Interaction(icons, useOn(toolName, sources)));
				for (Item source : sources) {
					add(facts.usesFor, source, new Interaction(List.of(toolIcon, result.get()),
						Component.literal("Right-click it with " + toolName + ": it turns into ")
							.append(Component.translatable(result.get().getDescriptionId())).append(".")));
				}
			}
			byVerb.computeIfAbsent(verb, k -> new LinkedHashSet<>()).addAll(allSources);
		}
		byVerb.forEach((verb, sources) -> {
			if (!sources.isEmpty()) {
				Interaction onTool = new Interaction(List.copyOf(sources), Component.literal(verb));
				for (Item tool : tools) {
					add(facts.usesFor, tool, onTool);
				}
			}
		});
	}

	/** "Use an axe on: Oak Log, Oak Wood and 2 more." */
	private static Component useOn(String toolName, Set<Item> sources) {
		MutableComponent text = Component.literal("Right-click with " + toolName + ": ");
		int n = 0;
		for (Item source : sources) {
			if (n == NAMED_SOURCES) {
				text.append(" and " + (sources.size() - NAMED_SOURCES) + " more");
				break;
			}
			if (n > 0) {
				text.append(", ");
			}
			text.append(Component.translatable(source.getDescriptionId()));
			n++;
		}
		return text.append(".");
	}

	/** What a transformer does, from its sound ("minecraft:item.axe.strip" -> stripping). */
	private static String verb(String sound, String toolName) {
		String action = sound.substring(sound.lastIndexOf('.') + 1);
		return switch (action) {
			case "strip" -> "Right-click logs and wood to strip off the bark.";
			case "scrape" -> "Right-click green copper to scrape off one stage of oxidation.";
			case "wax_off" -> "Right-click waxed copper to take the wax off.";
			case "till" -> "Right-click dirt or grass to till it into farmland for crops (coarse and rooted dirt turn into dirt first). Needs air above.";
			case "flatten" -> "Right-click grass or dirt to flatten it into a path. Needs air above.";
			default -> "Right-click these blocks with " + toolName + " to change them.";
		};
	}

	private static String article(String tool) {
		return ("aeiou".indexOf(tool.charAt(0)) >= 0 ? "an " : "a ") + tool.replace('_', ' ').toLowerCase(Locale.ROOT);
	}

	/** Blocks a rule matches, as items. Checks of other positions ("air above") are skipped. */
	private static void blocksIn(JsonElement predicate, Set<Item> out) {
		if (predicate == null || !predicate.isJsonObject()) {
			return;
		}
		JsonObject object = predicate.getAsJsonObject();
		if (object.has("offset") && !isZero(object.get("offset"))) {
			return;
		}
		String type = string(object, "type").orElse("");
		switch (type) {
			case "minecraft:matching_blocks" -> blockSet(object.get("blocks"), out);
			case "minecraft:matching_block_tag" -> string(object, "tag").ifPresent(tag -> blockSet(new JsonPrimitive("#" + tag), out));
			case "minecraft:all_of", "minecraft:any_of" -> {
				if (object.get("predicates") instanceof JsonArray list) {
					list.forEach(p -> blocksIn(p, out));
				}
			}
			default -> {
			}
		}
	}

	/** A block holder set: "id", "#tag" or a list of ids. */
	private static void blockSet(JsonElement json, Set<Item> out) {
		if (json == null) {
			return;
		}
		if (json.isJsonArray()) {
			json.getAsJsonArray().forEach(e -> blockSet(e, out));
			return;
		}
		if (!json.isJsonPrimitive()) {
			return;
		}
		String value = json.getAsString();
		if (value.startsWith("#")) {
			Identifier tag = Identifier.tryParse(value.substring(1));
			if (tag != null) {
				for (Holder<Block> holder : BuiltInRegistries.BLOCK.getTagOrEmpty(TagKey.create(Registries.BLOCK, tag))) {
					blockItem(holder.value()).ifPresent(out::add);
				}
			}
		} else {
			Identifier id = Identifier.tryParse(value);
			if (id != null) {
				BuiltInRegistries.BLOCK.getOptional(id).flatMap(Interactions::blockItem).ifPresent(out::add);
			}
		}
	}

	/** {"id": ...} or {"type": "minecraft:copy_properties", "source": {"id": ...}}. */
	private static Optional<Item> resultOf(JsonElement then) {
		if (then == null || !then.isJsonObject()) {
			return Optional.empty();
		}
		JsonObject object = then.getAsJsonObject();
		if (object.get("source") instanceof JsonObject source) {
			object = source;
		}
		return string(object, "id").map(Identifier::tryParse).flatMap(id -> id == null ? Optional.empty()
			: BuiltInRegistries.BLOCK.getOptional(id)).flatMap(Interactions::blockItem);
	}

	private static Optional<Item> blockItem(Block block) {
		Item item = block.asItem();
		return item == Items.AIR ? Optional.empty() : Optional.of(item);
	}

	private static boolean isZero(JsonElement offset) {
		if (offset.isJsonArray()) {
			for (JsonElement e : offset.getAsJsonArray()) {
				if (e.getAsInt() != 0) {
					return false;
				}
			}
		}
		return true;
	}

	// ------------------------------------------------------------------ helpers

	private static void add(Map<Item, List<Interaction>> map, Item item, Interaction interaction) {
		List<Interaction> list = map.computeIfAbsent(item, k -> new ArrayList<>());
		if (!list.contains(interaction)) {
			list.add(interaction);
		}
	}

	private static Optional<String> string(JsonObject object, String field) {
		JsonElement value = object.get(field);
		return value != null && value.isJsonPrimitive() ? Optional.of(value.getAsString()) : Optional.empty();
	}
}
