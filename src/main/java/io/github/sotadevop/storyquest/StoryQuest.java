package io.github.sotadevop.storyquest;

import io.github.sotadevop.storyquest.discovery.Discoveries;
import io.github.sotadevop.storyquest.discovery.DiscoveryLoader;
import io.github.sotadevop.storyquest.discovery.DiscoveryNetwork;
import io.github.sotadevop.storyquest.discovery.DiscoveryGate;
import io.github.sotadevop.storyquest.discovery.DiscoveryTracker;
import io.github.sotadevop.storyquest.network.QuestBookPayload;
import io.github.sotadevop.storyquest.network.QuestCompletedPayload;
import io.github.sotadevop.storyquest.network.TrackQuestPayload;
import io.github.sotadevop.storyquest.progress.CombatEvents;
import io.github.sotadevop.storyquest.progress.LiveStatus;
import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.progress.QuestTracker;
import io.github.sotadevop.storyquest.progress.Tracking;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.resource.v1.DataResourceLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common entry point. Runs on both the client and the server (also the built-in server in
 * singleplayer). Quest loading, progress tracking and syncing to clients live on this side.
 */
public final class StoryQuest implements ModInitializer {

	public static final String MOD_ID = "storyquest";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		ServerConfig.load();
		QuestProgress.register();
		LiveStatus.register();
		Tracking.register();
		CombatEvents.register();
		io.github.sotadevop.storyquest.progress.CreativePause.register();
		QuestBookPayload.register();
		QuestCompletedPayload.register();
		TrackQuestPayload.register();
		DataResourceLoader.get().registerReloadListener(QuestLoader.ID, new QuestLoader());
		Discoveries.register();
		io.github.sotadevop.storyquest.intro.StoryIntro.register();
		DataResourceLoader.get().registerReloadListener(DiscoveryLoader.ID, new DiscoveryLoader());
		DiscoveryNetwork.register();
		DiscoveryGate.register();
		DiscoveryTracker.register();
		QuestTracker.register();
		CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) ->
			StoryQuestCommand.register(dispatcher));
	}
}
