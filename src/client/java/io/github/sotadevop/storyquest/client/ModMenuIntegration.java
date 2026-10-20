package io.github.sotadevop.storyquest.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;

/**
 * Adds the "Configure" button for StoryQuest in Mod Menu's mod list.
 * Only loaded by Mod Menu itself, so StoryQuest still works without Mod Menu installed.
 */
public final class ModMenuIntegration implements ModMenuApi {

	@Override
	public ConfigScreenFactory<?> getModConfigScreenFactory() {
		return StoryQuestSettingsScreen::new;
	}
}
