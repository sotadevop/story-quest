package io.github.sotadevop.storyquest.client;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.toasts.Toast;
import net.minecraft.client.gui.components.toasts.ToastManager;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** "New discovery!" popup, in the same vanilla style as the quest toast. */
final class DiscoveryToast implements Toast {

	private static final Identifier BACKGROUND = Identifier.fromNamespaceAndPath("minecraft", "toast/advancement");
	private static final long DISPLAY_MILLIS = 4000;
	private static final int HEADER_COLOR = 0xFF55FFFF;
	private static final int TITLE_COLOR = 0xFFFFFFFF;

	private final Component name;
	private final ItemStack icon;
	private Toast.Visibility visibility = Toast.Visibility.SHOW;

	DiscoveryToast(Component name, Item icon) {
		this.name = name;
		this.icon = new ItemStack(icon);
	}

	@Override
	public Toast.Visibility getWantedVisibility() {
		return visibility;
	}

	@Override
	public void update(ToastManager manager, long visibleMillis) {
		if (visibleMillis >= DISPLAY_MILLIS * manager.getNotificationDisplayTimeMultiplier()) {
			visibility = Toast.Visibility.HIDE;
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, Font font, long visibleMillis) {
		graphics.blitSprite(RenderPipelines.GUI_TEXTURED, BACKGROUND, 0, 0, width(), height());
		graphics.text(font, "New discovery!", 30, 7, HEADER_COLOR, false);
		graphics.text(font, Text.fit(font, name.getString(), width() - 34), 30, 18, TITLE_COLOR, false);
		graphics.fakeItem(icon, 8, 8);
	}
}
