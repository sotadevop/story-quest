package io.github.sotadevop.storyquest;

import io.github.sotadevop.storyquest.client.ClientConfig;
import io.github.sotadevop.storyquest.client.ClientQuestSync;
import io.github.sotadevop.storyquest.client.JournalKey;
import io.github.sotadevop.storyquest.client.QuestHud;
import net.fabricmc.api.ClientModInitializer;

/**
 * Client entry point. Only loaded on the game client, never on a dedicated server.
 * Sets up receiving quest data, the HUD tracker, the journal key and the client config.
 */
public final class StoryQuestClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		ClientConfig.load();
		ClientQuestSync.register();
		JournalKey.register();
		QuestHud.register();
		io.github.sotadevop.storyquest.client.IntroOverlay.register();
	}
}
