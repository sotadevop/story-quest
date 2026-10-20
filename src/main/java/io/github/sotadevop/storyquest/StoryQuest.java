package io.github.sotadevop.storyquest;

import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Common entry point. Runs on both the client and the server (also the built-in server in
 * singleplayer). Quest loading and progress tracking will live on this side.
 */
public final class StoryQuest implements ModInitializer {

	public static final String MOD_ID = "storyquest";
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("StoryQuest loaded");
	}
}
