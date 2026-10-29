package io.github.sotadevop.storyquest.client;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.sotadevop.storyquest.network.TrackQuestPayload;
import io.github.sotadevop.storyquest.progress.GoalChecker;
import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.progress.Unlocks;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
 * The quest journal: questlines on the left, the quests of the selected line in the middle, and
 * the selected quest's details on the right. Each column scrolls on its own.
 *
 * <p>Everything is drawn directly with fills and text instead of vanilla widgets, so light and
 * dark mode can color every part (vanilla buttons are always light).
 *
 * <p>Not a pause screen, like the inventory: live progress keeps updating while it is open.
 */
public final class QuestJournalScreen extends Screen {

	private static final int PAD = JournalTabs.PAD;
	private static final int HEADER = JournalTabs.HEADER;
	private static final int LINE_ROW = 24;
	private static final int QUEST_ROW = 13;
	private static final int SCROLL_STEP = 12;
	private static final int OUTLINE = 0xFF000000;
	private static final int TRACK_BUTTON_HEIGHT = 20;
	private static final int SEARCH_HEIGHT = 16;
	private static final int BAR = ScrollBars.WIDTH;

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

	/** A real vanilla button: hover border, click sound, Tab focus and narration come for free. */
	private Button trackButton;
	private String trackButtonQuest;

	private int mouseX;
	private int mouseY;

	public QuestJournalScreen() {
		super(Component.literal("Quest Journal"));
	}

	/** Opens the journal on one quest, e.g. from a Discoveries entry. */
	public QuestJournalScreen(String questId) {
		this();
		ClientQuests.book().quest(questId).ifPresent(quest -> {
			selectedQuest = quest.id();
			selectedLine = ClientQuests.book().lineOf(quest.id()).orElse(null);
		});
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		for (Button tab : JournalTabs.create(JournalTabs.panel(width, height), true)) {
			addRenderableWidget(tab);
		}
		// Positioned every frame in drawDetail, because it follows the details column.
		trackButton = addRenderableWidget(Button.builder(Component.literal("Track quest"), button -> {
			if (trackButtonQuest != null) {
				ClientPlayNetworking.send(new TrackQuestPayload(trackButtonQuest));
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
		Optional<Quest> main = ClientQuests.shownMain();
		if (main.isPresent()) {
			selectedQuest = main.get().id();
			selectedLine = book.lineOf(selectedQuest).orElse(null);
		} else if (!book.lines().isEmpty()) {
			selectLine(book.lines().get(0));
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
	}

	private void selectQuest(Quest quest) {
		selectedQuest = quest.id();
		ClientQuests.book().lineOf(quest.id()).ifPresent(line -> selectedLine = line);
		bars.reset(DETAIL);
	}

	private Optional<QuestBook.Line> currentLine(QuestBook book) {
		return book.lines().stream().filter(l -> l.id().equals(selectedLine)).findFirst();
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		hits.clear();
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

		g.outline(x0 - 1, y0 - 1, w + 2, h + 2, OUTLINE);
		raised(g, x0, y0, w, h, t.panel(), t.panelLight(), t.panelDark());

		if (book.lines().isEmpty()) {
			g.centeredText(font, "No quests loaded", x0 + w / 2, y0 + h / 2 - 4, t.text());
			super.extractRenderState(g, mouseX, mouseY, partialTick);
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
		int leftWidth = Math.max(80, w * 27 / 100);
		int midWidth = Math.max(90, w * 29 / 100);
		// Every column keeps room for its scroll bar on the right; the search box sits above the quests.
		columns[LINES] = new Area(x0 + PAD, top, x0 + PAD + leftWidth - BAR - 1, bottom);
		int midX = x0 + PAD + leftWidth + 7;
		search.setX(midX);
		search.setY(top);
		search.setWidth(midWidth);
		columns[QUESTS] = new Area(midX, top + SEARCH_HEIGHT + 6, midX + midWidth - BAR - 1, bottom);
		columns[DETAIL] = new Area(midX + midWidth + 7, top, x0 + w - PAD - BAR - 1, bottom);
		divider(g, t, x0 + PAD + leftWidth + 3, top, bottom);
		divider(g, t, midX + midWidth + 3, top, bottom);

		drawLines(g, t, book, progress);
		if (!search.getValue().isBlank()) {
			drawResults(g, t, book, progress, search.getValue().trim().toLowerCase(Locale.ROOT));
		} else {
			line.ifPresent(l -> drawQuests(g, t, book, progress, l));
		}
		Optional<Quest> quest = Optional.ofNullable(selectedQuest).flatMap(book::quest);
		quest.ifPresent(q -> drawDetail(g, t, book, progress, q));

		super.extractRenderState(g, mouseX, mouseY, partialTick);
	}

	private void drawHeader(GuiGraphicsExtractor g, JournalTheme t, Optional<QuestBook.Line> line,
			QuestProgress progress, int x0, int y0, int w) {
		// The title is shown by the tabs; the line's progress sits on the right, level with them.
		line.ifPresent(l -> {
			long done = l.data().quests().stream().filter(q -> progress.isDone(q.id())).count();
			String summary = done + " / " + l.data().quests().size() + " complete";
			g.text(font, summary, x0 + w - PAD - font.width(summary), y0 + PAD + 5, t.secondary(), false);
		});
	}

	private void drawLines(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, QuestProgress progress) {
		Area area = columns[LINES];
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(LINES);
		String group = null;

		for (QuestBook.Line line : book.lines()) {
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
			long done = line.data().quests().stream().filter(q -> progress.isDone(q.id())).count();
			String sub = unlocked ? done + " / " + line.data().quests().size() : "Locked";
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
			y = paragraph(g, "Locked. Finish first: " + titles(book, line.data().requires()),
				area.x0() + 2, y + 2, area.width() - 4, t.locked()) + 6;
		}

		List<Quest> mains = line.data().quests().stream().filter(Quest::isMain).toList();
		List<Quest> sides = line.data().quests().stream().filter(q -> !q.isMain()).toList();
		g.text(font, "Main quests", area.x0() + 2, y + 2, t.secondary(), false);
		y += 13;
		for (int i = 0; i < mains.size(); i++) {
			y = questRow(g, t, line, progress, mains.get(i), String.valueOf(i + 1), area, y);
		}
		if (!sides.isEmpty()) {
			g.text(font, "Side quests", area.x0() + 2, y + 6, t.secondary(), false);
			y += 17;
			for (Quest side : sides) {
				y = questRow(g, t, line, progress, side, "-", area, y);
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
		for (QuestBook.Line line : book.lines()) {
			for (Quest quest : line.data().quests()) {
				if (quest.title().toLowerCase(Locale.ROOT).contains(query)
						|| quest.summary().toLowerCase(Locale.ROOT).contains(query)) {
					if (count == 0) {
						g.text(font, "Results", area.x0() + 2, y + 2, t.secondary(), false);
						y += 13;
					}
					y = questRow(g, t, line, progress, quest, "-", area, y);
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

	private int questRow(GuiGraphicsExtractor g, JournalTheme t, QuestBook.Line line, QuestProgress progress,
			Quest quest, String marker, Area area, int y) {
		boolean done = progress.isDone(quest.id());
		boolean open = Unlocks.isAvailable(line, quest, progress);
		boolean tracked = ClientQuests.tracking().isTracked(quest.id());

		if (quest.id().equals(selectedQuest)) {
			selectedRow(g, t, area.x0(), y, area.width(), QUEST_ROW);
		}
		if (tracked) {
			trackedMarker(g, area.x0() + 2, y + 4, t.accent());
		}
		g.text(font, marker, area.x0() + 7, y + 3, t.secondary(), false);

		String right = "";
		if (open) {
			right = ClientQuests.status(quest.id()).filter(s -> s.target() > 1)
				.map(s -> s.current() + "/" + s.target()).orElse("");
		}
		int rightWidth = done || !open ? 10 : font.width(right) + 4;
		g.text(font, Text.fit(font, quest.title(), area.width() - 20 - rightWidth), area.x0() + 18, y + 3,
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

	private void drawDetail(GuiGraphicsExtractor g, JournalTheme t, QuestBook book, QuestProgress progress, Quest quest) {
		Area column = columns[DETAIL];
		Optional<QuestBook.Line> line = book.lineFor(quest.id());
		boolean done = progress.isDone(quest.id());
		boolean open = line.map(l -> Unlocks.isAvailable(l, quest, progress)).orElse(false);

		// The Track button stays visible at the bottom; the text above it scrolls.
		int buttonHeight = open ? TRACK_BUTTON_HEIGHT + 4 : 0;
		Area area = new Area(column.x0(), column.y0(), column.x1(), column.y1() - buttonHeight);
		int x = area.x0() + 2;
		int width = area.width() - 4;

		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(DETAIL);

		// Icon, title, kind
		sunken(g, x, y, 22, 22, t);
		g.item(new ItemStack(quest.icon()), x + 3, y + 3);
		int titleBottom = paragraph(g, quest.title(), x + 27, y + 1, width - 27, t.accent());
		g.text(font, kindLabel(line, quest), x + 27, titleBottom + 1, t.secondary(), false);
		y = Math.max(y + 22, titleBottom + 10) + 6;

		// Status box
		y = statusBox(g, t, book, quest, line, done, open, x, y, width) + 6;

		// Tools or items the quest needs that the player doesn't carry right now.
		if (open && !done) {
			List<Quest.Need> missing = QuestNeeds.missing(quest);
			if (!missing.isEmpty()) {
				String needs = "You still need: " + String.join(", ", missing.stream().map(Quest.Need::label).toList());
				y = paragraph(g, needs, x, y, width, t.warning()) + 6;
			}
		}

		// The items, mobs and places of this quest in the Discoveries tab, one click away.
		List<QuestLinks.Link> links = QuestLinks.of(quest);
		if (!links.isEmpty()) {
			g.text(font, "Look it up in Discoveries", x, y, t.heading(), false);
			y = linkIcons(g, t, links, x, y + 11, width, area) + 6;
		}

		if (quest.recommendedBefore().isPresent()) {
			String target = quest.recommendedBefore().flatMap(book::quest).map(Quest::title).orElse("");
			y = paragraph(g, "Recommended before: " + target, x, y, width, t.secondary()) + 6;
		}
		if (quest.where().isPresent()) {
			g.text(font, "Where to find", x, y, t.heading(), false);
			y = insetText(g, t, quest.where().get(), x, y + 11, width) + 6;
		}
		if (quest.warning().isPresent()) {
			y = warningBox(g, t, quest.warning().get(), x, y, width) + 6;
		}
		y = paragraph(g, quest.text(), x, y, width, t.text());

		g.disableScissor();
		setContentHeight(DETAIL, y + bars.offset(DETAIL) - area.y0() + 2, area.height());
		bars.draw(g, t, DETAIL, area.x1() + 1, area.y0(), area.y1());

		if (open) {
			boolean tracked = ClientQuests.tracking().isTracked(quest.id());
			trackButton.setX(column.x0());
			trackButton.setY(column.y1() - TRACK_BUTTON_HEIGHT);
			trackButton.setWidth(column.width());
			trackButton.setMessage(Component.literal(tracked ? "Stop tracking" : "Track quest"));
			trackButton.visible = true;
			trackButtonQuest = quest.id();
		}
	}

	private String kindLabel(Optional<QuestBook.Line> line, Quest quest) {
		String kind;
		if (quest.isMain()) {
			List<Quest> mains = line.map(l -> l.data().quests().stream().filter(Quest::isMain).toList()).orElse(List.of());
			kind = "Main quest " + (mains.indexOf(quest) + 1) + " of " + mains.size();
		} else {
			kind = "Side quest";
		}
		return quest.milestone() ? kind + " - Milestone" : kind;
	}

	/** Slots with the linked entries' icons; hover shows the name, a click opens the entry. */
	private int linkIcons(GuiGraphicsExtractor g, JournalTheme t, List<QuestLinks.Link> links, int x, int y, int width,
			Area area) {
		int size = 18;
		int perLine = Math.max(1, width / size);
		for (int i = 0; i < links.size(); i++) {
			QuestLinks.Link link = links.get(i);
			int ix = x + (i % perLine) * size;
			int iy = y + (i / perLine) * size;
			sunken(g, ix, iy, size, size, t);
			g.item(new ItemStack(link.icon()), ix + 1, iy + 1);
			if (mouseX >= ix && mouseX < ix + size && mouseY >= iy && mouseY < iy + size && area.contains(mouseX, mouseY)) {
				g.setTooltipForNextFrame(font, link.name(), mouseX, mouseY);
			}
			String key = link.key();
			addHit(area, ix, iy, ix + size, iy + size, () -> minecraft.setScreenAndShow(DiscoveriesScreen.openAt(key)));
		}
		return y + ((links.size() + perLine - 1) / perLine) * size;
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
			List<String> needed = new ArrayList<>(quest.requires());
			line.ifPresent(l -> needed.addAll(0, l.data().requires()));
			needed.removeIf(ClientQuests.progress()::isDone);
			lines = Text.wrap(font, "Locked. Finish first: " + titles(book, needed), width - 8);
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
			g.fill(x + 4, ty + 2, barRight, ty + 5, t.insetDark());
			g.fill(x + 4, ty + 2, filled, ty + 5, 0xFF6FD23A);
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
		g.outline(x, y, width, height, t.warning());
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

	private static String titles(QuestBook book, List<String> ids) {
		return String.join(", ", ids.stream().map(id -> book.quest(id).map(Quest::title).orElse(id)).toList());
	}

	// ------------------------------------------------------------------ shapes

	static void raised(GuiGraphicsExtractor g, int x, int y, int w, int h, int fill, int light, int dark) {
		g.fill(x, y, x + w, y + h, fill);
		g.fill(x, y, x + w - 1, y + 1, light);
		g.fill(x, y, x + 1, y + h - 1, light);
		g.fill(x + 1, y + h - 1, x + w, y + h, dark);
		g.fill(x + w - 1, y + 1, x + w, y + h, dark);
	}

	/** Sunken box like an inventory slot: dark top-left edge, light bottom-right edge. */
	static void sunken(GuiGraphicsExtractor g, int x, int y, int w, int h, JournalTheme t) {
		raised(g, x, y, w, h, t.inset(), t.insetDark(), t.insetLight());
	}

	static void divider(GuiGraphicsExtractor g, JournalTheme t, int x, int top, int bottom) {
		g.fill(x, top, x + 1, bottom, t.insetDark());
		g.fill(x + 1, top, x + 2, bottom, t.insetLight());
	}

	static void selectedRow(GuiGraphicsExtractor g, JournalTheme t, int x, int y, int w, int h) {
		g.fill(x, y, x + w, y + h, t.selected());
		g.outline(x, y, w, h, 0xFFFFFFFF);
	}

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

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		// Use the named constant: 26.3 numbers mouse buttons differently than older versions (left is not 0).
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			if (bars.click(event.x(), event.y())) {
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
		return bars.drag(event.y()) || super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		return bars.release() || super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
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
