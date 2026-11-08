package io.github.sotadevop.storyquest.client;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/**
 * StoryQuest's settings, opened from Mod Menu. Uses vanilla buttons so it looks like the
 * game's own options screens. Every change is saved right away.
 */
public final class StoryQuestSettingsScreen extends Screen {

	private static final int BUTTON_WIDTH = 200;
	private static final int BUTTON_HEIGHT = 20;
	private static final int ROW = 24;

	private final Screen parent;

	public StoryQuestSettingsScreen(Screen parent) {
		super(Component.literal("StoryQuest Settings"));
		this.parent = parent;
	}

	@Override
	protected void init() {
		int x = (width - BUTTON_WIDTH) / 2;
		int y = height / 4 + 24;

		addRenderableWidget(CycleButton.onOffBuilder(ClientConfig.showTracker())
			.create(x, y, BUTTON_WIDTH, BUTTON_HEIGHT, Component.literal("Show quest tracker"),
				(button, value) -> ClientConfig.setShowTracker(value)));

		addRenderableWidget(CycleButton.<Boolean>builder(
				modern -> Component.literal(modern ? "Modern" : "Vanilla"), ClientConfig.modernStyle())
			.withValues(true, false)
			.create(x, y + ROW, BUTTON_WIDTH, BUTTON_HEIGHT, Component.literal("Style"),
				(button, value) -> ClientConfig.setModernStyle(value)));

		addRenderableWidget(CycleButton.<String>builder(
				theme -> Component.literal(switch (theme) {
					case "dark" -> "Dark";
					case "light" -> "Light";
					default -> "Auto";
				}), ClientConfig.theme())
			.withValues("auto", "light", "dark")
			.create(x, y + 2 * ROW, BUTTON_WIDTH, BUTTON_HEIGHT, Component.literal("Journal colors"),
				(button, value) -> ClientConfig.setTheme(value)));

		addRenderableWidget(CycleButton.<Boolean>builder(
				map -> Component.literal(map ? "Map" : "List"), ClientConfig.mapView())
			.withValues(false, true)
			.create(x, y + 3 * ROW, BUTTON_WIDTH, BUTTON_HEIGHT, Component.literal("Quest view"),
				(button, value) -> ClientConfig.setMapView(value)));

		addRenderableWidget(CycleButton.onOffBuilder(ClientConfig.locator())
			.create(x, y + 4 * ROW, BUTTON_WIDTH, BUTTON_HEIGHT, Component.literal("Locator in Discoveries"),
				(button, value) -> ClientConfig.setLocator(value)));

		addRenderableWidget(CycleButton.onOffBuilder(ClientConfig.showAllQuests())
			.create(x, y + 5 * ROW, BUTTON_WIDTH, BUTTON_HEIGHT, Component.literal("Show All Quests (spoilers)"),
				(button, value) -> ClientConfig.setShowAllQuests(value)));

		addRenderableWidget(Button.builder(Component.literal("Done"), button -> onClose())
			.bounds(x, height - 40, BUTTON_WIDTH, BUTTON_HEIGHT)
			.build());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		graphics.centeredText(font, getTitle(), width / 2, 20, 0xFFFFFFFF);
	}

	@Override
	public void onClose() {
		// Back to Mod Menu's list instead of closing all menus.
		minecraft.setScreenAndShow(parent);
	}
}
