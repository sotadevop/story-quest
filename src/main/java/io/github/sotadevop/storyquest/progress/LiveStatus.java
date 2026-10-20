package io.github.sotadevop.storyquest.progress;

import io.github.sotadevop.storyquest.StoryQuest;
import io.netty.buffer.ByteBuf;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * Current progress of each unlocked quest, e.g. "c1_cobble" -> 2/3, for the HUD and journal.
 *
 * <p>Computed on the server because some goals can only be checked there (statistics,
 * structures, advancements). Not saved: it is recomputed every second anyway. Synced only to the
 * player it belongs to, and only when a number actually changes.
 */
public record LiveStatus(Map<String, GoalChecker.Status> quests) {

	public static final LiveStatus EMPTY = new LiveStatus(Map.of());

	private static final StreamCodec<ByteBuf, GoalChecker.Status> STATUS_CODEC = StreamCodec.composite(
		ByteBufCodecs.VAR_INT, GoalChecker.Status::current,
		ByteBufCodecs.VAR_INT, GoalChecker.Status::target,
		GoalChecker.Status::new);

	public static final StreamCodec<ByteBuf, LiveStatus> STREAM_CODEC = ByteBufCodecs
		.<ByteBuf, String, GoalChecker.Status, Map<String, GoalChecker.Status>>map(HashMap::new, ByteBufCodecs.STRING_UTF8, STATUS_CODEC)
		.map(LiveStatus::new, LiveStatus::quests);

	public static final AttachmentType<LiveStatus> ATTACHMENT = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "live_status"),
		builder -> builder
			.initializer(() -> EMPTY)
			.syncWith(STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	public LiveStatus {
		quests = Map.copyOf(quests);
	}

	public Optional<GoalChecker.Status> of(String questId) {
		return Optional.ofNullable(quests.get(questId));
	}

	/** Makes sure the class is loaded, which registers the attachment type. */
	public static void register() {
	}
}
