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
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvents;

/**
 * The client side of the story start: a nightmare on a black screen (a few lines and a heartbeat),
 * then a short look at yourself lying in the straw bed from the front, then first person, and after
 * waking up a hint which key opens the journal. The HUD is hidden meanwhile.
 */
public final class IntroOverlay implements HudElement {
	private static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro");
	private static final int NIGHTMARE_END = 140;
	private static final int FADE = 30;
	private static final int THIRD_PERSON_END = 220;
	private static final String[] LINES = {
		"You run through the dark forest.",
		"Something is behind you. Closer.",
		"There is no way out..."
	};
	private static final int[] LINE_START = {10, 50, 90};

	/** Ticks since the intro started; -1 when no intro runs. */
	private static int tick = -1;
	private static CameraType cameraBefore = CameraType.FIRST_PERSON;
	private static boolean hideGuiBefore;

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
			if (tick < NIGHTMARE_END && tick % 20 == 0) {
				mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.WARDEN_HEARTBEAT, 1.0f, 0.6f));
			}
			if (tick == 30) {
				mc.getSoundManager().play(SimpleSoundInstance.forUI(SoundEvents.AMBIENT_CAVE.value(), 1.0f, 0.5f));
			}
			if (tick == NIGHTMARE_END) {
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
		hideGuiBefore = mc.options.hideGui;
		mc.options.hideGui = true;
		mc.options.setCameraType(CameraType.FIRST_PERSON);
		tick = 0;
	}

	private static void end() {
		Minecraft mc = Minecraft.getInstance();
		tick = -1;
		mc.options.hideGui = hideGuiBefore;
		mc.options.setCameraType(cameraBefore);
		if (mc.player != null) {
			Component key = KeyMappingHelper.getBoundKeyOf(JournalKey.KEY).getDisplayName();
			mc.player.displayClientMessage(Component.literal("You wake up. The camp is empty and the fire is cold. Press ")
				.append(key).append(Component.literal(" to open your quest journal.")), false);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
		if (tick < 0 || tick >= NIGHTMARE_END + FADE) {
			return;
		}
		Minecraft mc = Minecraft.getInstance();
		int w = graphics.guiWidth();
		int h = graphics.guiHeight();
		int alpha = tick < NIGHTMARE_END ? 255 : 255 - 255 * (tick - NIGHTMARE_END) / FADE;
		graphics.fill(0, 0, w, h, alpha << 24);
		if (tick >= NIGHTMARE_END) {
			return;
		}
		for (int i = 0; i < LINES.length; i++) {
			int age = tick - LINE_START[i];
			if (age < 0) {
				continue;
			}
			int textAlpha = Math.min(255, age * 8);
			if (textAlpha < 8) {
				continue;
			}
			int color = (textAlpha << 24) | 0xB0B0B0;
			graphics.centeredText(mc.font, LINES[i], w / 2, h / 2 - 20 + i * 14, color);
		}
	}
}
