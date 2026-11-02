package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.api.ExtraInventories;
import io.github.sotadevop.storyquest.quest.Quest;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/**
 * Which of a quest's "needs" (a pickaxe that can mine the ore, shears, a bottle...) the player
 * doesn't carry. Checked on the client from the player's own inventory, every frame it's shown;
 * an inventory is small, so that's cheap.
 */
final class QuestNeeds {

	private QuestNeeds() {
	}

	static List<Quest.Need> missing(Quest quest) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || quest.needs().isEmpty()) {
			return List.of();
		}
		List<Quest.Need> out = new ArrayList<>();
		for (Quest.Need need : quest.needs()) {
			if (!has(player, need.item())) {
				out.add(need);
			}
		}
		return out;
	}

	private static boolean has(LocalPlayer player, String item) {
		Inventory inventory = player.getInventory();
		boolean tag = item.startsWith("#");
		Identifier id = Identifier.tryParse(tag ? item.substring(1) : item);
		if (id == null) {
			return true; // a broken entry must not nag the player forever
		}
		TagKey<Item> key = tag ? TagKey.create(Registries.ITEM, id) : null;
		Item single = tag ? null : BuiltInRegistries.ITEM.getOptional(id).orElse(null);
		if (!tag && single == null) {
			return true;
		}
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && (tag ? stack.is(key) : stack.is(single))) {
				return true;
			}
		}
		// A backpack or other storage from another mod (see ExtraInventories).
		for (ItemStack stack : ExtraInventories.of(player)) {
			if (!stack.isEmpty() && (tag ? stack.is(key) : stack.is(single))) {
				return true;
			}
		}
		return false;
	}
}
