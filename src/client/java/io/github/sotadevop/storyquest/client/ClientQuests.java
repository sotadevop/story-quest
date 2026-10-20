package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.progress.GoalChecker;
import io.github.sotadevop.storyquest.progress.LiveStatus;
import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.quest.QuestBook;
import io.github.sotadevop.storyquest.quest.Questline;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.Identifier;

/**
 * Everything the client knows about quests, in one place for the HUD and the journal.
 *
 * <p>The book arrives as a network message and is kept here until disconnect. Progress and live
 * numbers are Fabric attachments on the local player, so they are read from the player directly
 * and are always as up to date as the last sync.
 */
public final class ClientQuests {

	private static QuestBook book = QuestBook.EMPTY;

	private ClientQuests() {
	}

	public static QuestBook book() {
		return book;
	}

	static void setBook(QuestBook newBook) {
		book = newBook;
	}

	static void clear() {
		book = QuestBook.EMPTY;
	}

	public static QuestProgress progress() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player == null ? QuestProgress.EMPTY : player.getAttachedOrElse(QuestProgress.ATTACHMENT, QuestProgress.EMPTY);
	}

	public static Optional<GoalChecker.Status> status(String questId) {
		LocalPlayer player = Minecraft.getInstance().player;
		return player == null
			? Optional.empty()
			: player.getAttachedOrElse(LiveStatus.ATTACHMENT, LiveStatus.EMPTY).of(questId);
	}

	/** Builds a book on the client; the server already checked it, so problems are only logged. */
	static QuestBook rebuild(Map<Identifier, Questline> lines) {
		List<String> problems = new ArrayList<>();
		QuestBook built = QuestBook.build(lines, problems);
		problems.forEach(StoryQuest.LOGGER::warn);
		return built;
	}
}
