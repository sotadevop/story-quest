package io.github.sotadevop.storyquest.client;

import static io.github.sotadevop.storyquest.client.Ui.divider;
import static io.github.sotadevop.storyquest.client.Ui.selectedRow;
import static io.github.sotadevop.storyquest.client.Ui.sunken;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.sotadevop.storyquest.network.TrackQuestPayload;
import io.github.sotadevop.storyquest.progress.GoalChecker;
import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.progress.Unlocks;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

/**
 * The quest journal: questlines on the left, the quests of the selected line in the middle (as an
 * indented list or as a map), and the selected quest's details on the right. Each column scrolls
 * on its own; the map can also be dragged.
 *
 * <p>Everything is drawn directly with fills and text instead of vanilla widgets, so light and
 * dark mode and both styles can color every part.
 *
 * <p>Not a pause screen, like the inventory: live progress keeps updating while it is open.
 */
public final class QuestJournalScreen extends Screen {

	private static final int PAD = JournalTabs.PAD;
	private static final int HEADER = JournalTabs.HEADER;
	private static final int LINE_ROW = 24;
	private static final int QUEST_ROW = 13;
	private static final int SCROLL_STEP = 12;
	private static final int TRACK_BUTTON_HEIGHT = 20;
	// Shown above the Track button until the first quest is tracked; two lines fit the column.
	private static final String TRACK_HINT = "Track a quest to keep it on screen while you play.";
	private static final int HINT_HEIGHT = 22;
	private static final int SEARCH_HEIGHT = 16;
	private static final int BAR = ScrollBars.WIDTH;
	/** Indent per requirement step in the list. */
	private static final int INDENT = 7;
	/** Map cell: a 20 px slot plus the gap for connecting lines. */
	private static final int CELL = 27;
	private static final int SLOT = 20;
	/** A press that moves less than this is a click, more is dragging the map. */
	private static final int DRAG_THRESHOLD = 3;

	private static final int LINES = 0;
	private static final int QUESTS = 1;
	private static final int DETAIL = 2;

	/** A clickable rectangle, collected while drawing so clicks always match what is visible. */
	private record Hit(int x0, int y0, int x1, int y1, Runnable action) {
		boolean contains(double x, double y) {
			return x >= x0 && x < x1 && y >= y0 && y < y1;
		}
	}

	/** A column's visible area. */
	private record Area(int x0, int y0, int x1, int y1) {
		int width() {
			return x1 - x0;
		}

		int height() {
			return y1 - y0;
		}

		boolean contains(double x, double y) {
			return x >= x0 && x < x1 && y >= y0 && y < y1;
		}
	}

	private Identifier selectedLine;
	private String selectedQuest;
	private final ScrollBars bars = new ScrollBars(3);
	private final Area[] columns = new Area[3];
	/** Searches quest titles and summaries in every questline. */
	private EditBox search;
	private final List<Hit> hits = new ArrayList<>();
	/** Clickable map nodes, separate from hits because a press on the map may become a drag. */
	private final List<Hit> mapHits = new ArrayList<>();

	/** A real vanilla button: hover border, click sound, Tab focus and narration come for free. */
	private Button trackButton;
	private String trackButtonQuest;
	private Button[] tabs;

	private int mouseX;
	private int mouseY;

	/** Map panning, in pixels. */
	private int mapX;
	private int mapY;
	private int mapMaxX;
	private int mapMaxY;
	private boolean mapPressed;
	private boolean mapDragged;
	private double pressX;
	private double pressY;
	private int pressMapX;
	private int pressMapY;

	/** The Kingdom tab (KingdomQuest's lines) instead of the Quests tab: same journal, only those lines. */
	private final boolean kingdom;

	public QuestJournalScreen() {
		this(false);
	}

	public QuestJournalScreen(boolean kingdom) {
		super(Component.literal(kingdom ? "Kingdom" : "Quest Journal"));
		this.kingdom = kingdom;
	}

	/** Opens the journal on one quest, e.g. from a Discoveries entry (in the Kingdom tab if it is a kingdom quest). */
	public QuestJournalScreen(String questId) {
		this(ClientQuests.book().lineOf(questId).flatMap(id -> ClientQuests.book().lines().stream().filter(l -> l.id().equals(id)).findFirst())
				.map(l -> JournalTabs.KINGDOM_GROUP.equals(l.data().group())).orElse(false));
		ClientQuests.book().quest(questId).ifPresent(quest -> {
			selectedQuest = quest.id();
			selectedLine = ClientQuests.book().lineOf(quest.id()).orElse(null);
		});
	}

	/** The lines of this tab: the Kingdom group in the Kingdom tab, everything else in the Quests tab. */
	private List<QuestBook.Line> lines(QuestBook book) {
		return book.lines().stream().filter(l -> JournalTabs.KINGDOM_GROUP.equals(l.data().group()) == kingdom).toList();
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		tabs = JournalTabs.create(JournalTabs.panel(width, height), kingdom ? JournalTabs.KINGDOM : JournalTabs.QUESTS);
		for (Button tab : tabs) {
			addRenderableWidget(tab);
		}
		// Positioned every frame in drawDetail, because it follows the details column.
		trackButton = addRenderableWidget(Button.builder(Component.literal("Track quest"), button -> {
			if (trackButtonQuest != null) {
				// The very first Track sends you straight back into the game, where the quest now shows.
				boolean first = ClientQuests.firstTrack();
				ClientPlayNetworking.send(new TrackQuestPayload(trackButtonQuest));
				if (first) {
					onClose();
				}
			}
		}).bounds(0, 0, 100, TRACK_BUTTON_HEIGHT).build());
		trackButton.visible = false;
		search = addRenderableWidget(new EditBox(font, 0, 0, 100, SEARCH_HEIGHT, Component.literal("Search quests")));
		search.setHint(Component.literal("Search quests..."));
		search.setResponder(text -> bars.reset(QUESTS));
	}

	// ------------------------------------------------------------------ selection

	/** Opens on the quest the HUD shows, so the journal starts where the player is. */
	private void selectDefault() {
		QuestBook book = ClientQuests.book();
		Optional<Quest> main = ClientQuests.shownMain().or(ClientQuests::nextMain);
		List<QuestBook.Line> mine = lines(book);
		if (main.isPresent() && mine.stream().anyMatch(l -> l.id().equals(book.lineOf(main.get().id()).orElse(null)))) {
			selectedQuest = main.get().id();
			selectedLine = book.lineOf(selectedQuest).orElse(null);
		} else if (!mine.isEmpty()) {
			selectLine(mine.get(0));
		}
	}

	private void selectLine(QuestBook.Line line) {
		selectedLine = line.id();
		List<Quest> quests = line.data().quests();
		selectedQuest = quests.stream().filter(ClientQuests::isAvailable).findFirst()
			.or(() -> quests.stream().findFirst())
			.map(Quest::id).orElse(null);
		bars.reset(QUESTS);
		bars.reset(DETAIL);
		mapX = 0;
		mapY = 0;
	}

	private void selectQuest(Quest quest) {
		selectedQuest = quest.id();
		ClientQuests.book().lineOf(quest.id()).ifPresent(line -> selectedLine = line);
		bars.reset(DETAIL);
	}

	private Optional<QuestBook.Line> currentLine(QuestBook book) {
		return lines(book).stream().filter(l -> l.id().equals(selectedLine)).findFirst();
	}

	private boolean mapMode() {
		return ClientConfig.mapView();
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		hits.clear();
		mapHits.clear();
		this.mouseX = mouseX;
		this.mouseY = mouseY;
		trackButton.visible = false; // shown again by drawDetail if the selected quest can be tracked
		trackButtonQuest = null;
		JournalTheme t = JournalTheme.current();
		QuestBook book = ClientQuests.book();
		QuestProgress progress = ClientQuests.progress();

		JournalTabs.Panel panel = JournalTabs.panel(width, height);
		int w = panel.w();
		int h = panel.h();
		int x0 = panel.x();
		int y0 = panel.y();

		Ui.panel(g, x0, y0, w, h, t);

		if (lines(book).isEmpty()) {
			g.centeredText(font, "No quests loaded", x0 + w / 2, y0 + h / 2 - 4, t.text());
			super.extractRenderState(g, mouseX, mouseY, partialTick);
			drawModernButtons(g, t);
			return;
		}
		if (selectedLine == null || currentLine(book).isEmpty()) {
			selectDefault();
		}
		Optional<QuestBook.Line> line = currentLine(book);

		drawHeader(g, t, line, progress, x0, y0, w);

		int top = y0 + PAD + HEADER;
		int bottom = y0 + h - PAD;
		// Proportional widths with small minimums, so the details column keeps room on small windows.
		// The map gets a wider middle column than the list.
		int leftWidth = Math.max(80, w * 27 / 100);
		int midWidth = Math.max(90, w * (mapMode() ? 35 : 29) / 100);
		// Every column keeps room for its scroll bar on the right; the search box sits above the quests.
		columns[LINES] = new Area(x0 + PAD, top, x0 + PAD + leftWidth - BAR - 1, bottom);
		int midX = x0 + PAD + leftWidth + 7;
		placeSearch(g, t, midX, top, midWidth);
		int listTop = top + SEARCH_HEIGHT + 6;
		if (line.isPresent()) {
			String summary = Reveal.counter(ClientQuests.book(), line.get(), progress) + " complete";
			g.text(font, summary, midX, listTop, t.secondary(), false);
			listTop += 12;
		}
		columns[QUESTS] = new Area(midX, listTop, midX + midWidth - BAR - 1, bottom);
		columns[DETAIL] = new Area(midX + midWidth + 7, top, x0 + w - PAD - BAR - 1, bottom);
		divider(g, t, x0 + PAD + leftWidth + 3, top, bottom);
		divider(g, t, midX + midWidth + 3, top, bottom);

		drawLines(g, t, book, progress);
		String query = search.getValue().trim().toLowerCase(Locale.ROOT);
		if (mapMode()) {
			line.ifPresent(l -> drawMap(g, t, book, progress, l, query));
		} else if (!query.isEmpty()) {
			drawResults(g, t, book, progress, query);
		} else {
			line.ifPresent(l -> drawQuests(g, t, book, progress, l));
		}
		Optional<Quest> quest = Optional.ofNullable(selectedQuest).flatMap(book::quest);
		quest.ifPresent(q -> drawDetail(g, t, book, progress, q));

		super.extractRenderState(g, mouseX, mouseY, partialTick);
		drawModernButtons(g, t);
	}

	private void drawModernButtons(GuiGraphicsExtractor g, JournalTheme t) {
		for (Button tab : tabs) {
			Ui.modernButton(g, font, tab, t);
		}
		Ui.modernButton(g, font, trackButton, t);
		if (trackButton.visible && ClientQuests.firstTrack()) {
			// A slow pulse around the Track button, the way the game points at the recipe book.
			float pulse = 0.5f + 0.5f * (float) Math.sin(System.currentTimeMillis() / 300.0);
			int alpha = 0x60 + Math.round(pulse * 0x9F);
			int color = (alpha << 24) | (t.accent() & 0xFFFFFF);
			int x = trackButton.getX() - 1;
			int y = trackButton.getY() - 1;
			int w = trackButton.getWidth() + 2;
			int h = trackButton.getHeight() + 2;
			g.fill(x, y, x + w, y + 1, color);
			g.fill(x, y + h - 1, x + w, y + h, color);
			g.fill(x, y + 1, x + 1, y + h - 1, color);
			g.fill(x + w - 1, y + 1, x + w, y + h - 1, color);
		}
	}

	private void placeSearch(GuiGraphicsExtractor g, JournalTheme t, int x, int y, int width) {
		Ui.searchBox(g, search, t, x, y, width, SEARCH_HEIGHT);
	}

	private void drawHeader(GuiGraphicsExtractor g, JournalTheme t, Optional<QuestBook.Line> line,
			QuestProgress progress, int x0, int y0, int w) {
		// The title is shown by the tabs; the view switch sits on the right. The line's progress is one row down,
		// above the quests (with four tabs the top row has no room for it).
		int right = x0 + w - PAD;
		right = viewSwitch(g, t, "Map", true, right, y0 + PAD + 1);
		viewSwitch(g, t, "List", false, right - 2, y0 + PAD + 1);
	}

	/** One half of the "List | Map" switch, drawn right-aligned at x; returns its left edge. */
	private int viewSwitch(GuiGraphicsExtractor g, JournalTheme t, String label, boolean map, int rightX, int y) {
		int w = font.width(label) + 10;
		int x = rightX - w;
		int h = 16;
		boolean on = mapMode() == map;
		boolean hover = mouseX >= x && mouseX < x + w && mouseY >= y && mouseY < y + h;
		if (on) {
			if (Ui.modern()) {
				Ui.roundedFill(g, x, y, w, h, Ui.BOX_RADIUS, t.selected());
			} else {
				sunken(g, x, y, w, h, t);
			}
		} else if (hover) {
			Ui.boxOutline(g, x, y, w, h, t.secondary());
		}
		int color = on ? (Ui.modern() ? t.heading() : t.insetText()) : t.secondary();
		g.text(font, label, x + 5, y + 4, color, on && !Ui.modern() && t.insetShadow());
		hits.add(new Hit(x, y, x + w, y + h, () -> {
			ClientConfig.setMapView(map);
			mapX = 0;
			mapY = 0;
			bars.reset(QUESTS);
		}));
		return x;
	}

	private void drawLines(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, QuestProgress progress) {
		Area area = columns[LINES];
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(LINES);
		String group = null;

		for (QuestBook.Line line : lines(book)) {
			if (!Reveal.lineShown(line, progress)) {
				continue;
			}
			if (!line.data().group().equals(group)) {
				group = line.data().group();
				g.text(font, Text.fit(font, group, area.width() - 4), area.x0() + 2, y + 2, t.secondary(), false);
				y += 12;
			}
			boolean unlocked = Unlocks.isLineUnlocked(line, progress);
			boolean selected = line.id().equals(selectedLine);
			if (selected) {
				selectedRow(g, t, area.x0(), y, area.width(), LINE_ROW);
			}
			sunken(g, area.x0() + 2, y + 2, 20, 20, t);
			g.item(new ItemStack(line.data().icon()), area.x0() + 4, y + 4);

			int textX = area.x0() + 26;
			int textWidth = area.width() - 28;
			g.text(font, Text.fit(font, line.data().title(), textWidth), textX, y + 3, unlocked ? t.text() : t.locked(), false);
			String sub = unlocked ? Reveal.counter(book, line, progress) : "Locked";
			g.text(font, sub, textX, y + 13, t.secondary(), false);

			addHit(area, area.x0(), y, area.x1(), y + LINE_ROW, () -> selectLine(line));
			y += LINE_ROW;
		}
		g.disableScissor();
		setContentHeight(LINES, y + bars.offset(LINES) - area.y0());
		bars.draw(g, t, LINES, area.x1() + 1, area.y0(), area.y1());
	}

	private void drawQuests(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, QuestProgress progress,
			QuestBook.Line line) {
		Area area = columns[QUESTS];
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(QUESTS);

		if (!Unlocks.isLineUnlocked(line, progress)) {
			y = paragraph(g, "Locked. Finish first: " + titles(book, line, line.data().requires()),
				area.x0() + 2, y + 2, area.width() - 4, t.locked()) + 6;
		}

		List<Quest> mains = line.data().quests().stream().filter(Quest::isMain).toList();
		List<Quest> sides = line.data().quests().stream().filter(q -> !q.isMain()).toList();
		g.text(font, "Main quests", area.x0() + 2, y + 2, t.secondary(), false);
		y += 13;
		for (Quest main : mains) {
			Reveal.State state = Reveal.state(book, main, progress);
			if (state == Reveal.State.MYSTERY) {
				y = mysteryRow(g, t, QuestMap.depth(line, main), area, y);
			} else if (state == Reveal.State.VISIBLE) {
				y = questRow(g, t, line, progress, main, QuestMap.depth(line, main), area, y);
			}
		}
		if (!sides.isEmpty()) {
			g.text(font, "Side quests", area.x0() + 2, y + 6, t.secondary(), false);
			y += 17;
			for (Quest side : sides) {
				// Side quests that need a main quest still start at the left: the main quest is in the other list.
				int depth = QuestMap.depth(line, side) - (side.requires().stream()
					.flatMap(r -> book.quest(r).stream()).anyMatch(Quest::isMain) ? 1 : 0);
				Reveal.State state = Reveal.state(book, side, progress);
				if (state == Reveal.State.MYSTERY) {
					y = mysteryRow(g, t, Math.max(0, depth), area, y);
				} else if (state == Reveal.State.VISIBLE) {
					y = questRow(g, t, line, progress, side, Math.max(0, depth), area, y);
				}
			}
		}
		g.disableScissor();
		setContentHeight(QUESTS, y + bars.offset(QUESTS) - area.y0());
		bars.draw(g, t, QUESTS, area.x1() + 1, area.y0(), area.y1());
	}

	/** Search results from every questline: title or short description contains the text. */
	private void drawResults(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, QuestProgress progress, String query) {
		Area area = columns[QUESTS];
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(QUESTS);
		int count = 0;
		for (QuestBook.Line line : lines(book)) {
			if (!Reveal.lineShown(line, progress)) {
				continue;
			}
			for (Quest quest : line.data().quests()) {
				if (matches(quest, query) && Reveal.state(book, quest, progress) == Reveal.State.VISIBLE) {
					if (count == 0) {
						g.text(font, "Results", area.x0() + 2, y + 2, t.secondary(), false);
						y += 13;
					}
					y = questRow(g, t, line, progress, quest, 0, area, y);
					count++;
				}
			}
		}
		if (count == 0) {
			g.text(font, "No quest found", area.x0() + 2, y + 2, t.secondary(), false);
			y += 13;
		}
		g.disableScissor();
		setContentHeight(QUESTS, y + bars.offset(QUESTS) - area.y0());
		bars.draw(g, t, QUESTS, area.x1() + 1, area.y0(), area.y1());
	}

	private static boolean matches(Quest quest, String query) {
		return quest.title().toLowerCase(Locale.ROOT).contains(query)
			|| quest.summary().toLowerCase(Locale.ROOT).contains(query);
	}

	/** A quest that comes next but isn't uncovered yet: just "???", in the place it will appear. */
	private int mysteryRow(GuiGraphicsExtractor g, JournalTheme t, int depth, Area area, int y) {
		int indent = Math.min(depth, 4) * INDENT;
		int textX = area.x0() + 8 + indent;
		if (depth > 0) {
			int cx = textX - 5;
			g.fill(cx, y, cx + 1, y + 7, t.secondary());
			g.fill(cx, y + 6, cx + 4, y + 7, t.secondary());
		}
		g.text(font, "???", textX, y + (QUEST_ROW - 8) / 2, t.locked(), false);
		return y + QUEST_ROW;
	}

	private int questRow(GuiGraphicsExtractor g, JournalTheme t, QuestBook.Line line, QuestProgress progress,
			Quest quest, int depth, Area area, int y) {
		boolean done = progress.isDone(quest.id());
		boolean open = Unlocks.isAvailable(line, quest, progress);
		boolean tracked = ClientQuests.tracking().isTracked(quest.id());

		if (quest.id().equals(selectedQuest)) {
			selectedRow(g, t, area.x0(), y, area.width(), QUEST_ROW);
		}
		if (tracked) {
			trackedMarker(g, area.x0() + 2, y + 4, t.accent());
		}
		// Follow-up quests sit indented under the quest they build on, with a small corner line.
		int indent = Math.min(depth, 4) * INDENT;
		int textX = area.x0() + 8 + indent;
		if (depth > 0) {
			int cx = textX - 5;
			g.fill(cx, y, cx + 1, y + 7, t.secondary());
			g.fill(cx, y + 6, cx + 4, y + 7, t.secondary());
		}

		String right = "";
		if (open) {
			right = ClientQuests.status(quest.id()).filter(s -> s.target() > 1)
				.map(s -> s.current() + "/" + s.target()).orElse("");
		}
		int rightWidth = done || !open ? 10 : font.width(right) + 4;
		g.text(font, Text.fit(font, quest.title(), area.x1() - textX - 2 - rightWidth), textX, y + 3,
			open || done ? t.text() : t.locked(), false);

		int iconX = area.x1() - 10;
		if (done) {
			check(g, iconX, y + 3, t.done());
		} else if (!open) {
			lock(g, iconX + 1, y + 2, t.locked());
		} else if (!right.isEmpty()) {
			g.text(font, right, area.x1() - 2 - font.width(right), y + 3, t.accent(), false);
		}

		addHit(area, area.x0(), y, area.x1(), y + QUEST_ROW, () -> selectQuest(quest));
		return y + QUEST_ROW;
	}

	// ------------------------------------------------------------------ map

	private void drawMap(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, QuestProgress progress,
			QuestBook.Line line, String query) {
		Area area = columns[QUESTS];
		// The map pans with dragging, so it has no scroll bar: use the bar's space too.
		Area view = new Area(area.x0(), area.y0(), area.x1() + BAR + 1, area.y1());
		int gridWidth = Math.max(1, (view.width() - 8) / CELL);
		QuestMap.Layout layout = QuestMap.layout(line, gridWidth);
		bars.content(QUESTS, 0, view.height());

		int lockedTextHeight = 0;
		g.enableScissor(view.x0(), view.y0(), view.x1(), view.y1());
		if (!Unlocks.isLineUnlocked(line, progress)) {
			lockedTextHeight = paragraph(g, "Locked. Finish first: " + titles(book, line, line.data().requires()),
				view.x0() + 2 - mapX, view.y0() + 2 - mapY, view.width() - 4, t.locked()) - (view.y0() + 2 - mapY) + 6;
		}
		int originX = view.x0() + 4 - mapX;
		int originY = view.y0() + 4 + lockedTextHeight - mapY;
		int labelSpace = 11;
		int sideOffset = layout.sideRow() >= 0 ? labelSpace : 0;

		Map<String, int[]> position = new HashMap<>();
		for (QuestMap.Node node : layout.nodes()) {
			int nx = originX + node.column() * CELL;
			int ny = originY + labelSpace + node.row() * CELL + (layout.sideRow() >= 0 && node.row() >= layout.sideRow() ? sideOffset : 0);
			position.put(node.quest().id(), new int[] {nx, ny});
		}

		g.text(font, "Main quests", originX, originY, t.secondary(), false);
		if (layout.sideRow() >= 0) {
			int sy = originY + labelSpace + layout.sideRow() * CELL;
			g.text(font, "Side quests", originX, sy, t.secondary(), false);
		}

		// Lines first, so the slots sit on top of them.
		QuestBook revealBook = ClientQuests.book();
		for (QuestMap.Edge edge : layout.edges()) {
			if (Reveal.state(revealBook, edge.to(), progress) == Reveal.State.HIDDEN) {
				continue;
			}
			int[] from = position.get(edge.from().id());
			int[] to = position.get(edge.to().id());
			if (from != null && to != null) {
				int color = progress.isDone(edge.from().id()) ? t.done() : t.locked();
				connect(g, from[0] + SLOT, from[1] + SLOT / 2, to[0], to[1] + SLOT / 2, color);
			}
		}

		Quest hovered = null;
		for (QuestMap.Node node : layout.nodes()) {
			Quest quest = node.quest();
			int[] p = position.get(quest.id());
			Reveal.State state = Reveal.state(revealBook, quest, progress);
			if (state == Reveal.State.HIDDEN) {
				continue;
			}
			if (state == Reveal.State.MYSTERY) {
				Ui.roundedFill(g, p[0] - 1, p[1] - 1, SLOT + 2, SLOT + 2, Ui.modern() ? Ui.SMALL_RADIUS + 1 : 1, t.panelDark());
				Ui.roundedFill(g, p[0], p[1], SLOT, SLOT, Ui.modern() ? Ui.SMALL_RADIUS : 0, t.inset());
				g.text(font, "?", p[0] + (SLOT - font.width("?")) / 2, p[1] + (SLOT - 8) / 2, t.locked(), false);
				continue;
			}
			boolean hover = view.contains(mouseX, mouseY)
				&& mouseX >= p[0] && mouseX < p[0] + SLOT && mouseY >= p[1] && mouseY < p[1] + SLOT;
			mapNode(g, t, line, progress, quest, p[0], p[1], !query.isEmpty() && !matches(quest, query));
			if (hover) {
				hovered = quest;
			}
			int top = Math.max(p[1], view.y0());
			int bottom = Math.min(p[1] + SLOT, view.y1());
			int left = Math.max(p[0], view.x0());
			int rightEdge = Math.min(p[0] + SLOT, view.x1());
			if (top < bottom && left < rightEdge) {
				mapHits.add(new Hit(left, top, rightEdge, bottom, () -> selectQuest(quest)));
			}
		}
		g.disableScissor();

		int contentWidth = layout.columns() * CELL + 8;
		int contentHeight = lockedTextHeight + labelSpace + layout.rows() * CELL + sideOffset + 8;
		mapMaxX = Math.max(0, contentWidth - view.width());
		mapMaxY = Math.max(0, contentHeight - view.height());
		mapX = Math.clamp(mapX, 0, mapMaxX);
		mapY = Math.clamp(mapY, 0, mapMaxY);
		if (mapMaxX > 0 || mapMaxY > 0) {
			String hint = "Drag to move";
			g.text(font, hint, view.x1() - font.width(hint) - 2, view.y1() - 9, t.secondary(), false);
		}

		if (hovered != null) {
			List<Component> tooltip = new ArrayList<>();
			tooltip.add(Component.literal(hovered.title()));
			tooltip.add(Component.literal(statusText(book, line, progress, hovered)));
			g.setComponentTooltipForNextFrame(font, tooltip, mouseX, mouseY);
		}
	}

	private String statusText(QuestBook book, QuestBook.Line line, QuestProgress progress, Quest quest) {
		if (progress.isDone(quest.id())) {
			return "Completed";
		}
		if (Unlocks.isAvailable(line, quest, progress)) {
			return ClientQuests.status(quest.id()).filter(s -> s.target() > 1)
				.map(s -> quest.summary() + " (" + s.current() + "/" + s.target() + ")").orElse(quest.summary());
		}
		return "Locked: " + titles(book, line, missingRequirements(line, quest));
	}

	private void mapNode(GuiGraphicsExtractor g, JournalTheme t, QuestBook.Line line, QuestProgress progress,
			Quest quest, int x, int y, boolean faded) {
		boolean done = progress.isDone(quest.id());
		boolean open = Unlocks.isAvailable(line, quest, progress);
		// Main quests are squares, side quests round, like most quest books.
		int radius = quest.isMain() ? (Ui.modern() ? Ui.SMALL_RADIUS : 0) : SLOT / 2;
		int border = quest.id().equals(selectedQuest) ? t.heading() : done ? t.done() : open ? t.accent() : t.panelDark();
		Ui.roundedFill(g, x - 1, y - 1, SLOT + 2, SLOT + 2, radius + 1, border);
		Ui.roundedFill(g, x, y, SLOT, SLOT, radius, t.inset());
		g.item(new ItemStack(quest.icon()), x + 2, y + 2);
		if (!open && !done || faded) {
			// Greyed out: a translucent wash over the icon.
			Ui.roundedFill(g, x, y, SLOT, SLOT, radius, (t.inset() & 0x00FFFFFF) | 0xB0000000);
		}
		if (done) {
			check(g, x + SLOT - 8, y + SLOT - 7, t.done());
		} else if (!open) {
			lock(g, x + SLOT - 7, y + SLOT - 9, t.locked());
		}
		if (ClientQuests.tracking().isTracked(quest.id())) {
			trackedMarker(g, x - 4, y + SLOT / 2 - 2, t.accent());
		}
	}

	/** A right-angled line from the right side of one slot to the left side of another. */
	private static void connect(GuiGraphicsExtractor g, int x0, int y0, int x1, int y1, int color) {
		int mid = x0 + Math.max(2, (x1 - x0) / 2);
		if (x1 <= x0) {
			// A follow-up in the same or an earlier column (rare): go down the left edge instead.
			mid = x1 - 3;
			g.fill(x0, y0, x0 + 2, y0 + 1, color);
		}
		g.fill(Math.min(x0, mid), y0, Math.max(x0, mid) + 1, y0 + 1, color);
		g.fill(mid, Math.min(y0, y1), mid + 1, Math.max(y0, y1) + 1, color);
		g.fill(Math.min(mid, x1), y1, Math.max(mid, x1), y1 + 1, color);
	}

	// ------------------------------------------------------------------ details

	private void drawDetail(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, QuestProgress progress, Quest quest) {
		Area column = columns[DETAIL];
		Optional<QuestBook.Line> line = book.lineFor(quest.id());
		boolean done = progress.isDone(quest.id());
		boolean open = line.map(l -> Unlocks.isAvailable(l, quest, progress)).orElse(false);

		// The Track button stays visible at the bottom; the text above it scrolls.
		boolean hint = open && ClientQuests.firstTrack();
		int buttonHeight = open ? TRACK_BUTTON_HEIGHT + 4 + (hint ? HINT_HEIGHT : 0) : 0;
		Area area = new Area(column.x0(), column.y0(), column.x1(), column.y1() - buttonHeight);
		int x = area.x0() + 2;
		int width = area.width() - 4;

		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(DETAIL);

		// Always in this order, so every box is where you expect it: what to do, what you're
		// missing, where to go, how it works, what it prepares for, where to read more, and the
		// warning last.
		sunken(g, x, y, 22, 22, t);
		g.item(new ItemStack(quest.icon()), x + 3, y + 3);
		int titleBottom = paragraph(g, quest.title(), x + 27, y + 1, width - 27, t.accent());
		g.text(font, kindLabel(line, quest), x + 27, titleBottom + 1, t.secondary(), false);
		y = Math.max(y + 22, titleBottom + 10) + 6;

		y = statusBox(g, t, book, quest, line, done, open, x, y, width) + 6;

		// Which of the items you already have, one line each.
		if (open && !done) {
			y = checklist(g, t, quest, x, y, width) + 4;
			Optional<String> key = ClientConfig.locator() ? QuestLinks.locatableKey(quest) : Optional.empty();
			if (key.isPresent()) {
				Optional<String> direction = ClientDiscoveries.directionTo(key.get());
				String label = direction.map(d -> "Nearest one: " + d)
					.orElse(ClientDiscoveries.isLocating(key.get()) ? "Searching..." : "Locate the nearest one");
				boolean clickable = direction.isEmpty() && !ClientDiscoveries.isLocating(key.get());
				boolean hover = clickable && mouseX >= x && mouseX < x + font.width(label) && mouseY >= y && mouseY < y + 10;
				g.text(font, Text.fit(font, label, width), x, y, hover ? t.heading() : t.accent(), false);
				if (clickable) {
					String k = key.get();
					addHit(area, x, y, x + font.width(label), y + 10, () -> ClientDiscoveries.locate(k));
				}
				y += 16;
			}
		}

		// Tools or items the quest needs that the player doesn't carry right now (only the inventory is checked).
		if (open && !done) {
			List<Quest.Need> missing = QuestNeeds.missing(quest);
			if (!missing.isEmpty()) {
				String needs = "Not in your inventory: " + String.join(", ", missing.stream().map(Quest.Need::label).toList());
				y = paragraph(g, needs, x, y, width, t.warning()) + 6;
			}
		}

		if (quest.where().isPresent()) {
			g.text(font, "Where to find", x, y, t.heading(), false);
			y = insetText(g, t, quest.where().get(), x, y + 11, width) + 6;
		}

		y = paragraph(g, quest.text(), x, y, width, t.text()) + 6;

		if (quest.recommendedBefore().isPresent()) {
			String target = quest.recommendedBefore().flatMap(book::quest).map(Quest::title).orElse("");
			y = paragraph(g, "Recommended before: " + target, x, y, width, t.secondary()) + 6;
		}

		// The items, mobs and places of this quest in the Discoveries tab, one click away.
		List<QuestLinks.Link> links = QuestLinks.of(quest);
		if (!links.isEmpty()) {
			g.text(font, "Look it up in Discoveries", x, y, t.heading(), false);
			y = linkIcons(g, t, links, x, y + 11, width, area) + 6;
		}

		if (quest.warning().isPresent()) {
			y = warningBox(g, t, quest.warning().get(), x, y, width) + 6;
		}

		g.disableScissor();
		setContentHeight(DETAIL, y + bars.offset(DETAIL) - area.y0() - 4, area.height());
		bars.draw(g, t, DETAIL, area.x1() + 1, area.y0(), area.y1());

		if (open) {
			boolean tracked = ClientQuests.tracking().isTracked(quest.id());
			trackButton.setX(column.x0());
			trackButton.setY(column.y1() - TRACK_BUTTON_HEIGHT);
			trackButton.setWidth(column.width());
			trackButton.setMessage(Component.literal(tracked ? "Stop tracking" : "Track quest"));
			trackButton.visible = true;
			trackButtonQuest = quest.id();
			if (hint) {
				int hintY = column.y1() - TRACK_BUTTON_HEIGHT - HINT_HEIGHT;
				for (var row : font.split(Component.literal(TRACK_HINT), column.width())) {
					g.text(font, row, column.x0(), hintY, t.accent(), false);
					hintY += 10;
				}
			}
		}
	}

	private String kindLabel(Optional<QuestBook.Line> line, Quest quest) {
		String kind = quest.isMain() ? "Main quest" : "Side quest";
		return quest.milestone() ? kind + " - Milestone" : kind;
	}

	/** Slots with the linked entries' icons; hover shows the name, a click opens the entry. */
	private int linkIcons(GuiGraphicsExtractor g, JournalTheme t, List<QuestLinks.Link> links, int x, int y, int width,
			Area area) {
		int size = 18;
		int step = size + (Ui.modern() ? 2 : 0);
		int perLine = Math.max(1, width / step);
		for (int i = 0; i < links.size(); i++) {
			QuestLinks.Link link = links.get(i);
			int ix = x + (i % perLine) * step;
			int iy = y + (i / perLine) * step;
			sunken(g, ix, iy, size, size, t);
			g.item(new ItemStack(link.icon()), ix + 1, iy + 1);
			if (mouseX >= ix && mouseX < ix + size && mouseY >= iy && mouseY < iy + size && area.contains(mouseX, mouseY)) {
				g.setTooltipForNextFrame(font, link.name(), mouseX, mouseY);
			}
			String key = link.key();
			addHit(area, ix, iy, ix + size, iy + size, () -> minecraft.setScreenAndShow(DiscoveriesScreen.openAt(key)));
		}
		return y + ((links.size() + perLine - 1) / perLine) * step;
	}

	/** One line per item: icon, name, have / need, and a check mark when it's complete. */
	private int checklist(GuiGraphicsExtractor g, JournalTheme t, Quest quest, int x, int y, int width) {
		List<QuestChecklist.Entry> entries = QuestChecklist.of(quest);
		for (QuestChecklist.Entry entry : entries) {
			g.item(new ItemStack(entry.icon()), x, y);
			String numbers = entry.have() + " / " + entry.need();
			int numbersX = x + width - font.width(numbers) - (entry.done() ? 11 : 0);
			g.text(font, Text.fit(font, entry.name().getString(), numbersX - x - 22), x + 19, y + 5,
				entry.done() ? t.secondary() : t.text(), false);
			g.text(font, numbers, numbersX, y + 5, entry.done() ? t.done() : t.secondary(), false);
			if (entry.done()) {
				check(g, x + width - 8, y + 5, t.done());
			}
			y += 17;
		}
		return y;
	}

	private static List<String> missingRequirements(QuestBook.Line line, Quest quest) {
		List<String> needed = new ArrayList<>(line.data().requires());
		needed.addAll(quest.requires());
		needed.removeIf(ClientQuests.progress()::isDone);
		return needed;
	}

	private int statusBox(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, Quest quest,
			Optional<QuestBook.Line> line, boolean done, boolean open, int x, int y, int width) {
		List<FormattedCharSequence> lines;
		int color;
		Optional<GoalChecker.Status> status = Optional.empty();
		if (done) {
			lines = Text.wrap(font, "Completed", width - 8);
			color = t.done();
		} else if (open) {
			lines = Text.wrap(font, quest.summary(), width - 8);
			color = t.insetText();
			status = ClientQuests.status(quest.id()).filter(s -> s.target() > 1);
		} else {
			List<String> needed = line.map(l -> missingRequirements(l, quest)).orElse(quest.requires());
			lines = Text.wrap(font, "Locked. Finish first: " + line.map(l -> titles(book, l, needed)).orElse(""), width - 8);
			color = t.insetText();
		}

		int height = 6 + lines.size() * 10 + (status.isPresent() ? 12 : 0);
		sunken(g, x, y, width, height, t);
		int ty = y + 4;
		for (FormattedCharSequence text : lines) {
			g.text(font, text, x + 4, ty, color, t.insetShadow());
			ty += 10;
		}
		if (status.isPresent()) {
			GoalChecker.Status s = status.get();
			String numbers = s.current() + " / " + s.target();
			int barRight = x + width - 8 - font.width(numbers);
			int filled = x + 4 + (barRight - x - 4) * s.current() / s.target();
			if (Ui.modern()) {
				Ui.roundedFill(g, x + 4, ty + 2, barRight - x - 4, 3, 1, t.insetDark());
				Ui.roundedFill(g, x + 4, ty + 2, filled - x - 4, 3, 1, 0xFF6FD23A);
			} else {
				g.fill(x + 4, ty + 2, barRight, ty + 5, t.insetDark());
				g.fill(x + 4, ty + 2, filled, ty + 5, 0xFF6FD23A);
			}
			g.text(font, numbers, x + width - 4 - font.width(numbers), ty, color, t.insetShadow());
		}
		return y + height;
	}

	private int insetText(GuiGraphicsExtractor g, JournalTheme t, String text, int x, int y, int width) {
		List<FormattedCharSequence> lines = Text.wrap(font, text, width - 8);
		int height = 6 + lines.size() * 10;
		sunken(g, x, y, width, height, t);
		int ty = y + 4;
		for (FormattedCharSequence line : lines) {
			g.text(font, line, x + 4, ty, t.insetText(), t.insetShadow());
			ty += 10;
		}
		return y + height;
	}

	private int warningBox(GuiGraphicsExtractor g, JournalTheme t, String text, int x, int y, int width) {
		List<FormattedCharSequence> lines = Text.wrap(font, text, width - 8);
		int height = 17 + lines.size() * 10;
		Ui.boxOutline(g, x, y, width, height, t.warning());
		g.text(font, "Warning", x + 4, y + 4, t.warning(), false);
		int ty = y + 15;
		for (FormattedCharSequence line : lines) {
			g.text(font, line, x + 4, ty, t.text(), false);
			ty += 10;
		}
		return y + height;
	}

	/** Draws wrapped text and returns the y below it. */
	private int paragraph(GuiGraphicsExtractor g, String text, int x, int y, int width, int color) {
		for (FormattedCharSequence line : Text.wrap(font, text, width)) {
			g.text(font, line, x, y, color, false);
			y += 10;
		}
		return y;
	}

	/** Quest titles; ones from another questline get that line's name, so you know where to look. */
	private static String titles(QuestBook book, QuestBook.Line current, List<String> ids) {
		return String.join(", ", ids.stream().map(id -> {
			String title = book.quest(id).map(Quest::title).orElse(id);
			Optional<QuestBook.Line> other = book.lineFor(id).filter(l -> !l.id().equals(current.id()));
			return other.map(l -> title + " (" + l.data().title() + ")").orElse(title);
		}).toList());
	}

	// ------------------------------------------------------------------ small icons

	private static void check(GuiGraphicsExtractor g, int x, int y, int color) {
		int[][] pixels = {{0, 3}, {1, 4}, {2, 5}, {3, 4}, {4, 3}, {5, 2}, {6, 1}, {7, 0}};
		for (int[] p : pixels) {
			g.fill(x + p[0], y + p[1], x + p[0] + 1, y + p[1] + 2, color);
		}
	}

	private static void lock(GuiGraphicsExtractor g, int x, int y, int color) {
		g.fill(x + 1, y, x + 5, y + 1, color);
		g.fill(x + 1, y, x + 2, y + 4, color);
		g.fill(x + 4, y, x + 5, y + 4, color);
		g.fill(x, y + 4, x + 6, y + 9, color);
	}

	private static void trackedMarker(GuiGraphicsExtractor g, int x, int y, int color) {
		g.fill(x, y, x + 1, y + 5, color);
		g.fill(x + 1, y + 1, x + 2, y + 4, color);
		g.fill(x + 2, y + 2, x + 3, y + 3, color);
	}

	// ------------------------------------------------------------------ scrolling and input

	private void setContentHeight(int column, int contentHeight) {
		setContentHeight(column, contentHeight, columns[column].height());
	}

	private void setContentHeight(int column, int contentHeight, int visibleHeight) {
		bars.content(column, contentHeight, visibleHeight);
	}

	/** Adds a click area, cut to the visible part of its column so hidden rows can't be clicked. */
	private void addHit(Area area, int x0, int y0, int x1, int y1, Runnable action) {
		int top = Math.max(y0, area.y0());
		int bottom = Math.min(y1, area.y1());
		if (top < bottom) {
			hits.add(new Hit(x0, top, x1, bottom, action));
		}
	}

	private boolean overMap(double x, double y) {
		Area area = columns[QUESTS];
		return mapMode() && area != null && x >= area.x0() && x < area.x1() + BAR + 1 && y >= area.y0() && y < area.y1();
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// Use the named constant: 26.3 numbers mouse buttons differently than older versions (left is not 0).
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			if (bars.click(event.x(), event.y())) {
				return true;
			}
			if (overMap(event.x(), event.y())) {
				// Decided on release: a click selects a quest, a drag moves the map.
				mapPressed = true;
				mapDragged = false;
				pressX = event.x();
				pressY = event.y();
				pressMapX = mapX;
				pressMapY = mapY;
				return true;
			}
			for (Hit hit : List.copyOf(hits)) {
				if (hit.contains(event.x(), event.y())) {
					hit.action().run();
					return true;
				}
			}
		}
		return super.mouseClicked(event, doubleClick);
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (mapPressed) {
			double dx = event.x() - pressX;
			double dy = event.y() - pressY;
			if (mapDragged || Math.abs(dx) > DRAG_THRESHOLD || Math.abs(dy) > DRAG_THRESHOLD) {
				mapDragged = true;
				mapX = Math.clamp(pressMapX - (int) Math.round(dx), 0, mapMaxX);
				mapY = Math.clamp(pressMapY - (int) Math.round(dy), 0, mapMaxY);
			}
			return true;
		}
		return bars.drag(event.y()) || super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (mapPressed) {
			mapPressed = false;
			if (!mapDragged) {
				for (Hit hit : List.copyOf(mapHits)) {
					if (hit.contains(pressX, pressY)) {
						hit.action().run();
						break;
					}
				}
			}
			return true;
		}
		return bars.release() || super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		if (overMap(mouseX, mouseY)) {
			// The wheel moves the map up and down, or sideways when it is only wider than the column;
			// sideways scrolling (trackpads, tilting wheels) moves it left and right.
			boolean sideways = scrollX != 0 || mapMaxY == 0;
			double amount = scrollX != 0 ? scrollX : scrollY;
			if (sideways) {
				mapX = Math.clamp(mapX - (int) Math.round(amount * SCROLL_STEP), 0, mapMaxX);
			} else {
				mapY = Math.clamp(mapY - (int) Math.round(amount * SCROLL_STEP), 0, mapMaxY);
			}
			return true;
		}
		for (int i = 0; i < columns.length; i++) {
			if (columns[i] != null && columns[i].contains(mouseX, mouseY) || bars.over(i, mouseX, mouseY)) {
				bars.wheel(i, scrollY, SCROLL_STEP);
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		// The journal key closes the journal again, like E closes the inventory (not while typing a search).
		if (!search.isFocused() && event.key() == KeyMappingHelper.getBoundKeyOf(JournalKey.KEY).getValue()) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}
}
