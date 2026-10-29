package io.github.sotadevop.storyquest.quest;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * All loaded questlines, checked and indexed. Immutable: a reload builds a new book.
 *
 * <p>Broken references (a quest that requires an unknown id, for example) are reported and removed
 * instead of failing the whole load, so one typo in a data pack can't disable every quest.
 */
public final class QuestBook {

	public static final QuestBook EMPTY = new QuestBook(List.of(), Map.of(), Map.of());

	/** A questline together with its id. */
	public record Line(Identifier id, Questline data) {
	}

	private final List<Line> lines;
	private final Map<String, Quest> quests;
	private final Map<String, Identifier> lineOfQuest;

	private QuestBook(List<Line> lines, Map<String, Quest> quests, Map<String, Identifier> lineOfQuest) {
		this.lines = lines;
		this.quests = quests;
		this.lineOfQuest = lineOfQuest;
	}

	/** Lines in journal order. */
	public List<Line> lines() {
		return lines;
	}

	public Optional<Quest> quest(String id) {
		return Optional.ofNullable(quests.get(id));
	}

	public Optional<Identifier> lineOf(String questId) {
		return Optional.ofNullable(lineOfQuest.get(questId));
	}

	/** The line a quest belongs to, with its data. */
	public Optional<Line> lineFor(String questId) {
		Identifier id = lineOfQuest.get(questId);
		return lines.stream().filter(line -> line.id().equals(id)).findFirst();
	}

	public int questCount() {
		return quests.size();
	}

	/** The lines as id -> data, e.g. to send them to a client, which rebuilds the book from it. */
	public Map<Identifier, Questline> asMap() {
		Map<Identifier, Questline> map = new LinkedHashMap<>();
		for (Line line : lines) {
			map.put(line.id(), line.data());
		}
		return map;
	}

	/**
	 * Builds a book from the parsed files. Every problem found is added to {@code problems}.
	 */
	public static QuestBook build(Map<Identifier, Questline> files, List<String> problems) {
		// First pass: collect every quest id, so references can be checked regardless of file order.
		Map<String, Quest> all = new LinkedHashMap<>();
		Map<String, Identifier> lineOf = new LinkedHashMap<>();
		List<Map.Entry<Identifier, Questline>> sorted = new ArrayList<>(files.entrySet());
		sorted.sort(Comparator.<Map.Entry<Identifier, Questline>>comparingInt(e -> e.getValue().order())
			.thenComparing(e -> e.getKey().toString()));

		for (var entry : sorted) {
			for (Quest q : entry.getValue().quests()) {
				if (all.containsKey(q.id())) {
					problems.add("Quest id '" + q.id() + "' in " + entry.getKey()
						+ " is already used in " + lineOf.get(q.id()) + "; the second one is ignored");
					continue;
				}
				all.put(q.id(), q);
				lineOf.put(q.id(), entry.getKey());
			}
		}

		// Second pass: clean up references and build the final lines.
		Map<String, Quest> cleaned = new LinkedHashMap<>();
		List<Line> lines = new ArrayList<>();
		for (var entry : sorted) {
			Identifier lineId = entry.getKey();
			Questline line = entry.getValue();

			List<Quest> lineQuests = new ArrayList<>();
			for (Quest q : line.quests()) {
				if (!lineId.equals(lineOf.get(q.id())) || cleaned.containsKey(q.id())) {
					continue; // duplicate, already reported
				}
				Quest fixed = clean(q, lineId, all, lineOf, problems);
				cleaned.put(fixed.id(), fixed);
				lineQuests.add(fixed);
			}

			List<String> lineRequires = keepKnown(line.requires(), all, "Questline " + lineId, problems);
			lines.add(new Line(lineId, new Questline(line.title(), line.description(), line.group(),
				line.icon(), line.order(), lineRequires, List.copyOf(lineQuests))));
		}

		return new QuestBook(List.copyOf(lines), Map.copyOf(cleaned), Map.copyOf(lineOf));
	}

	private static Quest clean(Quest q, Identifier lineId, Map<String, Quest> all,
			Map<String, Identifier> lineOf, List<String> problems) {
		String where = "Quest '" + q.id() + "'";

		List<String> requires = new ArrayList<>();
		for (String r : keepKnown(q.requires(), all, where, problems)) {
			if (lineId.equals(lineOf.get(r))) {
				requires.add(r);
			} else {
				problems.add(where + " requires '" + r + "' from another questline; use the line's requires instead");
			}
		}

		Optional<String> recommended = q.recommendedBefore().filter(r -> {
			Quest target = all.get(r);
			if (q.isMain()) {
				problems.add(where + ": recommended_before only works on side quests");
				return false;
			}
			if (target == null || !target.isMain()) {
				problems.add(where + ": recommended_before must name a main quest, got '" + r + "'");
				return false;
			}
			return true;
		});

		return new Quest(q.id(), q.kind(), q.title(), q.icon(), q.summary(), q.text(), List.copyOf(requires),
			q.where(), q.warning(), recommended, q.milestone(), q.needs(), q.goal());
	}

	private static List<String> keepKnown(List<String> ids, Map<String, Quest> all, String where,
			List<String> problems) {
		List<String> known = new ArrayList<>();
		for (String id : ids) {
			if (all.containsKey(id)) {
				known.add(id);
			} else {
				problems.add(where + " requires unknown quest '" + id + "'; requirement ignored");
			}
		}
		return known;
	}
}
