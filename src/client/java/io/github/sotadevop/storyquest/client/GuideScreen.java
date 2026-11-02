package io.github.sotadevop.storyquest.client;

import static io.github.sotadevop.storyquest.client.Ui.divider;
import static io.github.sotadevop.storyquest.client.Ui.selectedRow;
import static io.github.sotadevop.storyquest.client.Ui.sunken;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.platform.InputConstants;
import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The Guide tab: how the game works, for mechanics that have no item, mob or place to look up in
 * Discoveries (combat timing, sprinting, hunger, villager restocking...). Every topic is readable
 * from the start; there are no popups. Topics come from assets/storyquest/guide.json, so resource
 * packs can translate or extend them.
 */
public final class GuideScreen extends Screen {

	private static final int PAD = JournalTabs.PAD;
	private static final int HEADER = JournalTabs.HEADER;
	private static final int ROW = 20;
	private static final int SCROLL_STEP = 12;
	private static final int BAR = ScrollBars.WIDTH;
	private static final Identifier FILE = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "guide.json");

	private static final int TOPICS = 0;
	private static final int TEXT = 1;

	record Topic(String id, String title, Item icon, String text, Optional<String> related) {
	}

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

	/** Remembered while the game runs, so reopening the tab shows the same topic. */
	private static String selected;
	private static List<Topic> topics;

	private final ScrollBars bars = new ScrollBars(2);
	private final Area[] columns = new Area[2];
	private final List<Hit> hits = new ArrayList<>();
	private Button[] tabs;

	public GuideScreen() {
		super(Component.literal("Guide"));
	}

	@Override
	public boolean isPauseScreen() {
		return false;
	}

	/** Read once per game start; a broken file shows an empty guide instead of crashing. */
	static List<Topic> topics() {
		if (topics != null) {
			return topics;
		}
		List<Topic> out = new ArrayList<>();
		Optional<Resource> resource = Minecraft.getInstance().getResourceManager().getResource(FILE);
		if (resource.isPresent()) {
			try (Reader reader = resource.get().openAsReader()) {
				for (JsonElement element : JsonParser.parseReader(reader).getAsJsonObject().getAsJsonArray("topics")) {
					JsonObject o = element.getAsJsonObject();
					Item icon = BuiltInRegistries.ITEM.getOptional(Identifier.tryParse(o.get("icon").getAsString())).orElse(Items.BOOK);
					out.add(new Topic(o.get("id").getAsString(), o.get("title").getAsString(), icon, o.get("text").getAsString(),
						o.has("related") ? Optional.of(o.get("related").getAsString()) : Optional.empty()));
				}
			} catch (Exception e) {
				StoryQuest.LOGGER.warn("Could not read {}", FILE, e);
			}
		}
		topics = List.copyOf(out);
		return topics;
	}

	@Override
	protected void init() {
		tabs = JournalTabs.create(JournalTabs.panel(width, height), JournalTabs.GUIDE);
		for (Button tab : tabs) {
			addRenderableWidget(tab);
		}
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float partialTick) {
		hits.clear();
		JournalTheme t = JournalTheme.current();
		JournalTabs.Panel panel = JournalTabs.panel(width, height);
		int x0 = panel.x();
		int y0 = panel.y();
		int w = panel.w();
		int h = panel.h();
		Ui.panel(g, x0, y0, w, h, t);

		List<Topic> all = topics();
		if (selected == null && !all.isEmpty()) {
			selected = all.get(0).id();
		}
		int top = y0 + PAD + HEADER;
		int bottom = y0 + h - PAD;
		int leftWidth = Math.max(100, w * 34 / 100);
		columns[TOPICS] = new Area(x0 + PAD, top, x0 + PAD + leftWidth - BAR - 1, bottom);
		columns[TEXT] = new Area(x0 + PAD + leftWidth + 7, top, x0 + w - PAD - BAR - 1, bottom);
		divider(g, t, x0 + PAD + leftWidth + 3, top, bottom);

		drawTopics(g, t, all);
		all.stream().filter(topic -> topic.id().equals(selected)).findFirst()
			.ifPresent(topic -> drawText(g, t, topic, mouseX, mouseY));

		super.extractRenderState(g, mouseX, mouseY, partialTick);
		for (Button tab : tabs) {
			Ui.modernButton(g, font, tab, t);
		}
	}

	private void drawTopics(GuiGraphicsExtractor g, JournalTheme t, List<Topic> all) {
		Area area = columns[TOPICS];
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(TOPICS);
		for (Topic topic : all) {
			if (topic.id().equals(selected)) {
				selectedRow(g, t, area.x0(), y, area.width(), ROW);
			}
			g.item(new ItemStack(topic.icon()), area.x0() + 2, y + 2);
			g.text(font, Text.fit(font, topic.title(), area.width() - 24), area.x0() + 21, y + 6, t.text(), false);
			String id = topic.id();
			addHit(area, area.x0(), y, area.x1(), y + ROW, () -> {
				selected = id;
				bars.reset(TEXT);
			});
			y += ROW;
		}
		if (all.isEmpty()) {
			g.text(font, "No guide topics loaded", area.x0() + 2, area.y0() + 2, t.secondary(), false);
		}
		g.disableScissor();
		bars.content(TOPICS, all.size() * ROW, area.height());
		bars.draw(g, t, TOPICS, area.x1() + 1, area.y0(), area.y1());
	}

	private void drawText(GuiGraphicsExtractor g, JournalTheme t, Topic topic, int mouseX, int mouseY) {
		Area area = columns[TEXT];
		int x = area.x0() + 2;
		int width = area.width() - 4;
		g.enableScissor(area.x0(), area.y0(), area.x1(), area.y1());
		int y = area.y0() - bars.offset(TEXT);

		sunken(g, x, y, 22, 22, t);
		g.item(new ItemStack(topic.icon()), x + 3, y + 3);
		for (FormattedCharSequence line : Text.wrap(font, topic.title(), width - 28)) {
			g.text(font, line, x + 27, y + 7, t.accent(), false);
			y += 10;
		}
		y = Math.max(y, area.y0() - bars.offset(TEXT) + 22) + 8;

		for (String paragraph : topic.text().split("\n\n")) {
			for (FormattedCharSequence line : Text.wrap(font, paragraph.replace('\n', ' '), width)) {
				g.text(font, line, x, y, t.text(), false);
				y += 10;
			}
			y += 5;
		}

		Optional<Quest> first = topic.related().flatMap(GuideScreen::firstQuestOf);
		if (first.isPresent()) {
			String label = "Open the questline: " + topic.related().get();
			boolean hover = mouseX >= x && mouseX < x + font.width(label) && mouseY >= y && mouseY < y + 10 && area.contains(mouseX, mouseY);
			g.text(font, Text.fit(font, label, width), x, y + 2, hover ? t.heading() : t.accent(), false);
			String id = first.get().id();
			addHit(area, x, y, x + font.width(label), y + 12, () -> minecraft.setScreenAndShow(new QuestJournalScreen(id)));
			y += 16;
		}
		g.disableScissor();
		bars.content(TEXT, y + bars.offset(TEXT) - area.y0(), area.height());
		bars.draw(g, t, TEXT, area.x1() + 1, area.y0(), area.y1());
	}

	private static Optional<Quest> firstQuestOf(String lineTitle) {
		QuestBook book = ClientQuests.book();
		return book.lines().stream().filter(l -> l.data().title().equals(lineTitle)).findFirst()
			.flatMap(l -> l.data().quests().stream().findFirst());
	}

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
			return true;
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
			if (columns[i] != null && columns[i].contains(mouseX, mouseY) || bars.over(i, mouseX, mouseY)) {
				bars.wheel(i, scrollY, SCROLL_STEP);
				return true;
			}
		}
		return super.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
	}

	@Override
	public boolean keyPressed(KeyEvent event) {
		if (event.key() == KeyMappingHelper.getBoundKeyOf(JournalKey.KEY).getValue()) {
			onClose();
			return true;
		}
		return super.keyPressed(event);
	}
}
