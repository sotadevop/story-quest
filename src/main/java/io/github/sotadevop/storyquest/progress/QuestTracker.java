package io.github.sotadevop.storyquest.progress;

import io.github.sotadevop.storyquest.discovery.DiscoveryBook;
import io.github.sotadevop.storyquest.discovery.DiscoveryLoader;
import io.github.sotadevop.storyquest.discovery.DiscoveryTracker;
import io.github.sotadevop.storyquest.network.QuestCompletedPayload;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Checks every player's unlocked quests once per second and completes the ones whose goal is met.
 *
 * <p>Why polling instead of events: inventory changes, position and riding have no single event
 * to listen to. Only unlocked, unfinished quests are checked (usually a handful per player), and
 * players are spread across the 20 ticks of a second so they aren't all checked in the same tick.
 */
public final class QuestTracker {

	private static final int CHECK_INTERVAL_TICKS = 20;

	private QuestTracker() {
	}

	public static void register() {
		ServerTickEvents.END_SERVER_TICK.register(QuestTracker::tick);
	}

	private static void tick(MinecraftServer server) {
		QuestBook book = server.getOrThrow(QuestLoader.BOOK);
		DiscoveryBook discoveries = server.getOrThrow(DiscoveryLoader.BOOK);
		int tick = server.getTickCount();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			CreativePause.update(player, book);
			if ((tick + player.getId()) % CHECK_INTERVAL_TICKS != 0 || player.isSpectator()) {
				continue;
			}
			if (!CreativePause.isPaused(player)) {
				check(player, book); // Creative: no quest progress (see CreativePause)
			}
			DiscoveryTracker.check(player, discoveries);
		}
	}

	/** Completes finished quests and publishes the current numbers of the others. */
	private static void check(ServerPlayer player, QuestBook book) {
		Map<String, GoalChecker.Status> statuses = new HashMap<>();
		for (Quest quest : Unlocks.available(book, progressOf(player))) {
			GoalChecker.Status status = GoalChecker.check(player, quest);
			if (status.done()) {
				complete(player, book, quest);
			} else {
				statuses.put(quest.id(), status);
			}
		}
		// Quests unlocked just now get their numbers on the next check, one second later.
		LiveStatus live = new LiveStatus(statuses);
		if (!live.equals(player.getAttached(LiveStatus.ATTACHMENT))) {
			player.setAttached(LiveStatus.ATTACHMENT, live); // only changes are sent to the client
		}
	}

	public static QuestProgress progressOf(ServerPlayer player) {
		return player.getAttachedOrCreate(QuestProgress.ATTACHMENT);
	}

	/** Marks a quest as done and tells the player what it unlocked. Does nothing if already done. */
	public static void complete(ServerPlayer player, QuestBook book, Quest quest) {
		QuestProgress before = progressOf(player);
		if (before.isDone(quest.id())) {
			return;
		}
		QuestProgress after = before.withCompleted(quest.id());
		player.setAttached(QuestProgress.ATTACHMENT, after);

		// Players with the mod get a toast; anyone else (e.g. a vanilla client) gets a chat line.
		if (ServerPlayNetworking.canSend(player, QuestCompletedPayload.TYPE)) {
			ServerPlayNetworking.send(player, new QuestCompletedPayload(quest.id()));
		} else {
			player.sendSystemMessage(Component.literal("Quest complete: ").withStyle(ChatFormatting.GOLD)
				.append(Component.literal(quest.title()).withStyle(ChatFormatting.YELLOW)));
		}

		for (QuestBook.Line line : book.lines()) {
			if (!Unlocks.isLineUnlocked(line, before) && Unlocks.isLineUnlocked(line, after)) {
				player.sendSystemMessage(Component.literal("New questline: ").withStyle(ChatFormatting.AQUA)
					.append(Component.literal(line.data().title()).withStyle(ChatFormatting.WHITE)));
			}
		}

		followLine(player, book, quest, after);

		List<Quest> availableBefore = Unlocks.available(book, before);
		for (Quest next : Unlocks.available(book, after)) {
			if (!availableBefore.contains(next)) {
				player.sendSystemMessage(Component.literal(next.isMain() ? "New quest: " : "New side quest: ")
					.withStyle(ChatFormatting.GRAY)
					.append(Component.literal(next.title()).withStyle(ChatFormatting.WHITE)));
			}
		}
	}

	/**
	 * After a quest is done, the tracker continues in the same questline: the next open main quest
	 * of that line gets pinned (or, if the line has no main quest left, its next open side quest).
	 * A pin the player chose for another line that is still open is left alone.
	 */
	private static void followLine(ServerPlayer player, QuestBook book, Quest done, QuestProgress progress) {
		Optional<QuestBook.Line> line = book.lineFor(done.id());
		if (line.isEmpty() || !Unlocks.isLineUnlocked(line.get(), progress)) {
			return;
		}
		Tracking tracking = player.getAttachedOrElse(Tracking.ATTACHMENT, Tracking.NONE);
		List<Quest> open = line.get().data().quests().stream()
			.filter(q -> Unlocks.isAvailable(line.get(), q, progress)).toList();
		Optional<Quest> nextMain = open.stream().filter(Quest::isMain).findFirst();
		Optional<Quest> nextSide = open.stream().filter(q -> !q.isMain()).findFirst();

		Tracking updated = tracking;
		if (nextMain.isPresent() && mayReplace(tracking.main(), book, line.get(), progress)) {
			updated = new Tracking(Optional.of(nextMain.get().id()), updated.side());
		} else if (nextMain.isEmpty() && nextSide.isPresent() && mayReplace(tracking.side(), book, line.get(), progress)) {
			updated = new Tracking(updated.main(), Optional.of(nextSide.get().id()));
		}
		if (!updated.equals(tracking)) {
			player.setAttached(Tracking.ATTACHMENT, updated);
		}
	}

	/** A pin may be replaced when there is none, it's finished, or it belongs to the same line. */
	private static boolean mayReplace(Optional<String> pinned, QuestBook book, QuestBook.Line line, QuestProgress progress) {
		if (pinned.isEmpty() || progress.isDone(pinned.get())) {
			return true;
		}
		return book.lineFor(pinned.get()).map(l -> l.id().equals(line.id())).orElse(true);
	}

	/** Removes all progress of a player. Used by /storyquest reset quests and all. */
	public static void reset(ServerPlayer player) {
		player.setAttached(QuestProgress.ATTACHMENT, QuestProgress.EMPTY);
		player.setAttached(LiveStatus.ATTACHMENT, LiveStatus.EMPTY);
		player.setAttached(Tracking.ATTACHMENT, Tracking.NONE);
		CreativePause.clear(player);
	}
}
