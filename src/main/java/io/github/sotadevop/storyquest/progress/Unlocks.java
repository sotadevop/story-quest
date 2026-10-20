package io.github.sotadevop.storyquest.progress;

import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.util.ArrayList;
import java.util.List;

/** Which questlines and quests a player can currently see and work on. */
public final class Unlocks {

	private Unlocks() {
	}

	public static boolean isLineUnlocked(QuestBook.Line line, QuestProgress progress) {
		return line.data().requires().stream().allMatch(progress::isDone);
	}

	/** Unlocked and not done yet: the quests whose goals get checked. */
	public static boolean isAvailable(QuestBook.Line line, Quest quest, QuestProgress progress) {
		return !progress.isDone(quest.id())
			&& isLineUnlocked(line, progress)
			&& quest.requires().stream().allMatch(progress::isDone);
	}

	public static List<Quest> available(QuestBook book, QuestProgress progress) {
		List<Quest> result = new ArrayList<>();
		for (QuestBook.Line line : book.lines()) {
			if (!isLineUnlocked(line, progress)) {
				continue;
			}
			for (Quest quest : line.data().quests()) {
				if (isAvailable(line, quest, progress)) {
					result.add(quest);
				}
			}
		}
		return result;
	}
}
