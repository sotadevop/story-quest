package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.discovery.Catalog;
import io.github.sotadevop.storyquest.discovery.Category;
import io.github.sotadevop.storyquest.discovery.Discoveries;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * What the client knows for the Discoveries tab: the entry lists, which entries are unlocked
 * (from the synced attachment) and the entry contents the server already sent.
 */
public final class ClientDiscoveries {

	/** One line in the list. */
	public record ListEntry(String key, Component name, Item icon) {
	}

	private static DiscoveryPayloads.Index index = new DiscoveryPayloads.Index(List.of(), Map.of(), Map.of());
	private static final Map<Category, List<ListEntry>> lists = new EnumMap<>(Category.class);
	private static final Map<String, DiscoveryPayloads.Info> infos = new HashMap<>();
	private static final Set<String> pending = new HashSet<>();

	private ClientDiscoveries() {
	}

	static void setIndex(DiscoveryPayloads.Index newIndex) {
		index = newIndex;
		lists.clear();
		infos.clear();
		pending.clear();
	}

	static void clear() {
		setIndex(new DiscoveryPayloads.Index(List.of(), Map.of(), Map.of()));
	}

	static void receive(DiscoveryPayloads.Info info) {
		pending.remove(info.key());
		infos.put(info.key(), info);
	}

	/** The structure or feature listing whose entry covers a structure id or #tag from a quest. */
	static Optional<DiscoveryPayloads.Listing> structureFor(String structure) {
		return index.named().stream().filter(l -> l.matches().contains(structure)).findFirst();
	}

	/** The written listing (structure or underground feature) with this key. */
	static Optional<DiscoveryPayloads.Listing> listing(String key) {
		return index.named().stream().filter(l -> l.key().equals(key)).findFirst();
	}

	/** An icon a written entry set (biomes), or the fallback. */
	static Item iconFor(String key, Item fallback) {
		return index.icons().getOrDefault(key, fallback);
	}

	/** The written "related quests" text of an entry, if it has one. */
	static Optional<String> relatedText(String key) {
		return Optional.ofNullable(index.related().get(key));
	}

	public static Discoveries discoveries() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player == null ? Discoveries.EMPTY : player.getAttachedOrElse(Discoveries.ATTACHMENT, Discoveries.EMPTY);
	}

	public static boolean isUnlocked(String key) {
		return discoveries().has(key);
	}

	/**
	 * The content of an entry, asking the server for it if needed. Returns null while it loads.
	 * An entry that got unlocked since it was loaded is asked for again (it now has full content).
	 */
	public static DiscoveryPayloads.Info info(String key) {
		DiscoveryPayloads.Info info = infos.get(key);
		boolean unlocked = isUnlocked(key);
		if ((info == null || info.unlocked() != unlocked) && pending.add(key)) {
			ClientPlayNetworking.send(new DiscoveryPayloads.Request(key));
		}
		return info != null && info.unlocked() == unlocked ? info : null;
	}

	/** Entries of a category, sorted by name. Built once per world, they don't change while playing. */
	public static List<ListEntry> list(Category category) {
		return lists.computeIfAbsent(category, ClientDiscoveries::build);
	}

	private static List<ListEntry> build(Category category) {
		List<ListEntry> out = new ArrayList<>();
		switch (category) {
			case STRUCTURE, FEATURE -> index.named().stream()
				.filter(s -> Category.ofKey(s.key()).orElse(null) == category)
				.forEach(s -> out.add(new ListEntry(s.key(), Component.literal(s.name()), s.icon())));
			case BIOME -> {
				Minecraft minecraft = Minecraft.getInstance();
				if (minecraft.level != null) {
					for (Identifier id : minecraft.level.registryAccess().lookupOrThrow(Registries.BIOME).keySet()) {
						if (Catalog.isDiscoverableBiome(id)) {
							String key = Category.BIOME.key(id.toString());
							out.add(new ListEntry(key,
								Component.translatable("biome." + id.getNamespace() + "." + id.getPath()),
								index.icons().getOrDefault(key, Items.GRASS_BLOCK)));
						}
					}
				}
			}
			case MOB -> {
				for (EntityType<?> type : Catalog.mobs()) {
					Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
					out.add(new ListEntry(Category.MOB.key(id.toString()), mobName(type, id), Catalog.mobIcon(type)));
				}
			}
			case ITEM -> {
				for (Item item : Catalog.items()) {
					out.add(new ListEntry(Category.ITEM.key(BuiltInRegistries.ITEM.getKey(item).toString()),
						new ItemStack(item).getHoverName(), item));
				}
			}
		}
		if (category != Category.STRUCTURE && category != Category.FEATURE) {
			out.sort(Comparator.comparing(e -> e.name().getString()));
		}
		return List.copyOf(out);
	}

	/**
	 * A mob's name as plain text, made once. Uses a new component instead of the type's shared
	 * description object, and falls back to the id ("Brown Bear" from minecraft:brown_bear) if the
	 * translation comes back empty, so a discovered mob always shows a name.
	 */
	private static Component mobName(EntityType<?> type, Identifier id) {
		String name = Component.translatable(type.getDescriptionId()).getString();
		if (name.isBlank()) {
			StringBuilder out = new StringBuilder();
			for (String word : id.getPath().split("_")) {
				if (!word.isEmpty()) {
					out.append(out.isEmpty() ? "" : " ").append(Character.toUpperCase(word.charAt(0))).append(word.substring(1));
				}
			}
			name = out.toString();
		}
		return Component.literal(name);
	}

	public static int total(Category category) {
		return list(category).size();
	}

	public static int unlocked(Category category) {
		Discoveries d = discoveries();
		int count = 0;
		for (ListEntry entry : list(category)) {
			if (d.has(entry.key())) {
				count++;
			}
		}
		return count;
	}
}
