package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.api.ExtraInventories;
import io.github.sotadevop.storyquest.quest.Goal;
import io.github.sotadevop.storyquest.quest.Quest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * One line per item of an "items" quest (wheat 1/1, carrot 0/1...), so you see which one is
 * missing instead of only "2 / 4". Counted on the client from your own inventory, the same way the
 * server checks it, so it updates instantly.
 */
final class QuestChecklist {

	/** One item of the quest: what it is, how many you have (capped at the target) and how many it needs. */
	record Entry(Item icon, Component name, int have, int need) {
		boolean done() {
			return have >= need;
		}
	}

	private QuestChecklist() {
	}

	/** Empty for quests that aren't "have these items" or ask for only one kind of item. */
	static List<Entry> of(Quest quest) {
		if (!(quest.goal() instanceof Goal.Items items) || items.items().size() < 2) {
			return List.of();
		}
		LocalPlayer player = Minecraft.getInstance().player;
		List<Entry> out = new ArrayList<>();
		for (Goal.ItemCount entry : items.items()) {
			Item icon = iconOf(entry.item());
			int have = player == null ? 0 : Math.min(entry.count(), count(player, entry.item()));
			out.add(new Entry(icon, name(entry.item(), icon), have, entry.count()));
		}
		return out;
	}

	/** The first missing item, for the tracker's one-line hint. */
	static Optional<Entry> firstMissing(Quest quest) {
		return of(quest).stream().filter(e -> !e.done()).findFirst();
	}

	private static int count(LocalPlayer player, String idOrTag) {
		Inventory inventory = player.getInventory();
		boolean tag = idOrTag.startsWith("#");
		Identifier id = Identifier.tryParse(tag ? idOrTag.substring(1) : idOrTag);
		if (id == null) {
			return 0;
		}
		TagKey<Item> key = tag ? TagKey.create(Registries.ITEM, id) : null;
		Item single = tag ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
		int total = 0;
		List<ItemStack> stacks = new ArrayList<>();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			stacks.add(inventory.getItem(slot));
		}
		stacks.addAll(ExtraInventories.of(player)); // a backpack from another mod
		for (ItemStack stack : stacks) {
			if (!stack.isEmpty() && (tag ? stack.is(key) : stack.is(single))) {
				total += stack.getCount();
			}
		}
		return total;
	}

	/** An item, or the first item of a tag ("any log" shows an oak log). */
	private static Item iconOf(String idOrTag) {
		if (idOrTag.startsWith("#")) {
			Identifier id = Identifier.tryParse(idOrTag.substring(1));
			if (id != null) {
				for (Holder<Item> holder : BuiltInRegistries.ITEM.getTagOrEmpty(TagKey.create(Registries.ITEM, id))) {
					return holder.value();
				}
			}
			return Items.BARRIER;
		}
		return Optional.ofNullable(Identifier.tryParse(idOrTag)).flatMap(BuiltInRegistries.ITEM::getOptional).orElse(Items.BARRIER);
	}

	/** "Any log" for tags (from the tag's path), the item's own name otherwise. */
	private static Component name(String idOrTag, Item icon) {
		if (idOrTag.startsWith("#")) {
			String path = idOrTag.substring(idOrTag.indexOf(':') + 1);
			path = path.substring(path.lastIndexOf('/') + 1).replace('_', ' ');
			return Component.literal("Any " + (path.endsWith("s") ? path.substring(0, path.length() - 1) : path));
		}
		return new ItemStack(icon).getHoverName();
	}
}
