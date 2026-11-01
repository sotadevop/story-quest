package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import net.minecraft.resources.Identifier;

/**
 * Where each quest of a line sits, for the indented list and the map view. Worked out from the
 * quests' requirements, so no positions are written by hand.
 *
 * <p>Only requirements inside the same line shape the layout. A quest with a requirement chain is
 * a row: the first quest on the left, each follow-up one column further right; a quest that
 * unlocks two follow-ups branches into a second row. Quests nothing depends on are packed into a
 * grid. Main quests come first, side quests below them. A quest that waits for many others (the
 * "defeat 50 monsters" finale) gets its own row at the end, without lines to all of them.
 */
final class QuestMap {

	/** Placement in map cells (column, row). */
	record Node(Quest quest, int column, int row) {
	}

	/** A line between two quests of the same line. */
	record Edge(Quest from, Quest to) {
	}

	record Layout(List<Node> nodes, List<Edge> edges, int columns, int rows, int sideRow) {
	}

	/** More requirements than this inside the line: placed as a finale, without lines. */
	private static final int FINALE_PARENTS = 3;

	// Keyed by line id: a Line record's own hash would walk all of its quests on every lookup.
	private static final Map<Identifier, Layout> LAYOUTS = new HashMap<>();
	private static final Map<Identifier, Map<String, Integer>> DEPTHS = new HashMap<>();
	private static QuestBook cachedBook;
	private static int cachedWidth;

	private QuestMap() {
	}

	private static void checkCache(int gridWidth) {
		QuestBook book = ClientQuests.book();
		if (book != cachedBook || gridWidth != cachedWidth) {
			LAYOUTS.clear();
			DEPTHS.clear();
			cachedBook = book;
			cachedWidth = gridWidth;
		}
	}

	/** Same-line requirements of a quest. */
	private static List<String> parents(QuestBook.Line line, Quest quest) {
		Set<String> ids = line.data().quests().stream().map(Quest::id).collect(Collectors.toSet());
		return quest.requires().stream().filter(ids::contains).toList();
	}

	/**
	 * How deep a quest sits in its line's requirement chains: 0 = needs nothing from this line.
	 * The indented list uses it.
	 */
	static int depth(QuestBook.Line line, Quest quest) {
		checkCache(cachedWidth);
		Map<String, Integer> depths = DEPTHS.computeIfAbsent(line.id(), id -> depths(line));
		return depths.getOrDefault(quest.id(), 0);
	}

	private static Map<String, Integer> depths(QuestBook.Line line) {
		Map<String, Quest> byId = new LinkedHashMap<>();
		line.data().quests().forEach(q -> byId.put(q.id(), q));
		Map<String, Integer> out = new HashMap<>();
		for (Quest quest : byId.values()) {
			depthOf(line, quest, byId, out, 0);
		}
		return out;
	}

	private static int depthOf(QuestBook.Line line, Quest quest, Map<String, Quest> byId, Map<String, Integer> out, int guard) {
		Integer known = out.get(quest.id());
		if (known != null) {
			return known;
		}
		List<String> parents = parents(line, quest);
		int depth = 0;
		if (parents.size() <= FINALE_PARENTS && guard < 64) {
			for (String p : parents) {
				depth = Math.max(depth, depthOf(line, byId.get(p), byId, out, guard + 1) + 1);
			}
		}
		out.put(quest.id(), depth);
		return depth;
	}

	/** The map layout of a line, for a map that is gridWidth cells wide before it has to scroll. */
	static Layout layout(QuestBook.Line line, int gridWidth) {
		checkCache(gridWidth);
		return LAYOUTS.computeIfAbsent(line.id(), id -> build(line, Math.max(1, gridWidth)));
	}

	private static Layout build(QuestBook.Line line, int gridWidth) {
		List<Quest> quests = line.data().quests();
		Map<String, Quest> byId = new LinkedHashMap<>();
		quests.forEach(q -> byId.put(q.id(), q));

		List<Node> nodes = new ArrayList<>();
		List<Edge> edges = new ArrayList<>();
		int[] next = {0};
		int columns = 1;

		List<Quest> mains = quests.stream().filter(Quest::isMain).toList();
		List<Quest> sides = quests.stream().filter(q -> !q.isMain()).toList();
		columns = Math.max(columns, section(line, mains, byId, gridWidth, nodes, edges, next));
		int sideRow = -1;
		if (!sides.isEmpty()) {
			next[0]++; // a free row between main and side quests
			sideRow = next[0];
			columns = Math.max(columns, section(line, sides, byId, gridWidth, nodes, edges, next));
		}
		// Lines from main quests to side quests that need them.
		Map<String, Node> placed = new HashMap<>();
		nodes.forEach(n -> placed.put(n.quest().id(), n));
		for (Quest side : sides) {
			List<String> parents = parents(line, side);
			if (parents.size() > FINALE_PARENTS) {
				continue;
			}
			for (String p : parents) {
				Quest parent = byId.get(p);
				if (parent.isMain()) {
					edges.add(new Edge(parent, side));
				}
			}
		}
		return new Layout(List.copyOf(nodes), List.copyOf(edges), columns, next[0], sideRow);
	}

	/** Lays out one section (main or side quests) from row next[0] on; returns its width in columns. */
	private static int section(QuestBook.Line line, List<Quest> section, Map<String, Quest> byId, int gridWidth,
			List<Node> nodes, List<Edge> edges, int[] next) {
		Set<String> inSection = section.stream().map(Quest::id).collect(Collectors.toSet());
		Map<String, List<Quest>> children = new LinkedHashMap<>();
		List<Quest> roots = new ArrayList<>();
		List<Quest> finales = new ArrayList<>();
		for (Quest quest : section) {
			List<String> parents = parents(line, quest).stream().filter(inSection::contains).toList();
			if (parents.size() > FINALE_PARENTS) {
				finales.add(quest);
			} else if (parents.isEmpty()) {
				roots.add(quest);
			} else {
				for (String p : parents) {
					children.computeIfAbsent(p, k -> new ArrayList<>()).add(quest);
					edges.add(new Edge(byId.get(p), quest));
				}
			}
		}

		Set<String> placed = new HashSet<>();
		int width = 1;
		int packColumn = 0;
		boolean packing = false;
		for (Quest root : roots) {
			if (children.containsKey(root.id())) {
				if (packing) {
					next[0]++;
					packing = false;
					packColumn = 0;
				}
				int used = chain(root, 0, next[0], children, placed, nodes);
				next[0] += used;
				width = Math.max(width, maxColumn(nodes) + 1);
			} else {
				if (packColumn >= gridWidth) {
					next[0]++;
					packColumn = 0;
				}
				nodes.add(new Node(root, packColumn, next[0]));
				placed.add(root.id());
				packColumn++;
				packing = true;
				width = Math.max(width, packColumn);
			}
		}
		if (packing) {
			next[0]++;
		}
		// Quests whose requirements were all finales or never placed (cycles) still show up.
		for (Quest quest : section) {
			if (!placed.contains(quest.id()) && !finales.contains(quest)) {
				nodes.add(new Node(quest, 0, next[0]++));
				placed.add(quest.id());
			}
		}
		for (Quest finale : finales) {
			nodes.add(new Node(finale, 0, next[0]++));
		}
		return width;
	}

	/** Places a quest and its follow-ups from (column, row); returns how many rows it used. */
	private static int chain(Quest quest, int column, int row, Map<String, List<Quest>> children, Set<String> placed,
			List<Node> nodes) {
		if (!placed.add(quest.id())) {
			return 0;
		}
		nodes.add(new Node(quest, column, row));
		int used = 0;
		for (Quest child : children.getOrDefault(quest.id(), List.of())) {
			used += chain(child, column + 1, row + used, children, placed, nodes);
		}
		return Math.max(1, used);
	}

	private static int maxColumn(List<Node> nodes) {
		return nodes.stream().mapToInt(Node::column).max().orElse(0);
	}
}
