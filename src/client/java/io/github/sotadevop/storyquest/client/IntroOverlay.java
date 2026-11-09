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
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * The client side of the story start (about 15 seconds). The time only runs while the world is
 * on screen (not during the loading screen), and at the end the client tells the server to wake
 * the player, so both always agree.
 * <ol>
 * <li>black screen with three dots appearing one after another (5 s),</li>
 * <li>fading in on yourself lying in the straw bed, seen from the front (4 s),</li>
 * <li>first person, the normal sleeping view that slowly darkens (5 s),</li>
 * </ol>
 * then a short hint which key opens the quest journal. Vanilla's "Leave Bed" screen doesn't open
 * meanwhile (see InBedScreenMixin).
 */
public final class IntroOverlay implements HudElement {
	private static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro");
	private static final int BLACK_END = 100;
	private static final int FADE = 30;
	private static final int THIRD_PERSON_END = BLACK_END + 80;
	private static final int DOT_TICKS = 20;
	private static final int SLEEP_END = THIRD_PERSON_END + 100;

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
			// Only while the world is on screen: not during the loading screen or a menu.
			if (tick < 0 || mc.player == null || mc.gui.screen() != null) {
				return;
			}
			tick++;
			if (tick == BLACK_END) {
				mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
				StoryQuest.LOGGER.info("Story intro (client): third person, sleeping {}", mc.player.isSleeping());
			}
			if (tick == THIRD_PERSON_END) {
				mc.options.setCameraType(CameraType.FIRST_PERSON);
			}
			if (tick == SLEEP_END) {
				StoryQuest.LOGGER.info("Story intro (client): finished, asking the server to wake up");
				ClientPlayNetworking.send(new StoryIntro.Finished());
			}
		});
	}

	/** Whether the intro is playing (until the server wakes the player). */
	public static boolean running() {
		return tick >= 0;
	}

	private static void begin() {
		Minecraft mc = Minecraft.getInstance();
		cameraBefore = mc.options.getCameraType();
		mc.options.setCameraType(CameraType.FIRST_PERSON);
		tick = 0;
		StoryIntro.clientIntro = true;
		StoryQuest.LOGGER.info("Story intro (client): started");
	}

	private static void end() {
		Minecraft mc = Minecraft.getInstance();
		tick = -1;
		StoryIntro.clientIntro = false;
		if (mc.player != null) {
			mc.player.stopSleeping();
		}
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
