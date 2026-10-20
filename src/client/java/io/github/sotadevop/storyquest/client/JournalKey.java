package io.github.sotadevop.storyquest.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.sotadevop.storyquest.StoryQuest;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The "Open Quest Journal" key, J by default. Listed under its own "StoryQuest" category in
 * Options > Controls > Key Binds, where it can be changed like any vanilla key.
 */
public final class JournalKey {

	private static final KeyMapping.Category CATEGORY =
		KeyMapping.Category.register(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "main"));

	public static final KeyMapping KEY = KeyMappingHelper.registerKeyMapping(
		new KeyMapping("key.storyquest.journal", InputConstants.KEY_J, CATEGORY));

	private JournalKey() {
	}

	public static void register() {
		// Key presses only count while no screen is open, so this can't open a second journal.
		ClientTickEvents.END_CLIENT_TICK.register(client -> {
			while (KEY.consumeClick()) {
				client.setScreenAndShow(new QuestJournalScreen());
			}
		});
	}

	/** The bound key's name, e.g. "J", for hints in the HUD. */
	public static Component keyName() {
		return KeyMappingHelper.getBoundKeyOf(KEY).getDisplayName();
	}
}
