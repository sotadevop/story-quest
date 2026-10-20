package io.github.sotadevop.storyquest.progress;

import com.mojang.serialization.Codec;
import io.github.sotadevop.storyquest.StoryQuest;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;

/**
 * One player's quest progress: the ids of all completed quests. Immutable; changes create a new
 * instance, which is the safe way to use Fabric attachments (they are shared by reference).
 *
 * <p>Ids of quests that no longer exist are kept on purpose: if a quest is removed and added back
 * later (or a data pack is disabled for a while), the progress is still there.
 */
public record QuestProgress(Set<String> completed) {

	public static final QuestProgress EMPTY = new QuestProgress(Set.of());

	/** Saved as a plain list of quest ids, in completion order. */
	public static final Codec<QuestProgress> CODEC = Codec.STRING.listOf().xmap(
		ids -> new QuestProgress(new LinkedHashSet<>(ids)),
		progress -> List.copyOf(progress.completed));

	/**
	 * Stored on the player and saved with the player's data, so progress is per player in
	 * multiplayer. copyOnDeath keeps it when the player dies and respawns.
	 */
	public static final AttachmentType<QuestProgress> ATTACHMENT = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "progress"),
		builder -> builder
			.persistent(CODEC)
			.copyOnDeath()
			.initializer(() -> EMPTY));

	public QuestProgress {
		completed = Collections.unmodifiableSet(new LinkedHashSet<>(completed));
	}

	public boolean isDone(String questId) {
		return completed.contains(questId);
	}

	public QuestProgress withCompleted(String questId) {
		if (completed.contains(questId)) {
			return this;
		}
		Set<String> next = new LinkedHashSet<>(completed);
		next.add(questId);
		return new QuestProgress(next);
	}

	/** Makes sure the class is loaded, which registers the attachment type. */
	public static void register() {
	}
}
