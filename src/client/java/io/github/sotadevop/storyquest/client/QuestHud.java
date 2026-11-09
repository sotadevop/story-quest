package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.mixin.ToastManagerAccessor;
import io.github.sotadevop.storyquest.progress.GoalChecker;
import io.github.sotadevop.storyquest.quest.Quest;
import java.util.BitSet;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * The quest tracker on the right side of the screen: the current main quest with its progress,
 * optionally one side quest, and a hint for the journal key.
 *
 * <p>Styled like vanilla chat (semi-transparent black, white text with shadow) so it reads as
 * part of the game. It sits below the toast area, so a "Quest complete!" toast never covers it.
 */
public final class QuestHud implements HudElement {

	private static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "tracker");

	private static final int WIDTH = 150;
	private static final int MARGIN = 4;
	// Below one toast (32 high) and both rows of status effect icons (good and bad effects).
	private static final int TOP = 56;
	// Height of one toast row; vanilla toasts are 32 pixels high and stack downward.
	private static final int TOAST_ROW = 32;
	// How fast the tracker follows the toasts: fraction of the remaining distance per millisecond.
	private static final float SLIDE_SPEED = 0.012f;
	private static final int PAD = 4;
	private static final int ICON = 16;
	private static final int TEXT_X = PAD + ICON + 4;

	private static final int BACKGROUND = 0x8C000000;
	private static final int YELLOW = 0xFFFFFF55;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int GRAY = 0xFFC8C8C8;
	/** Orange like vanilla warnings: something is missing, but nothing is wrong yet. */
	private static final int NEEDS = 0xFFFFAA55;
	private static final int BAR_TRACK = 0x40FFFFFF;
	private static final int BAR_FILL = 0xFF6FD23A;

	private float shownTop = TOP;
	private long lastFrameNanos = System.nanoTime();

	private QuestHud() {
	}

	public static void register() {
		// After the status effect icons, so it is drawn on top of the right side of the screen.
		HudElementRegistry.attachElementAfter(VanillaHudElements.MOB_EFFECTS, ID, new QuestHud());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (IntroOverlay.cutscene()) {
			return;
		}
		Minecraft minecraft = Minecraft.getInstance();
		Optional<Quest> main = ClientQuests.shownMain();
		if (!ClientConfig.showTracker() || minecraft.player == null) {
			return; // turned off in the settings or nothing loaded yet
		}
		// Only tracked quests show. With nothing tracked (a new world, or after Stop tracking)
		// just the journal hint is left, so the player knows where to pick a quest.
		Optional<Quest> side = ClientQuests.shownSide(main);
		Font font = minecraft.font;

		List<Quest.Need> missing = main.map(QuestNeeds::missing).orElse(List.of());
		// The first item of the quest you don't have yet (Crop Variety: "Still missing: Potato").
		Optional<QuestChecklist.Entry> missingItem = main.flatMap(QuestChecklist::firstMissing);
		Optional<String> direction = main.flatMap(QuestHud::direction);
		int mainHeight = main.isEmpty() ? PAD - 4 : PAD + 9 + 2 + 9 + 4 + (missing.isEmpty() ? 0 : 11)
			+ (missingItem.isPresent() ? 11 : 0) + (direction.isPresent() ? 11 : 0);
		int sideHeight = side.isPresent() ? 4 + 9 + 2 + 9 : 0;
		int hintHeight = 4 + 9 + PAD;
		int height = mainHeight + sideHeight + hintHeight;

		int x = graphics.guiWidth() - WIDTH - MARGIN;
		int y = Math.round(slideTowards(targetTop(minecraft)));
		boolean hintOnly = main.isEmpty() && side.isEmpty();
		String hint = "[" + JournalKey.keyName().getString() + "] Journal";
		if (hintOnly) {
			// A small box that fits the hint instead of the full tracker width.
			int w = font.width(hint) + 2 * PAD;
			int h = 9 + 2 * PAD;
			int left = graphics.guiWidth() - w - MARGIN;
			background(graphics, left, y, w, h, Ui.modern());
			graphics.text(font, hint, left + PAD, y + PAD, GRAY, true);
			return;
		}
		background(graphics, x, y, WIDTH, height, Ui.modern());

		int lineY = y + PAD;
		if (main.isPresent()) {
			lineY = quest(graphics, font, main.get(), x, lineY, YELLOW, WHITE, true);
		} else {
			lineY -= 4; // the side quest adds its own gap on top
		}
		if (!missing.isEmpty()) {
			String needs = "Not in your inventory: " + missing.get(0).label() + (missing.size() > 1 ? " (+" + (missing.size() - 1) + ")" : "");
			graphics.text(font, Text.fit(font, needs, WIDTH - TEXT_X - PAD), x + TEXT_X, lineY + 2, NEEDS, true);
			lineY += 11;
		}
		if (missingItem.isPresent()) {
			QuestChecklist.Entry item = missingItem.get();
			String text = "Still missing: " + item.name().getString() + (item.need() > 1 ? " " + item.have() + "/" + item.need() : "");
			graphics.text(font, Text.fit(font, text, WIDTH - TEXT_X - PAD), x + TEXT_X, lineY + 2, GRAY, true);
			lineY += 11;
		}
		if (direction.isPresent()) {
			graphics.text(font, Text.fit(font, "Nearest: " + direction.get(), WIDTH - TEXT_X - PAD), x + TEXT_X, lineY + 2, YELLOW, true);
			lineY += 11;
		}
		if (side.isPresent()) {
			lineY = quest(graphics, font, side.get(), x, lineY + 4, GRAY, GRAY, false);
		}

		graphics.text(font, hint, x + WIDTH - PAD - font.width(hint), y + height - PAD - 9, GRAY, true);
	}

	/**
	 * Where the tracker should be: below the lowest toast row in use, or at its normal spot.
	 * Toasts (advancements, recipes, quests) stack from the top right, the same corner as the tracker.
	 */
	private static int targetTop(Minecraft minecraft) {
		BitSet slots = ((ToastManagerAccessor) minecraft.gui.toastManager()).storyquest$getOccupiedSlots();
		// length() = index of the highest used row + 1, so a gap in the middle still counts.
		return Math.max(TOP, slots.length() * TOAST_ROW + MARGIN);
	}

	/** Moves smoothly towards the target instead of jumping, independent of the frame rate. */
	private float slideTowards(int target) {
		long now = System.nanoTime();
		float millis = Math.min((now - lastFrameNanos) / 1_000_000f, 100f);
		lastFrameNanos = now;
		shownTop += (target - shownTop) * Math.min(1f, millis * SLIDE_SPEED);
		if (Math.abs(target - shownTop) < 0.5f) {
			shownTop = target;
		}
		return shownTop;
	}

	/**
	 * The semi-transparent background, square (vanilla style) or with rounded corners (modern style).
	 */
	private static void background(GuiGraphicsExtractor graphics, int x, int y, int w, int h, boolean rounded) {
		if (!rounded) {
			graphics.fill(x, y, x + w, y + h, BACKGROUND);
			return;
		}
		Ui.roundedFill(graphics, x, y, w, h, Ui.BOX_RADIUS, BACKGROUND);
	}

	/**
	 * Direction to the place a "find this" quest asks for, when the locator setting is on. Asks the
	 * server once per place; after that the direction updates from the saved position as you move.
	 */
	private static Optional<String> direction(Quest quest) {
		if (!ClientConfig.locator()) {
			return Optional.empty();
		}
		Optional<String> key = QuestLinks.locatableKey(quest);
		if (key.isEmpty()) {
			return Optional.empty();
		}
		Optional<ClientDiscoveries.Location> known = ClientDiscoveries.location(key.get());
		if (known.isEmpty() || known.get().retryLater()) {
			ClientDiscoveries.locate(key.get()); // sends once; does nothing while a search is running
			return Optional.empty();
		}
		return ClientDiscoveries.directionTo(key.get());
	}

	/** Draws one quest block and returns the y below it. */
	private static int quest(GuiGraphicsExtractor graphics, Font font, Quest quest, int x, int y,
			int titleColor, int lineColor, boolean bar) {
		graphics.item(new ItemStack(quest.icon()), x + PAD, y + 1);

		String title = quest.isMain() ? quest.title() : "Side: " + quest.title();
		int textWidth = WIDTH - TEXT_X - PAD;
		graphics.text(font, Text.fit(font, title, textWidth), x + TEXT_X, y, titleColor, true);

		Optional<GoalChecker.Status> status = ClientQuests.status(quest.id());
		// Yes/no goals (find a structure, sleep) have no useful number, so only counts show "2 / 3".
		String numbers = status.filter(s -> s.target() > 1).map(s -> s.current() + " / " + s.target()).orElse("");
		int numbersWidth = numbers.isEmpty() ? 0 : font.width(numbers) + 6;

		int lineY = y + 11;
		graphics.text(font, Text.fit(font, quest.summary(), textWidth - numbersWidth), x + TEXT_X, lineY, lineColor, true);
		if (!numbers.isEmpty()) {
			graphics.text(font, numbers, x + WIDTH - PAD - font.width(numbers), lineY, lineColor, true);
		}

		if (bar && status.isPresent() && status.get().target() > 1) {
			int barY = lineY + 10;
			int left = x + TEXT_X;
			int right = x + WIDTH - PAD;
			int filled = left + (right - left) * status.get().current() / status.get().target();
			graphics.fill(left, barY, right, barY + 2, BAR_TRACK);
			graphics.fill(left, barY, filled, barY + 2, BAR_FILL);
		}
		return lineY + 9 + (bar ? 4 : 0);
	}
}
