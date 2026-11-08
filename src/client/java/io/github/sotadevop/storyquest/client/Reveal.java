package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;

/**
 * The journal uncovers itself step by step, so a new player isn't faced with everything at once:
 * <ul>
 * <li>Until "Survive the First Night" only "Getting Started" is shown; the other lines and the
 * Discoveries and Guide tabs appear after it.</li>
 * <li>A quest that builds on another one stays hidden until that one is done. The direct next quest
 * shows as "???", anything further down is not shown at all and can't be searched.</li>
 * <li>"Show all quests" in the settings turns this off.</li>
 * </ul>
 * Only what the journal shows changes; quests unlock and complete exactly as before.
 */
final class Reveal {
	enum State { VISIBLE, MYSTERY, HIDDEN }

	static final String FIRST_NIGHT = "c1_sleep";
	static final String FIRST_LINE = "start";

	private Reveal() {
	}

	static boolean showAll() {
		return ClientConfig.showAllQuests();
	}

	/** Day one is over: the other lines and the Discoveries and Guide tabs are shown. */
	static boolean dayOneDone(QuestProgress progress) {
		return showAll() || progress.isDone(FIRST_NIGHT);
	}

	static boolean lineShown(QuestBook.Line line, QuestProgress progress) {
		return dayOneDone(progress) || line.id().getPath().equals(FIRST_LINE);
	}

	static State state(QuestBook book, Quest quest, QuestProgress progress) {
		if (showAll() || progress.isDone(quest.id()) || quest.requires().isEmpty()
				|| quest.requires().stream().allMatch(progress::isDone)) {
			return State.VISIBLE;
		}
		boolean before = quest.requires().stream()
			.allMatch(r -> book.quest(r).map(q -> state(book, q, progress) == State.VISIBLE).orElse(true));
		return before ? State.MYSTERY : State.HIDDEN;
	}

	/** "3 / 12", or "3 / ?" while the line still has quests you can't see. */
	static String counter(QuestBook book, QuestBook.Line line, QuestProgress progress) {
		long done = line.data().quests().stream().filter(q -> progress.isDone(q.id())).count();
		boolean hiddenLeft = line.data().quests().stream().anyMatch(q -> state(book, q, progress) != State.VISIBLE);
		return done + " / " + (hiddenLeft ? "?" : String.valueOf(line.data().quests().size()));
	}
}
