package io.github.sotadevop.storyquest.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * The "Quests | Discoveries | Guide" tabs at the top of both journal screens, and the panel size both
 * share, so switching tabs doesn't make the window jump.
 */
final class JournalTabs {

	static final int MAX_WIDTH = 440;
	static final int MAX_HEIGHT = 260;
	static final int PAD = 6;
	/** Space above the columns: the tab buttons are 20 high. */
	static final int HEADER = 26;
	private static final int TAB_WIDTH = 72;
	static final int QUESTS = 0;
	static final int DISCOVERIES = 1;
	static final int GUIDE = 2;
	/** KingdomQuest's lines (group "Kingdom"), only there when KingdomQuest is installed. */
	static final int KINGDOM = 3;
	static final String KINGDOM_GROUP = "Kingdom";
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
	static Button[] create(Panel panel, int active) {
		Minecraft minecraft = Minecraft.getInstance();
		Button quests = Button.builder(Component.literal("Quests"),
				b -> minecraft.setScreenAndShow(new QuestJournalScreen(false)))
			.bounds(panel.x() + PAD, panel.y() + PAD - 1, TAB_WIDTH, TAB_HEIGHT).build();
		Button discoveries = Button.builder(Component.literal("Discoveries"),
				b -> openWithIntro(DISCOVERIES, "Discoveries",
					"Everything you find is recorded here: places, mobs, items and more. Each entry explains what it is, "
						+ "where to find it and what to do with it. You can also search for items by what they do, like \"light sources\" or \"food\".",
					DiscoveriesScreen::new))
			.bounds(panel.x() + PAD + TAB_WIDTH + 2, panel.y() + PAD - 1, TAB_WIDTH, TAB_HEIGHT).build();
		Button guide = Button.builder(Component.literal("Guide"),
				b -> openWithIntro(GUIDE, "Guide",
					"Short explanations of game mechanics Minecraft never tells you: how combat works, small tricks with items "
						+ "and blocks, and what changed in newer versions. Read it whenever you're curious.",
					GuideScreen::new))
			.bounds(panel.x() + PAD + 2 * (TAB_WIDTH + 2), panel.y() + PAD - 1, TAB_WIDTH, TAB_HEIGHT).build();
		Button kingdom = Button.builder(Component.literal("Kingdom"),
				b -> openWithIntro(KINGDOM, "Kingdom",
					"Quests for KingdomQuest: found your kingdom, grow it from a camp to a citadel, raise walls and guards, and win "
						+ "villages for your realm. They follow the kingdom book: each quest says where to go next.",
					() -> new QuestJournalScreen(true)))
			.bounds(panel.x() + PAD + 3 * (TAB_WIDTH + 2), panel.y() + PAD - 1, TAB_WIDTH, TAB_HEIGHT).build();
		Button[] tabs = {quests, discoveries, guide, kingdom};
		for (int i = 0; i < tabs.length; i++) {
			tabs[i].active = i != active;
		}
		// Discoveries and Guide appear after the first night (see Reveal).
		boolean shown = Reveal.dayOneDone(ClientQuests.progress());
		discoveries.visible = shown;
		guide.visible = shown;
		// the Kingdom tab: only when the server has KingdomQuest's lines (KingdomQuest installed)
		kingdom.visible = ClientQuests.book().lines().stream().anyMatch(l -> KINGDOM_GROUP.equals(l.data().group()));
		// the shown tabs side by side, no empty slot for a hidden one (it pushed Kingdom into the List | Map switch)
		int x = panel.x() + PAD;
		for (Button tab : tabs) {
			if (tab.visible) {
				tab.setX(x);
				x += TAB_WIDTH + 2;
			}
		}
		return tabs;
	}

	/** The first time a tab is opened, a short vanilla message explains it; after "Got it" it opens. */
	private static void openWithIntro(int tab, String title, String text, java.util.function.Supplier<Screen> screen) {
		Minecraft minecraft = Minecraft.getInstance();
		if (ClientConfig.seenIntro(tab)) {
			minecraft.setScreenAndShow(screen.get());
			return;
		}
		minecraft.setScreenAndShow(new net.minecraft.client.gui.screens.AlertScreen(() -> {
			ClientConfig.setSeenIntro(tab);
			minecraft.setScreenAndShow(screen.get());
		}, Component.literal(title), Component.literal(text), Component.literal("Got it"), true));
	}

	/** Right edge of the tab row, so headers can keep their text clear of it. */
	static int tabsRight(Panel panel) {
		boolean kingdom = ClientQuests.book().lines().stream().anyMatch(l -> KINGDOM_GROUP.equals(l.data().group()));
		int shown = 1 + (Reveal.dayOneDone(ClientQuests.progress()) ? 2 : 0) + (kingdom ? 1 : 0);
		return panel.x() + PAD + shown * (TAB_WIDTH + 2) - 2;
	}
}
