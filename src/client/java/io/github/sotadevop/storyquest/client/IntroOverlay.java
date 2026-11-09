package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.intro.StoryIntro;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.CameraType;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * The client side of the story start (about 15 seconds). The time only runs while the world is
 * on screen (not during the loading screen), and at the end the client tells the server to wake
 * the player, so both always agree.
 * <ol>
 * <li>black screen with three dots appearing one after another (5 s),</li>
 * <li>a camera flight: it fades in on the camp from about 11 blocks away and slowly glides to you
 * lying in the straw bed (7 s), from a side with a clear view (see IntroCameraMixin),</li>
 * <li>first person, the normal sleeping view that slowly darkens (5 s),</li>
 * </ol>
 * then a short hint which key opens the quest journal. Vanilla's "Leave Bed" screen doesn't open
 * meanwhile (see InBedScreenMixin).
 */
public final class IntroOverlay implements HudElement {
	private static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro");
	private static final int BLACK_END = 100;
	private static final int FADE = 30;
	private static final int FLIGHT_TICKS = 140;
	private static final int THIRD_PERSON_END = BLACK_END + FLIGHT_TICKS;
	private static final double FLIGHT_NANOS = FLIGHT_TICKS * 50_000_000.0;

	/** Where the camera is and where it looks during the flight. */
	public record Shot(Vec3 position, float yRot, float xRot) {
	}

	private static Vec3 flightStart;
	private static Vec3 flightEnd;
	private static Vec3 flightTarget;
	private static long flightStartNanos;
	private static final int DOT_TICKS = 20;
	private static final int SLEEP_END = THIRD_PERSON_END + 100;

	/** Ticks since the intro started; -1 when no intro runs. */
	private static int tick = -1;
	private static CameraType cameraBefore = CameraType.FIRST_PERSON;
	/** The player's brightness setting, raised to the maximum during the flight and restored after. */
	private static Double gammaBefore;

	private IntroOverlay() {
	}

	public static void register() {
		HudElementRegistry.addLast(ID, new IntroOverlay());
		// The cutscene shows no HUD, and vanilla's sleep fade (the screen darkening in bed) waits
		// until the first-person part, so the camera flight isn't dark.
		for (Identifier element : new Identifier[] {VanillaHudElements.SLEEP, VanillaHudElements.HOTBAR,
				VanillaHudElements.CROSSHAIR, VanillaHudElements.HEALTH_BAR, VanillaHudElements.FOOD_BAR,
				VanillaHudElements.ARMOR_BAR, VanillaHudElements.AIR_BAR, VanillaHudElements.EXPERIENCE_LEVEL,
				VanillaHudElements.INFO_BAR, VanillaHudElements.MOB_EFFECTS, VanillaHudElements.HELD_ITEM_TOOLTIP}) {
			HudElementRegistry.replaceElement(element, original -> (graphics, deltaTracker) -> {
				if (!cutscene()) {
					original.extractRenderState(graphics, deltaTracker);
				}
			});
		}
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
				gammaBefore = mc.options.gamma().get();
				mc.options.gamma().set(1.0);
				startFlight(mc);
				mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
				StoryQuest.LOGGER.info("Story intro (client): third person, sleeping {}", mc.player.isSleeping());
			}
			if (tick == THIRD_PERSON_END) {
				flightTarget = null;
				restoreGamma(mc);
				mc.options.setCameraType(CameraType.FIRST_PERSON);
			}
			if (tick == SLEEP_END) {
				StoryQuest.LOGGER.info("Story intro (client): finished, asking the server to wake up");
				ClientPlayNetworking.send(new StoryIntro.Finished());
			}
		});
	}

	/**
	 * Picks where the flight starts: about 11 blocks away and 5 up, from the first side with a clear
	 * view of the bed (the tent's walls are in the way on some sides); straight above if none is.
	 */
	private static void startFlight(Minecraft mc) {
		flightTarget = mc.player.position().add(0, 0.35, 0);
		flightStart = flightTarget.add(0.1, 9, 0);
		for (int i = 0; i < 16; i++) {
			double angle = i * Math.PI / 8;
			Vec3 candidate = flightTarget.add(Math.cos(angle) * 10, 5, Math.sin(angle) * 10);
			HitResult hit = mc.level.clip(new ClipContext(flightTarget, candidate, ClipContext.Block.COLLIDER,
				ClipContext.Fluid.NONE, mc.player));
			if (hit.getType() == HitResult.Type.MISS) {
				flightStart = candidate;
				break;
			}
		}
		flightEnd = flightTarget.add(flightStart.subtract(flightTarget).normalize().scale(1.4));
		flightStartNanos = System.nanoTime();
	}

	/** The camera for this frame during the flight, or null when the game's own camera is used. */
	public static Shot shot() {
		Vec3 target = flightTarget;
		if (target == null || tick < 0) {
			return null;
		}
		double t = Math.min(1, (System.nanoTime() - flightStartNanos) / FLIGHT_NANOS);
		double eased = t * t * (3 - 2 * t);
		Vec3 position = flightStart.lerp(flightEnd, eased);
		Vec3 d = target.subtract(position);
		float yRot = (float) (Math.toDegrees(Math.atan2(d.z, d.x)) - 90);
		float xRot = (float) -Math.toDegrees(Math.atan2(d.y, Math.sqrt(d.x * d.x + d.z * d.z)));
		return new Shot(position, yRot, xRot);
	}

	private static void restoreGamma(Minecraft mc) {
		if (gammaBefore != null) {
			mc.options.gamma().set(gammaBefore);
			gammaBefore = null;
		}
	}

	/** The black screen and the camera flight: no HUD and no sleep fade. */
	static boolean cutscene() {
		return tick >= 0 && tick < THIRD_PERSON_END;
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
		flightTarget = null;
		restoreGamma(mc);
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
