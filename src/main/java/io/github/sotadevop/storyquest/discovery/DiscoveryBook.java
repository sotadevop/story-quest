package io.github.sotadevop.storyquest.discovery;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * All written Discoveries entries, loaded from data. Biomes, mobs and items without a written
 * entry still exist in the Discoveries tab; they just show the automatic facts only.
 */
public final class DiscoveryBook {

	public static final DiscoveryBook EMPTY = new DiscoveryBook(List.of(), List.of(), Map.of());

	private final List<DiscoveryEntry> structures;
	private final List<DiscoveryEntry> features;
	private final Map<String, DiscoveryEntry> byKey;

	private DiscoveryBook(List<DiscoveryEntry> structures, List<DiscoveryEntry> features, Map<String, DiscoveryEntry> byKey) {
		this.structures = structures;
		this.features = features;
		this.byKey = byKey;
	}

	public static DiscoveryBook build(List<DiscoveryEntry.File> files) {
		List<DiscoveryEntry> structures = new ArrayList<>();
		List<DiscoveryEntry> features = new ArrayList<>();
		Map<String, DiscoveryEntry> byKey = new LinkedHashMap<>();
		for (DiscoveryEntry.File file : files) {
			for (DiscoveryEntry entry : file.entries()) {
				byKey.put(file.category().key(entry.id()), entry);
				if (file.category() == Category.STRUCTURE) {
					structures.add(entry);
				} else if (file.category() == Category.FEATURE) {
					features.add(entry);
				}
			}
		}
		return new DiscoveryBook(List.copyOf(structures), List.copyOf(features), Map.copyOf(byKey));
	}

	/** Structure entries in the order they are written in the data file. */
	public List<DiscoveryEntry> structures() {
		return structures;
	}

	/** Underground feature entries, in data file order. */
	public List<DiscoveryEntry> features() {
		return features;
	}

	/** Entries that exist only because they are written (structures and features), with their category. */
	public List<DiscoveryEntry> named() {
		List<DiscoveryEntry> all = new ArrayList<>(structures);
		all.addAll(features);
		return all;
	}

	public List<DiscoveryEntry> named(Category category) {
		return category == Category.STRUCTURE ? structures : category == Category.FEATURE ? features : List.of();
	}

	public Optional<DiscoveryEntry> entry(String key) {
		return Optional.ofNullable(byKey.get(key));
	}

	/** Icons set by written entries, by key. Biomes have no item of their own, so they need this. */
	/**
	 * The written entry of a key; for an item without its own entry, a shared entry written for an
	 * item tag it belongs to (one note for all seven spears, id "#minecraft:spears").
	 */
	public Optional<DiscoveryEntry> entryOrTag(String key) {
		Optional<DiscoveryEntry> own = entry(key);
		if (own.isPresent() || !key.startsWith(Category.ITEM.prefix())) {
			return own;
		}
		Optional<Item> item = BuiltInRegistries.ITEM.getOptional(Identifier.tryParse(Category.idOf(key)));
		if (item.isEmpty()) {
			return Optional.empty();
		}
		Holder<Item> holder = BuiltInRegistries.ITEM.wrapAsHolder(item.get());
		String tagPrefix = Category.ITEM.prefix() + "#";
		for (Map.Entry<String, DiscoveryEntry> e : byKey.entrySet()) {
			if (e.getKey().startsWith(tagPrefix)) {
				Identifier tag = Identifier.tryParse(e.getKey().substring(tagPrefix.length()));
				if (tag != null && holder.is(TagKey.create(Registries.ITEM, tag))) {
					return Optional.of(e.getValue());
				}
			}
		}
		return Optional.empty();
	}

	public Map<String, Item> icons() {
		Map<String, Item> icons = new LinkedHashMap<>();
		byKey.forEach((key, entry) -> entry.icon().ifPresent(icon -> icons.put(key, icon)));
		return icons;
	}

	/** Written "related quests" text by key ("Line: Quest, Quest · Line"), for the client to link. */
	public Map<String, String> related() {
		Map<String, String> related = new LinkedHashMap<>();
		byKey.forEach((key, entry) -> entry.related().ifPresent(text -> related.put(key, text)));
		return related;
	}

	/** The structure entry covering a generated structure (e.g. village_plains -> "village"). */
	public Optional<DiscoveryEntry> structureFor(Holder<Structure> structure) {
		for (DiscoveryEntry entry : structures) {
			for (String match : entry.matches()) {
				boolean hit = match.startsWith("#")
					? structure.is(TagKey.create(Registries.STRUCTURE, Identifier.parse(match.substring(1))))
					: structure.is(Identifier.parse(match));
				if (hit) {
					return Optional.of(entry);
				}
			}
		}
		return Optional.empty();
	}
}
