package io.github.sotadevop.storyquest.network;

import io.github.sotadevop.storyquest.StoryQuest;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;

/** Server -> client: a quest was just completed, so the client shows the toast. */
public record QuestCompletedPayload(String questId) implements CustomPacketPayload {

	public static final Type<QuestCompletedPayload> TYPE =
		new Type<>(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "quest_completed"));

	public static final StreamCodec<ByteBuf, QuestCompletedPayload> CODEC =
		ByteBufCodecs.stringUtf8(64).map(QuestCompletedPayload::new, QuestCompletedPayload::questId);

	@Override
	public Type<QuestCompletedPayload> type() {
		return TYPE;
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(TYPE, CODEC);
	}
}
