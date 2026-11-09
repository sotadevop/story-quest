package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.discovery.DiscoveryGate;
import io.github.sotadevop.storyquest.intro.StoryIntro;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The story start on the client: a black screen with three dots appearing one after another (5 s),
 * then a slow fade-in on the world at the normal spawn (3 s), then a hint which key opens the quest
 * journal. The HUD is hidden until the fade is over. Time only runs while the world is on screen.
 */
public final class IntroOverlay implements HudElement {
	private static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro");
	private static final int BLACK_END = 100;
	private static final int FADE = 60;
	private static final int DOT_TICKS = 20;

	/** Ticks since the intro started; -1 when no intro runs. */
	private static int tick = -1;
	/** Whether the server was told this connection's world is on screen. */
	private static boolean readySent;

	private IntroOverlay() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, new IntroOverlay());
		for (Identifier element : new Identifier[] {VanillaHudElements.HOTBAR, VanillaHudElements.CROSSHAIR,
				VanillaHudElements.HEALTH_BAR, VanillaHudElements.FOOD_BAR, VanillaHudElements.ARMOR_BAR,
				VanillaHudElements.AIR_BAR, VanillaHudElements.EXPERIENCE_LEVEL, VanillaHudElements.INFO_BAR,
				VanillaHudElements.MOB_EFFECTS, VanillaHudElements.HELD_ITEM_TOOLTIP}) {
			HudElementRegistry.replaceElement(element, original -> (graphics, deltaTracker) -> {
				if (!cutscene()) {
					original.extractRenderState(graphics, deltaTracker);
				}
			});
		}
		ClientPlayNetworking.registerGlobalReceiver(StoryIntro.Start.TYPE, (payload, context) -> {
			tick = 0;
			StoryQuest.LOGGER.info("Story intro (client): started");
		});
		ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> readySent = false);
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			// Only while the world is on screen: not during the loading screen or a menu.
			if (mc.player == null || mc.gui.screen() != null) {
				return;
			}
			if (!readySent) {
				// Tells the server the world is visible now, so discoveries can start (DiscoveryGate).
				// During the intro the server waits for the second message at its end instead.
				readySent = true;
				ready(false);
			}
			if (tick < 0) {
				return;
			}
			tick++;
			if (tick == BLACK_END + FADE) {
				tick = -1;
				Component key = KeyMappingHelper.getBoundKeyOf(JournalKey.KEY).getDisplayName();
				mc.player.sendSystemMessage(Component.literal("Press ").append(key)
					.append(Component.literal(" to open your quest journal.")));
				StoryQuest.LOGGER.info("Story intro (client): finished");
				ready(true);
			}
		});
	}

	private static void ready(boolean afterIntro) {
		if (ClientPlayNetworking.canSend(DiscoveryGate.Ready.TYPE)) {
			ClientPlayNetworking.send(new DiscoveryGate.Ready(afterIntro));
		}
	}

	/** The black screen and the fade-in: no HUD. */
	static boolean cutscene() {
		return tick >= 0;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (tick < 0) {
			return;
		}
		int w = graphics.guiWidth();
		int h = graphics.guiHeight();
		int alpha = tick < BLACK_END ? 255 : 255 - 255 * (tick - BLACK_END) / FADE;
		graphics.fill(0, 0, w, h, Math.max(0, alpha) << 24);
		if (tick < BLACK_END - 10) {
			// One more dot every second, then again from one: "." ".." "..."
			int dots = 1 + (tick / DOT_TICKS) % 3;
			graphics.centeredText(Minecraft.getInstance().font, ".".repeat(dots) + " ".repeat(3 - dots), w / 2, h / 2 - 4, 0xFFA0A0A0);
		}
	}
}
