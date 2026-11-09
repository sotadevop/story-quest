package io.github.sotadevop.storyquest.intro;

import com.mojang.serialization.Codec;
import io.github.sotadevop.storyquest.ServerConfig;
import io.github.sotadevop.storyquest.StoryQuest;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * The story start in a new Survival/Hardcore/Adventure single player world: the client shows a
 * black screen with three dots and slowly fades in on the normal spawn (see IntroOverlay). Nothing
 * is placed or changed in the world. Runs once per world; can be switched off in
 * storyquest-server.json.
 */
public final class StoryIntro {
	private static final int NEW_WORLD_TICKS = 1200;

	public static final AttachmentType<Boolean> DONE = AttachmentRegistry.<Boolean>builder()
		.persistent(Codec.BOOL)
		.initializer(() -> false)
		.buildAndRegister(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro_done"));

	/** Server to client: play the intro. */
	public record Start() implements CustomPacketPayload {
		public static final Type<Start> TYPE = new Type<>(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro_start"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Start> CODEC = StreamCodec.unit(new Start());

		@Override
		public Type<Start> type() {
			return TYPE;
		}
	}

	private StoryIntro() {
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Start.TYPE, Start.CODEC);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> start(handler.player)));
	}

	private static void start(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		ServerLevel overworld = server.overworld();
		if (!ServerConfig.storyIntro() || overworld.getAttachedOrCreate(DONE)) {
			return;
		}
		if (!server.isSingleplayer() || overworld.getGameTime() > NEW_WORLD_TICKS || !ServerPlayNetworking.canSend(player, Start.TYPE)) {
			return;
		}
		overworld.setAttached(DONE, true);
		// Only for survival-style worlds (Survival, Hardcore, Adventure), not Creative or Spectator.
		// The game test sets storyquest.introTest to run it in its creative test world.
		if ((player.isCreative() || player.isSpectator()) && !Boolean.getBoolean("storyquest.introTest")) {
			return;
		}
		StoryQuest.LOGGER.info("Story intro: playing");
		io.github.sotadevop.storyquest.discovery.DiscoveryGate.introStarted(player);
		ServerPlayNetworking.send(player, new Start());
	}
}
