package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.discovery.Catalog;
import io.github.sotadevop.storyquest.discovery.Category;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import io.github.sotadevop.storyquest.quest.Goal;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * Connects quests and Discoveries entries in both directions: what a quest is about (its items,
 * mobs, places and needs) and which quests belong to an entry (those, plus the entry's written
 * "related quests"). Worked out on the client from data it already has.
 */
final class QuestLinks {

	/** A Discoveries entry a quest points to. */
	record Link(String key, Item icon, Component name) {
	}

	private QuestLinks() {
	}

	/** Entries a quest is about, without duplicates, in the order the quest names them. */
	static List<Link> of(Quest quest) {
		Map<String, Link> out = new LinkedHashMap<>();
		Goal goal = quest.goal();
		if (goal instanceof Goal.Items items) {
			items.items().forEach(i -> item(out, i.item()));
		} else if (goal instanceof Goal.Stat stat) {
			for (Identifier id : stat.ids()) {
				switch (stat.stat()) {
					case "killed" -> mob(out, id);
					case "mined" -> BuiltInRegistries.BLOCK.getOptional(id).ifPresent(block -> item(out, block.asItem()));
					default -> item(out, id.toString());
				}
			}
		} else if (goal instanceof Goal.Location location) {
			location.structure().ifPresent(s -> ClientDiscoveries.structureFor(s).ifPresent(l ->
				out.putIfAbsent(l.key(), new Link(l.key(), l.icon(), Component.literal(l.name())))));
			location.biome().filter(b -> !b.startsWith("#")).map(Identifier::tryParse).ifPresent(id -> {
				String key = Category.BIOME.key(id.toString());
				out.putIfAbsent(key, new Link(key, ClientDiscoveries.iconFor(key, Items.GRASS_BLOCK),
					Component.translatable("biome." + id.getNamespace() + "." + id.getPath())));
			});
		} else if (goal instanceof Goal.Near near) {
			mob(out, near.entity());
		} else if (goal instanceof Goal.Riding riding) {
			mob(out, riding.entity());
		} else if (goal instanceof Goal.Discovered discovered) {
			for (String key : discovered.keys()) {
				ClientDiscoveries.listing(key).ifPresent(l ->
					out.putIfAbsent(l.key(), new Link(l.key(), l.icon(), Component.literal(l.name()))));
			}
		}
		quest.needs().forEach(n -> item(out, n.item()));
		return List.copyOf(out.values());
	}

	/**
	 * The Discoveries entry the locator can search for this quest: the structure or biome of a
	 * "find this place" quest. Empty for everything else.
	 */
	static Optional<String> locatableKey(Quest quest) {
		if (!(quest.goal() instanceof Goal.Location location)) {
			return Optional.empty();
		}
		if (location.structure().isPresent()) {
			return location.structure().flatMap(ClientDiscoveries::structureFor).map(DiscoveryPayloads.Listing::key)
				.filter(key -> key.startsWith(Category.STRUCTURE.prefix()));
		}
		return location.biome().filter(b -> !b.startsWith("#")).map(Category.BIOME::key);
	}

	/** Cached per entry; dropped when a new quest book arrives (join, /reload). */
	private static final Map<String, List<Quest>> CACHE = new HashMap<>();
	private static QuestBook cachedBook;

	/** Quests that belong to a Discoveries entry: the ones about it, then its written related quests. */
	static List<Quest> questsFor(String key) {
		QuestBook book = ClientQuests.book();
		if (book != cachedBook) {
			CACHE.clear();
			cachedBook = book;
		}
		return CACHE.computeIfAbsent(key, k -> find(book, k));
	}

	private static List<Quest> find(QuestBook book, String key) {
		Map<String, Quest> out = new LinkedHashMap<>();
		for (QuestBook.Line line : book.lines()) {
			for (Quest quest : line.data().quests()) {
				if (of(quest).stream().anyMatch(link -> link.key().equals(key))) {
					out.putIfAbsent(quest.id(), quest);
				}
			}
		}
		ClientDiscoveries.relatedText(key).ifPresent(text -> parseRelated(book, text).forEach(q -> out.putIfAbsent(q.id(), q)));
		return List.copyOf(out.values());
	}

	/**
	 * "Line: Quest, Quest · Line" to quests. A line named without quests stands for its first main
	 * quest. Line titles can contain ':' themselves ("Getting Started I: The First Day").
	 */
	private static List<Quest> parseRelated(QuestBook book, String text) {
		List<Quest> out = new ArrayList<>();
		for (String part : text.split("·")) {
			String trimmed = part.trim();
			QuestBook.Line best = null;
			for (QuestBook.Line line : book.lines()) {
				String title = line.data().title();
				if ((trimmed.equals(title) || trimmed.startsWith(title + ":"))
						&& (best == null || title.length() > best.data().title().length())) {
					best = line;
				}
			}
			if (best == null) {
				continue;
			}
			String rest = trimmed.length() > best.data().title().length() ? trimmed.substring(best.data().title().length() + 1) : "";
			if (rest.isBlank()) {
				best.data().quests().stream().filter(Quest::isMain).findFirst().ifPresent(out::add);
				continue;
			}
			for (String name : rest.split(",")) {
				String wanted = name.trim();
				best.data().quests().stream().filter(q -> q.title().equals(wanted)).findFirst().ifPresent(out::add);
			}
		}
		return out;
	}

	private static void item(Map<String, Link> out, String itemOrTag) {
		if (itemOrTag.startsWith("#")) {
			Identifier tag = Identifier.tryParse(itemOrTag.substring(1));
			if (tag != null) {
				for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, tag))) {
					item(out, holder.value());
					return; // the first item stands for the group ("any log" -> one log)
				}
			}
			return;
		}
		Optional.ofNullable(Identifier.tryParse(itemOrTag)).flatMap(BuiltInRegistries.ITEM::getOptional)
			.ifPresent(item -> item(out, item));
	}

	private static void item(Map<String, Link> out, Item item) {
		if (item == Items.AIR || !Catalog.isDiscoverableItem(item)) {
			return;
		}
		String key = Category.ITEM.key(BuiltInRegistries.ITEM.getKey(item).toString());
		out.putIfAbsent(key, new Link(key, item, new ItemStack(item).getHoverName()));
	}

	private static void mob(Map<String, Link> out, Identifier id) {
		BuiltInRegistries.ENTITY_TYPE.getOptional(id).filter(Catalog::isDiscoverableMob).ifPresent(type -> {
			String key = Category.MOB.key(id.toString());
			out.putIfAbsent(key, new Link(key, Catalog.mobIcon(type),
				Component.translatable(((EntityType<?>) type).getDescriptionId())));
		});
	}
}
