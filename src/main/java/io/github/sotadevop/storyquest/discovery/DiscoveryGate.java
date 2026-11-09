package io.github.sotadevop.storyquest.discovery;

import io.github.sotadevop.storyquest.StoryQuest;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Holds discoveries back while a player is still loading in. Right after joining the server
 * already sees the biome, mobs and trees around you, while you still look at the loading screen
 * or the intro's black screen. So nothing is discovered until the client says the world is on
 * screen (or the intro is over), plus a short grace period to look around.
 */
public final class DiscoveryGate {
	/** Ticks after the client is ready before discoveries start (3 seconds). */
	private static final int GRACE_TICKS = 60;
	/** If the client never answers (no StoryQuest on it, or something went wrong): 30 seconds. */
	private static final int TIMEOUT_TICKS = 600;

	/** Client to server: the world is on screen. afterIntro is true when it's the end of the intro. */
	public record Ready(boolean afterIntro) implements CustomPacketPayload {
		public static final Type<Ready> TYPE = new Type<>(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "ready"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Ready> CODEC =
			ByteBufCodecs.BOOL.<RegistryFriendlyByteBuf>cast().map(Ready::new, Ready::afterIntro);

		@Override
		public Type<Ready> type() {
			return TYPE;
		}
	}

	private record State(int joinedAt, boolean intro, int readyAt) {
	}

	// Server thread only; the integrated server and a dedicated one both have one of these.
	private static final Map<UUID, State> STATES = new HashMap<>();

	private DiscoveryGate() {
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(Ready.TYPE, Ready.CODEC);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
			STATES.put(handler.getPlayer().getUUID(), new State(server.getTickCount(), false, -1)));
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> STATES.remove(handler.getPlayer().getUUID()));
		ServerPlayNetworking.registerGlobalReceiver(Ready.TYPE, (payload, context) -> {
			ServerPlayer player = context.player();
			State state = STATES.get(player.getUUID());
			// During the intro only its end counts, not the first frame of the black screen.
			if (state == null || state.readyAt() >= 0 || (state.intro() && !payload.afterIntro())) {
				return;
			}
			STATES.put(player.getUUID(), new State(state.joinedAt(), state.intro(),
				player.level().getServer().getTickCount() + GRACE_TICKS));
		});
	}

	/** Called by the intro when it starts for this player: wait for its end. */
	public static void introStarted(ServerPlayer player) {
		STATES.computeIfPresent(player.getUUID(), (id, s) -> new State(s.joinedAt(), true, s.readyAt()));
	}

	/** Whether this player may discover things now. */
	public static boolean open(ServerPlayer player) {
		State state = STATES.get(player.getUUID());
		if (state == null) {
			return true;
		}
		int now = player.level().getServer().getTickCount();
		boolean open = state.readyAt() >= 0 ? now >= state.readyAt() : now - state.joinedAt() >= TIMEOUT_TICKS;
		if (open) {
			STATES.remove(player.getUUID()); // checked every second for every player, so keep it small
		}
		return open;
	}
}
