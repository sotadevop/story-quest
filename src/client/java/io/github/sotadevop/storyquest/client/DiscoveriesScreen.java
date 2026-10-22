package io.github.sotadevop.storyquest.client;

import static io.github.sotadevop.storyquest.client.QuestJournalScreen.divider;
import static io.github.sotadevop.storyquest.client.QuestJournalScreen.raised;
import static io.github.sotadevop.storyquest.client.QuestJournalScreen.selectedRow;
import static io.github.sotadevop.storyquest.client.QuestJournalScreen.sunken;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.sotadevop.storyquest.discovery.Category;
import io.github.sotadevop.storyquest.discovery.Discoveries;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The Discoveries tab: categories on the left, the entries of a category in the middle (with a
 * search box), and the selected entry on the right. Locked entries show "???" and a greyed icon;
 * their hint comes from the server, which also decides what counts as unlocked.
 */
public final class DiscoveriesScreen extends Screen {

	private static final int PAD = JournalTabs.PAD;
	private static final int HEADER = JournalTabs.HEADER;
	private static final int CATEGORY_ROW = 24;
	private static final int ENTRY_ROW = 18;
	private static final int ICON = 18;
	private static final int SEARCH_HEIGHT = 16;
	private static final int SCROLL_STEP = 12;
	/** Scroll bar width, and the smallest the thumb gets so it stays easy to grab in the long item list. */
	private static final int BAR = 6;
	private static final int MIN_THUMB = 12;
	private static final int OUTLINE = 0xFF000000;

	private static final int CATEGORIES = 0;
	private static final int ENTRIES = 1;
	private static final int DETAIL = 2;

	private record Hit(int x0, int y0, int x1, int y1, Runnable action) {
		boolean contains(double x, double y) {
			return x >= x0 && x < x1 && y >= y0 && y < y1;
		}
	}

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

	/** Remembered while the game runs, so reopening the tab shows the same place. */
	private static Category category = Category.STRUCTURE;
	private static String selected;

	private final int[] scroll = new int[3];
	private final int[] maxScroll = new int[3];
	private final Area[] columns = new Area[3];
	/** Scroll bar tracks of the entry list and the detail column (null when nothing to scroll). */
	private final Area[] bars = new Area[3];
	private int dragging = -1;
	private double dragOffset;
	private final List<Hit> hits = new ArrayList<>();
	private EditBox search;

	public DiscoveriesScreen() {
		super(Component.literal("Discoveries"));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		JournalTabs.Panel panel = JournalTabs.panel(width, height);
		for (Button tab : JournalTabs.create(panel, false)) {
			addRenderableWidget(tab);
		}
		search = addRenderableWidget(new EditBox(font, 0, 0, 100, SEARCH_HEIGHT, Component.literal("Search")));
		search.setHint(Component.literal("Search..."));
		search.setResponder(text -> scroll[ENTRIES] = 0);
	}

	// ------------------------------------------------------------------ drawing

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		hits.clear();
		JournalTheme t = JournalTheme.current();
		Discoveries found = ClientDiscoveries.discoveries();

		JournalTabs.Panel panel = JournalTabs.panel(width, height);
		int x0 = panel.x();
		int y0 = panel.y();
		int w = panel.w();
		int h = panel.h();
		g.outline(x0 - 1, y0 - 1, w + 2, h + 2, OUTLINE);
		raised(g, x0, y0, w, h, t.panel(), t.panelLight(), t.panelDark());

		int totalAll = 0;
		int foundAll = 0;
		for (Category c : Category.values()) {
			totalAll += ClientDiscoveries.total(c);
			foundAll += ClientDiscoveries.unlocked(c);
		}
		String summary = foundAll + " / " + totalAll + " discovered";
		g.text(font, summary, x0 + w - PAD - font.width(summary), y0 + PAD + 5, t.secondary(), false);

		int top = y0 + PAD + HEADER;
		int bottom = y0 + h - PAD;
		int leftWidth = Math.max(80, w * 24 / 100);
		int midWidth = Math.max(90, w * 30 / 100);
		columns[CATEGORIES] = new Area(x0 + PAD, top, x0 + PAD + leftWidth, bottom);
		int midX = columns[CATEGORIES].x1() + 7;
		search.setX(midX);
		search.setY(top);
		search.setWidth(midWidth);
		// Both scrolling columns keep room for a scroll bar on their right edge.
		columns[ENTRIES] = new Area(midX, top + SEARCH_HEIGHT + 4, midX + midWidth - BAR - 1, bottom);
		columns[DETAIL] = new Area(midX + midWidth + 7, top, x0 + w - PAD - BAR - 1, bottom);
		divider(g, t, columns[CATEGORIES].x1() + 3, top, bottom);
		divider(g, t, columns[ENTRIES].x1() + 3, top, bottom);

		drawCategories(g, t);
		List<ClientDiscoveries.ListEntry> entries = visibleEntries(found);
		drawEntries(g, t, entries, found);
		if (selected != null && Category.ofKey(selected).orElse(null) == category) {
			drawDetail(g, t, found, mouseX, mouseY);
		} else {
			g.text(font, "Select an entry", columns[DETAIL].x0() + 2, columns[DETAIL].y0() + 2, t.secondary(), false);
		}

		super.extractRenderState(g, mouseX, mouseY, partialTick);
	}

	private void drawCategories(GuiGraphicsExtractor g, JournalTheme t) {
		Area area = columns[CATEGORIES];
		int y = area.y0();
		for (Category c : Category.values()) {
			if (c == category) {
				selectedRow(g, t, area.x0(), y, area.width(), CATEGORY_ROW);
			}
			sunken(g, area.x0() + 2, y + 2, 20, 20, t);
			g.item(new ItemStack(categoryIcon(c)), area.x0() + 4, y + 4);
			g.text(font, c.title(), area.x0() + 26, y + 3, t.text(), false);
			g.text(font, ClientDiscoveries.unlocked(c) + " / " + ClientDiscoveries.total(c), area.x0() + 26, y + 13, t.secondary(), false);
			Category target = c;
			addHit(area, area.x0(), y, area.x1(), y + CATEGORY_ROW, () -> {
				category = target;
				scroll[ENTRIES] = 0;
				scroll[DETAIL] = 0;
				search.setValue("");
			});
			y += CATEGORY_ROW + 2;
		}
	}

	private static Item categoryIcon(Category c) {
		return switch (c) {
			case STRUCTURE -> Items.MOSSY_STONE_BRICKS;
			case BIOME -> Items.GRASS_BLOCK;
			case MOB -> Items.ZOMBIE_HEAD;
			case ITEM -> Items.CHEST;
		};
	}

	/**
	 * The current category, filtered by the search box. Searching only matches unlocked entries,
	 * otherwise typing a name would reveal whether something you haven't found exists.
	 */
	private List<ClientDiscoveries.ListEntry> visibleEntries(Discoveries found) {
		String query = search.getValue().trim().toLowerCase(Locale.ROOT);
		List<ClientDiscoveries.ListEntry> all = ClientDiscoveries.list(category);
		if (query.isEmpty()) {
			return all;
		}
		List<ClientDiscoveries.ListEntry> out = new ArrayList<>();
		for (ClientDiscoveries.ListEntry entry : all) {
			if (found.has(entry.key()) && entry.name().getString().toLowerCase(Locale.ROOT).contains(query)) {
				out.add(entry);
			}
		}
		return out;
	}

	private void drawEntries(GuiGraphicsExtractor g, JournalTheme t, List<ClientDiscoveries.ListEntry> entries, Discoveries found) {
		Area area = columns[ENTRIES];
		// Only the rows that are on screen are drawn; the item list has over 1,500 entries.
		int first = Math.max(0, scroll[ENTRIES] / ENTRY_ROW);
		int visible = area.height() / ENTRY_ROW + 2;
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		for (int i = first; i < Math.min(entries.size(), first + visible); i++) {
			ClientDiscoveries.ListEntry entry = entries.get(i);
			int y = area.y0() + i * ENTRY_ROW - scroll[ENTRIES];
			boolean unlocked = found.has(entry.key());
			if (entry.key().equals(selected)) {
				selectedRow(g, t, area.x0(), y, area.width(), ENTRY_ROW);
			}
			icon(g, t, entry.icon(), area.x0() + 1, y + 1, unlocked);
			String name = unlocked ? entry.name().getString() : "???";
			g.text(font, Text.fit(font, name, area.width() - 22), area.x0() + 20, y + 5,
				unlocked ? t.text() : t.locked(), false);
			addHit(area, area.x0(), y, area.x1(), y + ENTRY_ROW, () -> select(entry.key()));
		}
		if (entries.isEmpty()) {
			g.text(font, "Nothing found", area.x0() + 2, area.y0() + 2, t.secondary(), false);
		}
		g.disableScissor();
		maxScroll[ENTRIES] = Math.max(0, entries.size() * ENTRY_ROW - area.height());
		scroll[ENTRIES] = Math.clamp(scroll[ENTRIES], 0, maxScroll[ENTRIES]);
		scrollBar(g, t, ENTRIES);
	}

	private void select(String key) {
		selected = key;
		scroll[DETAIL] = 0;
	}

	/** Item icon; locked ones are covered with the slot color so only a dim shape shows through. */
	private void icon(GuiGraphicsExtractor g, JournalTheme t, Item item, int x, int y, boolean unlocked) {
		g.item(new ItemStack(item), x, y);
		if (!unlocked) {
			g.fill(x, y, x + 16, y + 16, (t.inset() & 0x00FFFFFF) | 0xD0000000);
		}
	}

	private void drawDetail(GuiGraphicsExtractor g, JournalTheme t, Discoveries found, int mouseX, int mouseY) {
		Area area = columns[DETAIL];
		boolean unlocked = found.has(selected);
		ClientDiscoveries.ListEntry entry = ClientDiscoveries.list(category).stream()
			.filter(e -> e.key().equals(selected)).findFirst().orElse(null);
		if (entry == null) {
			return;
		}
		int x = area.x0() + 2;
		int width = area.width() - 4;
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - scroll[DETAIL];

		sunken(g, x, y, 22, 22, t);
		icon(g, t, entry.icon(), x + 3, y + 3, unlocked);
		g.text(font, Text.fit(font, unlocked ? entry.name().getString() : "???", width - 28), x + 27, y + 2, t.accent(), false);
		g.text(font, singular(category) + (unlocked ? "" : " - not discovered yet"), x + 27, y + 13, t.secondary(), false);
		y += 30;

		DiscoveryPayloads.Info info = ClientDiscoveries.info(selected);
		if (info == null) {
			g.text(font, "Loading...", x, y, t.secondary(), false);
			y += 12;
		} else {
			for (DiscoveryPayloads.Section section : info.sections()) {
				y = section(g, t, section, x, y, width, area, mouseX, mouseY) + 8;
			}
		}
		g.disableScissor();
		maxScroll[DETAIL] = Math.max(0, y + scroll[DETAIL] - area.y1());
		scroll[DETAIL] = Math.clamp(scroll[DETAIL], 0, maxScroll[DETAIL]);
		scrollBar(g, t, DETAIL);
	}

	private static String singular(Category c) {
		return switch (c) {
			case STRUCTURE -> "Structure";
			case BIOME -> "Biome";
			case MOB -> "Mob";
			case ITEM -> "Item";
		};
	}

	private int section(GuiGraphicsExtractor g, JournalTheme t, DiscoveryPayloads.Section section, int x, int y,
			int width, Area area, int mouseX, int mouseY) {
		int start = y;
		int inner = section.warning() ? 4 : 0;
		int titleColor = section.warning() ? t.warning() : t.heading();
		g.text(font, section.title(), x + inner, y + inner, titleColor, false);
		y += 11 + inner;

		if (!section.text().getString().isEmpty()) {
			for (FormattedCharSequence line : font.split(section.text(), Math.max(40, width - 2 * inner))) {
				g.text(font, line, x + inner, y, t.text(), false);
				y += 10;
			}
		}
		for (DiscoveryPayloads.Row row : section.rows()) {
			y = row(g, t, row, x + inner, y, width - 2 * inner, area, mouseX, mouseY);
		}
		if (section.warning()) {
			g.outline(x, start, width, y - start + 3, t.warning());
			y += 3;
		}
		return y;
	}

	/** Icons wrap into lines; the label follows below them. Icons link to the item's own entry. */
	private int row(GuiGraphicsExtractor g, JournalTheme t, DiscoveryPayloads.Row row, int x, int y, int width,
			Area area, int mouseX, int mouseY) {
		if (!row.icons().isEmpty()) {
			int perLine = Math.max(1, width / ICON);
			int i = 0;
			for (DiscoveryPayloads.Icon icon : row.icons()) {
				int ix = x + (i % perLine) * ICON;
				int iy = y + (i / perLine) * ICON;
				ItemStack stack = new ItemStack(icon.item(), Math.max(1, icon.count()));
				sunken(g, ix, iy, ICON, ICON, t);
				g.item(stack, ix + 1, iy + 1);
				if (icon.count() > 1) {
					g.itemDecorations(font, stack, ix + 1, iy + 1);
				}
				boolean hover = mouseX >= ix && mouseX < ix + ICON && mouseY >= iy && mouseY < iy + ICON && area.contains(mouseX, mouseY);
				if (hover) {
					g.setTooltipForNextFrame(font, stack, mouseX, mouseY);
				}
				String key = Category.ITEM.key(BuiltInRegistries.ITEM.getKey(icon.item()).toString());
				addHit(area, ix, iy, ix + ICON, iy + ICON, () -> {
					category = Category.ITEM;
					search.setValue("");
					select(key);
					scrollTo(key);
				});
				i++;
			}
			y += ((row.icons().size() + perLine - 1) / perLine) * ICON + 2;
		}
		if (!row.label().getString().isEmpty()) {
			String bullet = row.icons().isEmpty() ? "- " : "";
			for (FormattedCharSequence line : font.split(Component.literal(bullet).append(row.label()), Math.max(40, width))) {
				g.text(font, line, x, y, t.text(), false);
				y += 10;
			}
		}
		return y + 2;
	}

	/** After jumping to an item from an icon, scroll the list so the item is visible. */
	private void scrollTo(String key) {
		List<ClientDiscoveries.ListEntry> all = ClientDiscoveries.list(Category.ITEM);
		for (int i = 0; i < all.size(); i++) {
			if (all.get(i).key().equals(key)) {
				scroll[ENTRIES] = Math.max(0, i * ENTRY_ROW - ENTRY_ROW * 3);
				return;
			}
		}
	}

	// ------------------------------------------------------------------ scroll bars

	/** A vanilla-style bar: sunken track, raised thumb sized to how much of the column is visible. */
	private void scrollBar(GuiGraphicsExtractor g, JournalTheme t, int column) {
		Area area = columns[column];
		if (maxScroll[column] <= 0) {
			bars[column] = null;
			return;
		}
		Area track = new Area(area.x1() + 1, area.y0(), area.x1() + 1 + BAR, area.y1());
		bars[column] = track;
		sunken(g, track.x0(), track.y0(), BAR, track.height(), t);
		int thumb = thumbHeight(column);
		int thumbY = thumbY(column, thumb);
		raised(g, track.x0(), thumbY, BAR, thumb, t.panel(), t.panelLight(), t.panelDark());
	}

	private int thumbHeight(int column) {
		int view = columns[column].height();
		int content = view + maxScroll[column];
		return Math.clamp((long) view * view / content, MIN_THUMB, view);
	}

	private int thumbY(int column, int thumb) {
		Area track = bars[column];
		return track.y0() + (int) ((long) (track.height() - thumb) * scroll[column] / maxScroll[column]);
	}

	/** Moves the thumb so its top (minus where it was grabbed) is at mouse y. */
	private void dragTo(int column, double mouseY) {
		Area track = bars[column];
		if (track == null) {
			return;
		}
		int thumb = thumbHeight(column);
		double free = track.height() - thumb;
		double ratio = free <= 0 ? 0 : (mouseY - dragOffset - track.y0()) / free;
		scroll[column] = Math.clamp(Math.round(ratio * maxScroll[column]), 0, maxScroll[column]);
	}

	// ------------------------------------------------------------------ input

	private void addHit(Area area, int x0, int y0, int x1, int y1, Runnable action) {
		int top = Math.max(y0, area.y0());
		int bottom = Math.min(y1, area.y1());
		if (top < bottom) {
			hits.add(new Hit(x0, top, x1, bottom, action));
		}
	}

	@Override
	public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
		if (super.mouseClicked(event, doubleClick)) {
			return true; // tabs and the search box first
		}
		if (event.button() == InputConstants.MOUSE_BUTTON_LEFT) {
			for (int column = 0; column < bars.length; column++) {
				Area track = bars[column];
				if (track != null && track.contains(event.x(), event.y())) {
					int thumb = thumbHeight(column);
					int thumbY = thumbY(column, thumb);
					// Grabbing the thumb keeps its offset; clicking the track centers the thumb there.
					dragOffset = event.y() >= thumbY && event.y() < thumbY + thumb ? event.y() - thumbY : thumb / 2.0;
					dragging = column;
					dragTo(column, event.y());
					return true;
				}
			}
			for (Hit hit : List.copyOf(hits)) {
				if (hit.contains(event.x(), event.y())) {
					hit.action().run();
					return true;
				}
			}
		}
		return false;
	}

	@Override
	public boolean mouseDragged(MouseButtonEvent event, double dragX, double dragY) {
		if (dragging >= 0) {
			dragTo(dragging, event.y());
			return true;
		}
		return super.mouseDragged(event, dragX, dragY);
	}

	@Override
	public boolean mouseReleased(MouseButtonEvent event) {
		if (dragging >= 0) {
			dragging = -1;
			return true;
		}
		return super.mouseReleased(event);
	}

	@Override
	public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
		for (int i = 0; i < columns.length; i++) {
			boolean over = columns[i] != null && columns[i].contains(mouseX, mouseY)
				|| bars[i] != null && bars[i].contains(mouseX, mouseY);
			if (over) {
				int step = i == ENTRIES ? ENTRY_ROW * 3 : SCROLL_STEP;
				scroll[i] = Math.clamp(scroll[i] - (int) Math.round(scrollY * step), 0, maxScroll[i]);
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		// J closes the journal, except while typing in the search box.
		if (!search.isFocused() && event.key() == KeyMappingHelper.getBoundKeyOf(JournalKey.KEY).getValue()) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}
}
