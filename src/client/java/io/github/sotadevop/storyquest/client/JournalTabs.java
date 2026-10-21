package io.github.sotadevop.storyquest.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * The "Quests | Discoveries" tabs at the top of both journal screens, and the panel size both
 * share, so switching tabs doesn't make the window jump.
 */
final class JournalTabs {

	static final int MAX_WIDTH = 440;
	static final int MAX_HEIGHT = 260;
	static final int PAD = 6;
	/** Space above the columns: the tab buttons are 20 high. */
	static final int HEADER = 26;
	private static final int TAB_WIDTH = 80;
	private static final int TAB_HEIGHT = 20;

	/** The panel rectangle: x, y, width, height. */
	record Panel(int x, int y, int w, int h) {
	}

	private JournalTabs() {
	}

	static Panel panel(int screenWidth, int screenHeight) {
		int w = Math.min(screenWidth - 16, MAX_WIDTH);
		int h = Math.min(screenHeight - 16, MAX_HEIGHT);
		return new Panel((screenWidth - w) / 2, (screenHeight - h) / 2, w, h);
	}

	/**
	 * Vanilla buttons as tabs. The tab you're on is shown disabled, the way vanilla option screens
	 * show the current page.
	 */
	static Button[] create(Panel panel, boolean questsActive) {
		Minecraft minecraft = Minecraft.getInstance();
		Button quests = Button.builder(Component.literal("Quests"),
				b -> minecraft.setScreenAndShow(new QuestJournalScreen()))
			.bounds(panel.x() + PAD, panel.y() + PAD - 1, TAB_WIDTH, TAB_HEIGHT).build();
		Button discoveries = Button.builder(Component.literal("Discoveries"),
				b -> minecraft.setScreenAndShow(new DiscoveriesScreen()))
			.bounds(panel.x() + PAD + TAB_WIDTH + 2, panel.y() + PAD - 1, TAB_WIDTH, TAB_HEIGHT).build();
		quests.active = !questsActive;
		discoveries.active = questsActive;
		return new Button[] {quests, discoveries};
	}
}
