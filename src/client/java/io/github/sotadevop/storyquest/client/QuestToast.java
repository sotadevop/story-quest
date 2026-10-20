package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.quest.Quest;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

/**
 * "Quest complete!" popup in the top right. Uses the vanilla advancement toast background, so it
 * looks like part of the game and follows resource packs that retexture toasts.
 */
final class QuestToast implements Toast {

	private static final Identifier BACKGROUND = Identifier.fromNamespaceAndPath("minecraft", "toast/advancement");
	private static final long DISPLAY_MILLIS = 5000;
	// Same colors vanilla uses for normal and challenge advancements.
	private static final int HEADER_COLOR = 0xFFFFFF00;
	private static final int MILESTONE_COLOR = 0xFFFF88FF;
	private static final int TITLE_COLOR = 0xFFFFFFFF;

	private final Quest quest;
	private final ItemStack icon;
	private Toast.Visibility visibility = Toast.Visibility.SHOW;

	QuestToast(Quest quest) {
		this.quest = quest;
		this.icon = new ItemStack(quest.icon());
	}

	@Override
	public Toast.Visibility getWantedVisibility() {
		return visibility;
	}

	@Override
	public void update(ToastManager manager, long visibleMillis) {
		// The multiplier is the vanilla "Notification Time" accessibility setting.
		if (visibleMillis >= DISPLAY_MILLIS * manager.getNotificationDisplayTimeMultiplier()) {
			visibility = Toast.Visibility.HIDE;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long visibleMillis) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND, 0, 0, width(), height());
		graphics.text(font, quest.milestone() ? "Milestone reached!" : "Quest complete!", 30, 7,
			quest.milestone() ? MILESTONE_COLOR : HEADER_COLOR, false);
		graphics.text(font, Text.fit(font, quest.title(), width() - 34), 30, 18, TITLE_COLOR, false);
		graphics.fakeItem(icon, 8, 8);
	}
}
