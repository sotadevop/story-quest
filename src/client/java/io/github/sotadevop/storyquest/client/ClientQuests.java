package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.progress.GoalChecker;
import io.github.sotadevop.storyquest.progress.LiveStatus;
import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.progress.Tracking;
import io.github.sotadevop.storyquest.progress.Unlocks;
import io.github.sotadevop.storyquest.quest.Quest;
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
 * <p>The book arrives as a network message and is kept here until disconnect. Progress, live
 * numbers and tracking are Fabric attachments on the local player, so they are read from the
 * player directly and are always as up to date as the last sync.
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

	public static Tracking tracking() {
		LocalPlayer player = Minecraft.getInstance().player;
		return player == null ? Tracking.NONE : player.getAttachedOrElse(Tracking.ATTACHMENT, Tracking.NONE);
	}

	public static Optional<GoalChecker.Status> status(String questId) {
		LocalPlayer player = Minecraft.getInstance().player;
		return player == null
			? Optional.empty()
			: player.getAttachedOrElse(LiveStatus.ATTACHMENT, LiveStatus.EMPTY).of(questId);
	}

	/** Unlocked and not done yet. */
	public static boolean isAvailable(Quest quest) {
		return book.lineFor(quest.id()).map(line -> Unlocks.isAvailable(line, quest, progress())).orElse(false);
	}

	/**
	 * The main quest the HUD shows: the pinned one while it is still open, otherwise the first open
	 * main quest in journal order (so a new player is always guided to the next step).
	 */
	public static Optional<Quest> shownMain() {
		Optional<Quest> pinned = tracking().main().flatMap(book::quest).filter(ClientQuests::isAvailable);
		return pinned;
	}

	/** The first open main quest, pinned or not. The journal opens on it when nothing is tracked. */
	public static Optional<Quest> nextMain() {
		return Unlocks.available(book, progress()).stream().filter(Quest::isMain).findFirst();
	}

	/**
	 * True until the player tracks a quest for the first time in this world: nothing pinned and
	 * nothing finished yet. The journal then points at the Track button and closes after it.
	 */
	public static boolean firstTrack() {
		return tracking().main().isEmpty() && tracking().side().isEmpty() && progress().completed().isEmpty();
	}

	/**
	 * The side quest the HUD shows: the pinned one while open, otherwise an open side quest that is
	 * recommended before the shown main quest. Empty if neither exists.
	 */
	public static Optional<Quest> shownSide(Optional<Quest> main) {
		Optional<Quest> pinned = tracking().side().flatMap(book::quest).filter(ClientQuests::isAvailable);
		if (pinned.isPresent() || main.isEmpty()) {
			return pinned;
		}
		// Only next to a main quest the player tracks, so nothing shows before the first Track.
		String mainId = main.get().id();
		return Unlocks.available(book, progress()).stream()
			.filter(q -> !q.isMain() && q.recommendedBefore().filter(mainId::equals).isPresent())
			.findFirst();
	}

	/** Builds a book on the client; the server already checked it, so problems are only logged. */
	static QuestBook rebuild(Map<Identifier, Questline> lines) {
		List<String> problems = new ArrayList<>();
		QuestBook built = QuestBook.build(lines, problems);
		problems.forEach(StoryQuest.LOGGER::warn);
		return built;
	}
}
