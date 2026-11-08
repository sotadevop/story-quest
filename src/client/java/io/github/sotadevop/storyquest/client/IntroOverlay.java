package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.intro.StoryIntro;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

/**
 * The client side of the story start, kept simple: while you lie in the camp's straw bed the camera
 * looks at you from the front for 3 seconds, then switches to first person; after waking up a short
 * hint says which key opens the quest journal.
 */
public final class IntroOverlay {
	private static final int THIRD_PERSON_TICKS = 60;

	/** Ticks since the intro started; -1 when no intro runs. */
	private static int tick = -1;
	private static CameraType cameraBefore = CameraType.FIRST_PERSON;

	private IntroOverlay() {
	}

	public static void register() {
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
			if (tick == THIRD_PERSON_TICKS) {
				mc.options.setCameraType(CameraType.FIRST_PERSON);
			}
		});
	}

	private static void begin() {
		Minecraft mc = Minecraft.getInstance();
		cameraBefore = mc.options.getCameraType();
		mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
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
}
