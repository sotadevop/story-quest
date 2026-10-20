package io.github.sotadevop.storyquest.network;

import com.mojang.serialization.Codec;
import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import io.github.sotadevop.storyquest.quest.Questline;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Server -> client: all questlines. The client needs them because on a real server, the quest
 * files only exist on the server (they can come from the server's data packs).
 *
 * <p>Uses the same codec as the JSON files, so there is only one definition of the format.
 */
public record QuestBookPayload(Map<Identifier, Questline> lines) implements CustomPacketPayload {

	public static final Type<QuestBookPayload> TYPE =
		new Type<>(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "quest_book"));

	public static final StreamCodec<RegistryFriendlyByteBuf, QuestBookPayload> CODEC = ByteBufCodecs
		.fromCodecWithRegistries(Codec.unboundedMap(Identifier.CODEC, Questline.CODEC))
		.map(QuestBookPayload::new, QuestBookPayload::lines);

	/** The text of 147 quests is around 100 KB; "large" lets Fabric split it if it ever outgrows one packet. */
	private static final int MAX_SIZE = 8 * 1024 * 1024;

	@Override
	public Type<QuestBookPayload> type() {
		return TYPE;
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().registerLarge(TYPE, CODEC, MAX_SIZE);

		// Fires for each player when they join and after every /reload, right when the client needs it.
		ServerLifecycleEvents.SYNC_DATA_PACK_CONTENTS.register((player, joined) -> send(player));
	}

	private static void send(ServerPlayer player) {
		// Players without the mod (vanilla clients) can't receive it; skip them instead of disconnecting them.
		if (ServerPlayNetworking.canSend(player, TYPE)) {
			QuestBook book = player.level().getServer().getOrThrow(QuestLoader.BOOK);
			ServerPlayNetworking.send(player, new QuestBookPayload(book.asMap()));
		}
	}
}
