package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.intro.StoryIntro;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.InBedChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The client side of the story start (about 15 seconds, the server wakes the player at the end):
 * <ol>
 * <li>black screen with three dots appearing one after another (5 s),</li>
 * <li>fading in on yourself lying in the straw bed, seen from the front (1.5 s fade, 4 s in total),</li>
 * <li>first person, the normal sleeping view, until you wake up,</li>
 * </ol>
 * then a short hint which key opens the quest journal. Vanilla's "Leave Bed" screen is kept closed
 * meanwhile, so the intro can't be cut short by accident.
 */
public final class IntroOverlay implements HudElement {
	private static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro");
	private static final int BLACK_END = 100;
	private static final int FADE = 30;
	private static final int THIRD_PERSON_END = BLACK_END + 80;
	private static final int DOT_TICKS = 20;

	/** Ticks since the intro started; -1 when no intro runs. */
	private static int tick = -1;
	private static CameraType cameraBefore = CameraType.FIRST_PERSON;

	private IntroOverlay() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, new IntroOverlay());
		ClientPlayNetworking.registerGlobalReceiver(StoryIntro.Stage.TYPE, (payload, context) -> {
			if (payload.stage() == 0) {
				begin();
			} else {
				end();
			}
		});
		ClientTickEvents.END_CLIENT_TICK.register(mc -> {
			if (tick < 0) {
				return;
			}
			tick++;
			if (mc.gui.screen() instanceof InBedChatScreen) {
				mc.gui.setScreen(null);
			}
			if (tick == BLACK_END) {
				mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
			}
			if (tick == THIRD_PERSON_END) {
				mc.options.setCameraType(CameraType.FIRST_PERSON);
			}
		});
	}

	private static void begin() {
		Minecraft mc = Minecraft.getInstance();
		cameraBefore = mc.options.getCameraType();
		mc.options.setCameraType(CameraType.FIRST_PERSON);
		tick = 0;
	}

	private static void end() {
		Minecraft mc = Minecraft.getInstance();
		tick = -1;
		mc.options.setCameraType(cameraBefore);
		if (mc.player != null) {
			Component key = KeyMappingHelper.getBoundKeyOf(JournalKey.KEY).getDisplayName();
			mc.player.sendSystemMessage(Component.literal("Press ").append(key)
				.append(Component.literal(" to open your quest journal.")));
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (tick < 0 || tick >= BLACK_END + FADE) {
			return;
		}
		int w = graphics.guiWidth();
		int h = graphics.guiHeight();
		int alpha = tick < BLACK_END ? 255 : 255 - 255 * (tick - BLACK_END) / FADE;
		graphics.fill(0, 0, w, h, alpha << 24);
		if (tick < BLACK_END - 10) {
			// One more dot every second, then again from one: "." ".." "..."
			int dots = 1 + (tick / DOT_TICKS) % 3;
			graphics.centeredText(Minecraft.getInstance().font, ".".repeat(dots) + " ".repeat(3 - dots), w / 2, h / 2 - 4, 0xFFA0A0A0);
		}
	}
}
