package io.github.sotadevop.storyquest;

import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.progress.QuestTracker;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.resource.v1.DataResourceLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common entry point. Runs on both the client and the server (also the built-in server in
 * singleplayer). Quest loading and progress tracking live on this side.
 */
public final class StoryQuest implements ModInitializer {

	public static final String MOD_ID = "storyquest";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		QuestProgress.register();
		DataResourceLoader.get().registerReloadListener(QuestLoader.ID, new QuestLoader());
		QuestTracker.register();
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) ->
			StoryQuestCommand.register(dispatcher));
	}
}
