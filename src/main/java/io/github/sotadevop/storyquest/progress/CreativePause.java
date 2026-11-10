package io.github.sotadevop.storyquest.progress;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.quest.Goal;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/**
 * Quests don't count in Creative or Spectator: flying through the world or taking items from the
 * creative menu must not complete anything. /storyquest complete still works.
 *
 * <p>Live goals (items, places, riding, nearby mobs, level) are simply not checked while paused.
 * Things the game keeps counting on its own are undone when the player leaves Creative:
 * statistics that quests read (mined, crafted, used, killed) get an offset, and StoryQuest's own
 * hidden event advancements earned while paused are revoked. Combat lessons aren't counted at all.
 * Items taken from the creative menu that are still carried afterwards do count, as there is no
 * way to tell them apart.
 *
 * @param base   statistic values when the pause started; empty while not paused
 * @param offset statistic increases made while paused, subtracted from the quest numbers
 * @param events StoryQuest event advancements already done when the pause started
 */
public record CreativePause(Map<String, Integer> base, Map<String, Integer> offset, List<String> events, boolean paused) {

	public static final CreativePause NONE = new CreativePause(Map.of(), Map.of(), List.of(), false);

	private static final Codec<CreativePause> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("base").forGetter(CreativePause::base),
		Codec.unboundedMap(Codec.STRING, Codec.INT).fieldOf("offset").forGetter(CreativePause::offset),
		Codec.STRING.listOf().fieldOf("events").forGetter(CreativePause::events),
		Codec.BOOL.fieldOf("paused").forGetter(CreativePause::paused)
	).apply(i, CreativePause::new));

	public static final AttachmentType<CreativePause> ATTACHMENT = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "creative_pause"),
		builder -> builder.persistent(CODEC).copyOnDeath().initializer(() -> NONE));

	public CreativePause {
		base = Map.copyOf(base);
		offset = Map.copyOf(offset);
		events = List.copyOf(events);
	}

	/** Creative or Spectator: quests don't count. */
	public static boolean isPaused(ServerPlayer player) {
		return player.isCreative() || player.isSpectator();
	}

	/** How much of a statistic was gained while paused. */
	public static int offset(ServerPlayer player, String key) {
		return player.getAttachedOrElse(ATTACHMENT, NONE).offset.getOrDefault(key, 0);
	}

	/** Called every tick: starts or ends the pause when the game mode changed. */
	static void update(ServerPlayer player, QuestBook book) {
		CreativePause state = player.getAttachedOrElse(ATTACHMENT, NONE);
		boolean paused = isPaused(player);
		if (paused == state.paused) {
			return;
		}
		if (paused) {
			Set<String> doneEvents = new HashSet<>();
			for (Quest quest : eventQuests(book)) {
				if (eventDone(player, quest)) {
					doneEvents.add(quest.id());
				}
			}
			player.setAttached(ATTACHMENT, new CreativePause(stats(player, book), state.offset, List.copyOf(doneEvents), true));
			return;
		}
		Map<String, Integer> offset = new HashMap<>(state.offset);
		stats(player, book).forEach((key, now) -> {
			int gained = now - state.base.getOrDefault(key, now);
			if (gained > 0) {
				offset.merge(key, gained, Integer::sum);
			}
		});
		for (Quest quest : eventQuests(book)) {
			if (!state.events.contains(quest.id()) && !QuestTracker.progressOf(player).isDone(quest.id())) {
				revokeEvent(player, quest);
			}
		}
		player.setAttached(ATTACHMENT, new CreativePause(Map.of(), offset, List.of(), false));
	}

	/** Undoes everything paused: used by /storyquest reset quests. */
	static void clear(ServerPlayer player) {
		player.setAttached(ATTACHMENT, new CreativePause(Map.of(), Map.of(), List.of(), false));
	}

	private static Map<String, Integer> stats(ServerPlayer player, QuestBook book) {
		Map<String, Integer> values = new HashMap<>();
		for (QuestBook.Line line : book.lines()) {
			for (Quest quest : line.data().quests()) {
				if (quest.goal() instanceof Goal.Stat goal) {
					for (Identifier id : goal.ids()) {
						String key = GoalChecker.statKey(goal.stat(), id);
						values.put(key, GoalChecker.rawStat(player, goal.stat(), id));
					}
				}
			}
		}
		return values;
	}

	private static List<Quest> eventQuests(QuestBook book) {
		return book.lines().stream().flatMap(line -> line.data().quests().stream())
			.filter(quest -> quest.goal() instanceof Goal.Event).toList();
	}

	private static boolean eventDone(ServerPlayer player, Quest quest) {
		AdvancementHolder holder = player.level().getServer().getAdvancements().get(GoalChecker.eventAdvancement(quest));
		return holder != null && player.getAdvancements().getOrStartProgress(holder).isDone();
	}

	private static void revokeEvent(ServerPlayer player, Quest quest) {
		AdvancementHolder holder = player.level().getServer().getAdvancements().get(GoalChecker.eventAdvancement(quest));
		if (holder == null) {
			return;
		}
		var progress = player.getAdvancements().getOrStartProgress(holder);
		List<String> done = new java.util.ArrayList<>();
		progress.getCompletedCriteria().forEach(done::add);
		for (String criterion : done) {
			player.getAdvancements().revoke(holder, criterion);
		}
	}

	/** Makes sure the class is loaded, which registers the attachment type. */
	public static void register() {
	}
}
