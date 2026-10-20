package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.progress.GoalChecker;
import io.github.sotadevop.storyquest.quest.Quest;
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
	// Below the toasts (32 high) and both rows of status effect icons (good and bad effects).
	private static final int TOP = 56;
	private static final int PAD = 4;
	private static final int ICON = 16;
	private static final int TEXT_X = PAD + ICON + 4;

	private static final int BACKGROUND = 0x8C000000;
	private static final int YELLOW = 0xFFFFFF55;
	private static final int WHITE = 0xFFFFFFFF;
	private static final int GRAY = 0xFFC8C8C8;
	private static final int BAR_TRACK = 0x40FFFFFF;
	private static final int BAR_FILL = 0xFF6FD23A;

	private QuestHud() {
	}

	public static void register() {
		// After the status effect icons, so it is drawn on top of the right side of the screen.
		HudElementRegistry.attachElementAfter(VanillaHudElements.MOB_EFFECTS, ID, new QuestHud());
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		Minecraft minecraft = Minecraft.getInstance();
		Optional<Quest> main = ClientQuests.shownMain();
		if (minecraft.player == null || main.isEmpty()) {
			return; // nothing loaded yet, or every quest is done
		}
		Optional<Quest> side = ClientQuests.shownSide(main);
		Font font = minecraft.font;

		int mainHeight = PAD + 9 + 2 + 9 + 4;
		int sideHeight = side.isPresent() ? 4 + 9 + 2 + 9 : 0;
		int hintHeight = 4 + 9 + PAD;
		int height = mainHeight + sideHeight + hintHeight;

		int x = graphics.guiWidth() - WIDTH - MARGIN;
		int y = TOP;
		graphics.fill(x, y, x + WIDTH, y + height, BACKGROUND);

		int lineY = y + PAD;
		lineY = quest(graphics, font, main.get(), x, lineY, YELLOW, WHITE, true);
		if (side.isPresent()) {
			lineY = quest(graphics, font, side.get(), x, lineY + 4, GRAY, GRAY, false);
		}

		String hint = "[" + JournalKey.keyName().getString() + "] Journal";
		graphics.text(font, hint, x + WIDTH - PAD - font.width(hint), y + height - PAD - 9, GRAY, true);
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
