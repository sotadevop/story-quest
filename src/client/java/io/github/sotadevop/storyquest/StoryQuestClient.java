package io.github.sotadevop.storyquest;

import io.github.sotadevop.storyquest.client.ClientQuestSync;
import net.fabricmc.api.ClientModInitializer;

/**
 * Client entry point. Only loaded on the game client, never on a dedicated server.
 * The HUD tracker and the quest journal screen will live on this side.
 */
public final class StoryQuestClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		ClientQuestSync.register();
	}
}
