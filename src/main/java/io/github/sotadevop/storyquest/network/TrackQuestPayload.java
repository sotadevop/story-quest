package io.github.sotadevop.storyquest.network;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.progress.QuestTracker;
import io.github.sotadevop.storyquest.progress.Tracking;
import io.github.sotadevop.storyquest.progress.Unlocks;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Client -> server: the Track button in the journal was pressed for a quest.
 * Pressing it on an already tracked quest unpins it again.
 *
 * <p>The server checks everything itself (quest exists, is unlocked) because a client could send
 * any id; trusting it would let a modified client pin hidden quests.
 */
public record TrackQuestPayload(String questId) implements CustomPacketPayload {

	public static final Type<TrackQuestPayload> TYPE =
		new Type<>(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "track_quest"));

	public static final StreamCodec<ByteBuf, TrackQuestPayload> CODEC =
		ByteBufCodecs.stringUtf8(64).map(TrackQuestPayload::new, TrackQuestPayload::questId);

	@Override
	public Type<TrackQuestPayload> type() {
		return TYPE;
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
		// Fabric runs this on the server thread, so changing the attachment here is safe.
		ServerPlayNetworking.registerGlobalReceiver(TYPE, (payload, context) -> toggle(context.player(), payload.questId()));
	}

	private static void toggle(ServerPlayer player, String questId) {
		QuestBook book = player.level().getServer().getOrThrow(QuestLoader.BOOK);
		Optional<Quest> quest = book.quest(questId);
		Optional<QuestBook.Line> line = book.lineFor(questId);
		if (quest.isEmpty() || line.isEmpty()
				|| !Unlocks.isAvailable(line.get(), quest.get(), QuestTracker.progressOf(player))) {
			return;
		}

		Tracking current = player.getAttachedOrElse(Tracking.ATTACHMENT, Tracking.NONE);
		Optional<String> pick = current.isTracked(questId) ? Optional.empty() : Optional.of(questId);
		Tracking next = quest.get().isMain()
			? new Tracking(pick, current.side())
			: new Tracking(current.main(), pick);
		player.setAttached(Tracking.ATTACHMENT, next);
	}
}
