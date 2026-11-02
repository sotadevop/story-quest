package io.github.sotadevop.storyquest.client;

import static io.github.sotadevop.storyquest.client.Ui.divider;
import static io.github.sotadevop.storyquest.client.Ui.selectedRow;
import static io.github.sotadevop.storyquest.client.Ui.sunken;

import com.mojang.blaze3d.platform.InputConstants;
import io.github.sotadevop.storyquest.discovery.Category;
import io.github.sotadevop.storyquest.discovery.Discoveries;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import io.github.sotadevop.storyquest.quest.Quest;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.ChatFormatting;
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
 * search box), and the selected entry on the right. Entries you haven't found yet keep their name
 * but show a greyed icon and "Not found yet"; the server sends them everything that gets you there.
 */
public final class DiscoveriesScreen extends Screen {

	private static final int PAD = JournalTabs.PAD;
	private static final int HEADER = JournalTabs.HEADER;
	private static final int CATEGORY_ROW = 24;
	private static final int ENTRY_ROW = 18;
	private static final int ICON = 18;
	private static final int SEARCH_HEIGHT = 16;
	private static final int SCROLL_STEP = 12;
	private static final int BAR = ScrollBars.WIDTH;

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

	private final ScrollBars bars = new ScrollBars(3);
	private final Area[] columns = new Area[3];
	/** Icon rows the player expanded with "Show all", by entry key + position. */
	private final Set<String> expanded = new HashSet<>();
	private final List<Hit> hits = new ArrayList<>();
	private EditBox search;
	private Button[] tabs;

	/** An entry to scroll the list to once its height is known (after a jump from elsewhere). */
	private String pendingScroll;

	public DiscoveriesScreen() {
		super(Component.literal("Discoveries"));
	}

	/** Opens the tab on one entry, e.g. from a quest. */
	public static DiscoveriesScreen openAt(String key) {
		Category.ofKey(key).ifPresent(c -> category = c);
		selected = key;
		DiscoveriesScreen screen = new DiscoveriesScreen();
		screen.pendingScroll = key;
		return screen;
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	@Override
	protected void init() {
		JournalTabs.Panel panel = JournalTabs.panel(width, height);
		tabs = JournalTabs.create(panel, JournalTabs.DISCOVERIES);
		for (Button tab : tabs) {
			addRenderableWidget(tab);
		}
		search = addRenderableWidget(new EditBox(font, 0, 0, 100, SEARCH_HEIGHT, Component.literal("Search")));
		search.setHint(Component.literal("Search..."));
		search.setResponder(text -> bars.reset(ENTRIES));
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
		Ui.panel(g, x0, y0, w, h, t);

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
		Ui.searchBox(g, search, t, midX, top, midWidth, SEARCH_HEIGHT);
		// Both scrolling columns keep room for a scroll bar on their right edge.
		columns[ENTRIES] = new Area(midX, top + SEARCH_HEIGHT + 6, midX + midWidth - BAR - 1, bottom);
		columns[DETAIL] = new Area(midX + midWidth + 7, top, x0 + w - PAD - BAR - 1, bottom);
		divider(g, t, columns[CATEGORIES].x1() + 3, top, bottom);
		// The divider sits right of the scroll bar, not at the list edge (the bar lives between them).
		divider(g, t, midX + midWidth + 3, top, bottom);

		drawCategories(g, t);
		List<ClientDiscoveries.ListEntry> entries = visibleEntries(found);
		drawEntries(g, t, entries, found);
		if (selected != null && Category.ofKey(selected).orElse(null) == category) {
			drawDetail(g, t, found, mouseX, mouseY);
		} else {
			g.text(font, "Select an entry", columns[DETAIL].x0() + 2, columns[DETAIL].y0() + 2, t.secondary(), false);
		}

		super.extractRenderState(g, mouseX, mouseY, partialTick);
		for (Button tab : tabs) {
			Ui.modernButton(g, font, tab, t);
		}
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
				bars.reset(ENTRIES);
				bars.reset(DETAIL);
				search.setValue("");
			});
			y += CATEGORY_ROW + 2;
		}
	}

	private static Item categoryIcon(Category c) {
		return switch (c) {
			case STRUCTURE -> Items.MOSSY_STONE_BRICKS;
			case BIOME -> Items.GRASS_BLOCK;
			case FEATURE -> Items.DEEPSLATE;
			case MOB -> Items.ZOMBIE_HEAD;
			case ITEM -> Items.CHEST;
			case ENCHANTMENT -> Items.ENCHANTED_BOOK;
			case EFFECT -> Items.POTION;
		};
	}

	/** The current category, filtered by the search box (found or not). */
	private List<ClientDiscoveries.ListEntry> visibleEntries(Discoveries found) {
		String query = search.getValue().trim().toLowerCase(Locale.ROOT);
		List<ClientDiscoveries.ListEntry> all = ClientDiscoveries.list(category);
		if (query.isEmpty()) {
			return all;
		}
		List<ClientDiscoveries.ListEntry> out = new ArrayList<>();
		for (ClientDiscoveries.ListEntry entry : all) {
			if (entry.name().getString().toLowerCase(Locale.ROOT).contains(query)) {
				out.add(entry);
			}
		}
		return out;
	}

	private void drawEntries(GuiGraphicsExtractor g, JournalTheme t, List<ClientDiscoveries.ListEntry> entries, Discoveries found) {
		Area area = columns[ENTRIES];
		// Only the rows that are on screen are drawn; the item list has over 1,500 entries.
		int first = Math.max(0, bars.offset(ENTRIES) / ENTRY_ROW);
		int visible = area.height() / ENTRY_ROW + 2;
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		for (int i = first; i < Math.min(entries.size(), first + visible); i++) {
			ClientDiscoveries.ListEntry entry = entries.get(i);
			int y = area.y0() + i * ENTRY_ROW - bars.offset(ENTRIES);
			boolean unlocked = found.has(entry.key());
			if (entry.key().equals(selected)) {
				selectedRow(g, t, area.x0(), y, area.width(), ENTRY_ROW);
			}
			icon(g, t, entry.icon(), area.x0() + 1, y + 1, unlocked);
			String name = entry.name().getString();
			g.text(font, Text.fit(font, name, area.width() - 22), area.x0() + 20, y + 5,
				unlocked ? t.text() : t.locked(), false);
			addHit(area, area.x0(), y, area.x1(), y + ENTRY_ROW, () -> select(entry.key()));
		}
		if (entries.isEmpty()) {
			g.text(font, "Nothing found", area.x0() + 2, area.y0() + 2, t.secondary(), false);
		}
		g.disableScissor();
		bars.content(ENTRIES, entries.size() * ENTRY_ROW, area.height());
		if (pendingScroll != null) {
			for (int i = 0; i < entries.size(); i++) {
				if (entries.get(i).key().equals(pendingScroll)) {
					bars.set(ENTRIES, i * ENTRY_ROW - ENTRY_ROW * 3);
				}
			}
			pendingScroll = null;
		}
		bars.draw(g, t, ENTRIES, area.x1() + 1, area.y0(), area.y1());
	}

	private void select(String key) {
		selected = key;
		bars.reset(DETAIL);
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
		int y = area.y0() - bars.offset(DETAIL);

		sunken(g, x, y, 22, 22, t);
		icon(g, t, entry.icon(), x + 3, y + 3, unlocked);
		g.text(font, Text.fit(font, entry.name().getString(), width - 28), x + 27, y + 2, unlocked ? t.accent() : t.locked(), false);
		g.text(font, singular(category) + (unlocked ? "" : " - Not found yet"), x + 27, y + 13, unlocked ? t.secondary() : t.warning(), false);
		y += 30;

		DiscoveryPayloads.Info info = ClientDiscoveries.info(selected);
		if (info == null) {
			g.text(font, "Loading...", x, y, t.secondary(), false);
			y += 12;
		} else {
			for (int i = 0; i < info.sections().size(); i++) {
				y = section(g, t, info.sections().get(i), selected + "#" + i, x, y, width, area, mouseX, mouseY) + 8;
			}
		}
		y = locator(g, t, x, y, width, area, mouseX, mouseY);
		y = relatedQuests(g, t, x, y, width, area, mouseX, mouseY);
		g.disableScissor();
		bars.content(DETAIL, y + bars.offset(DETAIL) - area.y0(), area.height());
		bars.draw(g, t, DETAIL, area.x1() + 1, area.y0(), area.y1());
	}

	/** "Locate nearest" for structures and biomes, when turned on in the settings. */
	private int locator(GuiGraphicsExtractor g, JournalTheme t, int x, int y, int width, Area area, int mouseX, int mouseY) {
		if (!ClientConfig.locator() || (category != Category.STRUCTURE && category != Category.BIOME)) {
			return y;
		}
		String key = selected;
		g.text(font, "Locator", x, y, t.heading(), false);
		y += 12;
		String label = ClientDiscoveries.isLocating(key) ? "Searching..." : "Locate nearest";
		boolean hover = mouseX >= x && mouseX < x + font.width(label) && mouseY >= y && mouseY < y + 10 && area.contains(mouseX, mouseY);
		g.text(font, label, x, y, hover ? t.heading() : t.accent(), false);
		addHit(area, x, y, x + font.width(label), y + 10, () -> ClientDiscoveries.locate(key));
		y += 12;
		Optional<ClientDiscoveries.Location> location = ClientDiscoveries.location(key);
		if (location.isPresent()) {
			DiscoveryPayloads.Located answer = location.get().answer();
			String text;
			if (answer.found()) {
				double dx = answer.x() - location.get().fromX();
				double dz = answer.z() - location.get().fromZ();
				long distance = Math.round(Math.sqrt(dx * dx + dz * dz));
				text = "About " + distance + " blocks " + direction(dx, dz) + ", at x " + answer.x() + ", z " + answer.z()
					+ " (seen from where you stood when you searched).";
			} else {
				text = answer.message();
			}
			for (FormattedCharSequence line : font.split(Component.literal(text), Math.max(40, width))) {
				g.text(font, line, x, y, t.text(), false);
				y += 10;
			}
		}
		return y + 6;
	}

	/** Compass direction of an offset: north is -z in Minecraft. */
	private static String direction(double dx, double dz) {
		if (Math.abs(dx) < 1 && Math.abs(dz) < 1) {
			return "away (you are there)";
		}
		String[] names = {"south", "south-west", "west", "north-west", "north", "north-east", "east", "south-east"};
		double angle = Math.toDegrees(Math.atan2(-dx, dz));
		int index = (int) Math.round(((angle % 360) + 360) % 360 / 45) % 8;
		return names[index];
	}

	/** Quests about this entry, each opening the journal on that quest. */
	private int relatedQuests(GuiGraphicsExtractor g, JournalTheme t, int x, int y, int width, Area area, int mouseX, int mouseY) {
		List<Quest> quests = QuestLinks.questsFor(selected);
		if (quests.isEmpty()) {
			return y;
		}
		g.text(font, "Quests", x, y, t.heading(), false);
		y += 12;
		for (Quest quest : quests) {
			boolean done = ClientQuests.progress().isDone(quest.id());
			g.item(new ItemStack(quest.icon()), x, y);
			String label = Text.fit(font, quest.title() + (done ? " (done)" : ""), width - 20);
			boolean hover = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + 17 && area.contains(mouseX, mouseY);
			g.text(font, label, x + 20, y + 4, hover ? t.heading() : t.accent(), false);
			String id = quest.id();
			addHit(area, x, y, x + width, y + 17, () -> minecraft.setScreenAndShow(new QuestJournalScreen(id)));
			y += 18;
		}
		return y + 4;
	}

	private static String singular(Category c) {
		return switch (c) {
			case STRUCTURE -> "Structure";
			case BIOME -> "Biome";
			case FEATURE -> "Underground";
			case MOB -> "Mob";
			case ITEM -> "Item";
			case ENCHANTMENT -> "Enchantment";
			case EFFECT -> "Effect";
		};
	}

	private int section(GuiGraphicsExtractor g, JournalTheme t, DiscoveryPayloads.Section section, String id, int x, int y,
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
		for (int i = 0; i < section.rows().size(); i++) {
			y = row(g, t, section.rows().get(i), id + "#" + i, x + inner, y, width - 2 * inner, area, mouseX, mouseY);
		}
		if (section.warning()) {
			Ui.boxOutline(g, x, start, width, y - start + 3, t.warning());
			y += 3;
		}
		return y;
	}

	/** Icons wrap into lines; the label follows below them. Icons link to the item's own entry. */
	private int row(GuiGraphicsExtractor g, JournalTheme t, DiscoveryPayloads.Row row, String id, int x, int y, int width,
			Area area, int mouseX, int mouseY) {
		if (!row.icons().isEmpty()) {
			int perLine = Math.max(1, width / ICON);
			boolean collapsible = row.preview() > 0 && row.icons().size() > row.preview();
			boolean open = expanded.contains(id);
			List<DiscoveryPayloads.Icon> shown = collapsible && !open ? row.icons().subList(0, row.preview()) : row.icons();
			int i = 0;
			for (DiscoveryPayloads.Icon icon : shown) {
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
					tooltip(g, stack, icon.chance(), mouseX, mouseY);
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
			y += ((shown.size() + perLine - 1) / perLine) * ICON + 2;
			if (collapsible) {
				String toggle = open ? "Show less" : "Show all (" + (row.icons().size() - row.preview()) + " more)";
				g.text(font, toggle, x, y + 1, t.accent(), false);
				addHit(area, x, y, x + font.width(toggle), y + 10, () -> {
					if (!expanded.remove(id)) {
						expanded.add(id);
					}
				});
				y += 12;
			}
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

	/** The item's normal tooltip, plus how likely it is when it comes from loot. */
	private void tooltip(GuiGraphicsExtractor g, ItemStack stack, float chance, int mouseX, int mouseY) {
		if (chance < 0) {
			g.setTooltipForNextFrame(font, stack, mouseX, mouseY);
			return;
		}
		List<Component> lines = new ArrayList<>(Screen.getTooltipFromItem(minecraft, stack));
		lines.add(Component.literal(chanceText(chance)).withStyle(ChatFormatting.GRAY));
		g.setComponentTooltipForNextFrame(font, lines, mouseX, mouseY);
	}

	/** "about 7.5% each time": an estimate from the loot tables, so it is rounded on purpose. */
	static String chanceText(float chance) {
		if (chance >= 0.995f) {
			return "Chance: always";
		}
		if (chance < 0.01f) {
			return "Chance: less than 1% each time";
		}
		String number = chance < 0.1f ? String.format(Locale.ROOT, "%.1f", chance * 100) : String.valueOf(Math.round(chance * 100));
		return "Chance: about " + number + "% each time";
	}

	/** After jumping to an entry, scroll the list so it is visible (done in drawEntries). */
	private void scrollTo(String key) {
		pendingScroll = key;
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
		return false;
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
			boolean over = columns[i] != null && columns[i].contains(mouseX, mouseY) || bars.over(i, mouseX, mouseY);
			if (over) {
				bars.wheel(i, scrollY, i == ENTRIES ? ENTRY_ROW * 3 : SCROLL_STEP);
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
