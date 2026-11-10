package io.github.sotadevop.storyquest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import io.github.sotadevop.storyquest.discovery.DiscoverySelfTest;
import io.github.sotadevop.storyquest.progress.GoalChecker;
import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.progress.QuestTracker;
import io.github.sotadevop.storyquest.progress.Unlocks;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import io.github.sotadevop.storyquest.discovery.Catalog;
import io.github.sotadevop.storyquest.discovery.Category;
import io.github.sotadevop.storyquest.discovery.Discoveries;
import io.github.sotadevop.storyquest.discovery.DiscoveryBook;
import io.github.sotadevop.storyquest.discovery.DiscoveryLoader;
import io.github.sotadevop.storyquest.progress.LiveStatus;
import io.github.sotadevop.storyquest.progress.Tracking;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/**
 * /storyquest info       loaded questlines (everyone)
 * /storyquest progress   your progress and unlocked quests (everyone)
 * /storyquest reset quests|discoveries|all   clears your progress (needs cheats / operator)
 * /storyquest complete <quest>   completes a quest for you (needs cheats / operator)
 * /storyquest selftest   builds every Discoveries entry and checks the facts (needs cheats / operator)
 *
 * <p>reset, complete and unlockall are testing tools; they need the same permission as /give.
 */
final class StoryQuestCommand {

	private StoryQuestCommand() {
	}

	static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal(StoryQuest.MOD_ID)
			.then(Commands.literal("info").executes(StoryQuestCommand::info))
			.then(Commands.literal("progress").executes(StoryQuestCommand::progress))
			.then(Commands.literal("selftest")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.executes(StoryQuestCommand::selftest))
			.then(Commands.literal("reset")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.literal("quests").executes(c -> reset(c, true, false)))
				.then(Commands.literal("discoveries").executes(c -> reset(c, false, true)))
				.then(Commands.literal("all").executes(c -> reset(c, true, true))))
			.then(Commands.literal("unlockall")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.executes(StoryQuestCommand::unlockAll))
			.then(Commands.literal("complete")
				.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
				.then(Commands.argument("quest", StringArgumentType.word())
					.suggests((context, builder) -> SharedSuggestionProvider.suggest(
						book(context.getSource()).lines().stream()
							.flatMap(line -> line.data().quests().stream())
							.map(Quest::id), builder))
					.executes(StoryQuestCommand::complete))));
	}

	private static QuestBook book(CommandSourceStack source) {
		return source.getServer().getOrThrow(QuestLoader.BOOK);
	}

	private static int info(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		QuestBook book = book(source);
		source.sendSuccess(() -> Component.literal(
			"StoryQuest: " + book.lines().size() + " questlines, " + book.questCount() + " quests"), false);
		for (QuestBook.Line line : book.lines()) {
			source.sendSuccess(() -> Component.literal(
				"- " + line.data().title() + " (" + line.data().quests().size() + ")"), false);
		}
		return book.questCount();
	}

	private static int selftest(CommandContext<CommandSourceStack> context) {
		CommandSourceStack source = context.getSource();
		List<String> summary = new ArrayList<>();
		List<String> problems = DiscoverySelfTest.run(source.getServer(), summary);
		summary.forEach(line -> source.sendSuccess(() -> Component.literal(line), false));
		problems.stream().limit(20).forEach(p -> source.sendFailure(Component.literal("Discovery self-test: " + p)));
		if (problems.isEmpty()) {
			source.sendSuccess(() -> Component.literal("Discovery self-test passed"), false);
		} else {
			source.sendFailure(Component.literal("Discovery self-test failed: " + problems.size() + " problems"));
		}
		return problems.isEmpty() ? 1 : 0;
	}

	private static int progress(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		QuestBook book = book(source);
		QuestProgress progress = QuestTracker.progressOf(player);

		long done = book.lines().stream().flatMap(l -> l.data().quests().stream())
			.filter(q -> progress.isDone(q.id())).count();
		source.sendSuccess(() -> Component.literal(
			"Completed " + done + " / " + book.questCount() + " quests").withStyle(ChatFormatting.GOLD), false);

		for (QuestBook.Line line : book.lines()) {
			if (!Unlocks.isLineUnlocked(line, progress)) {
				continue;
			}
			long lineDone = line.data().quests().stream().filter(q -> progress.isDone(q.id())).count();
			source.sendSuccess(() -> Component.literal(
				line.data().title() + ": " + lineDone + " / " + line.data().quests().size()), false);
			for (Quest quest : line.data().quests()) {
				if (Unlocks.isAvailable(line, quest, progress)) {
					GoalChecker.Status status = GoalChecker.check(player, quest);
					source.sendSuccess(() -> Component.literal("  > " + quest.title()
						+ (quest.isMain() ? "" : " (side)") + "  " + status.current() + "/" + status.target())
						.withStyle(ChatFormatting.GRAY), false);
				}
			}
		}
		return (int) done;
	}

	/**
	 * Quests: progress, live status and tracking. Discoveries: every found entry. Things still in
	 * reach (the current biome, items in the inventory) are found again by the normal checks.
	 */
	private static int reset(CommandContext<CommandSourceStack> context, boolean quests, boolean discoveries)
			throws CommandSyntaxException {
		ServerPlayer player = context.getSource().getPlayerOrException();
		if (quests) {
			QuestTracker.reset(player);
		}
		if (discoveries) {
			player.setAttached(Discoveries.ATTACHMENT, Discoveries.EMPTY);
		}
		String what = quests && discoveries ? "quests and discoveries were" : quests ? "quests were" : "discoveries were";
		context.getSource().sendSuccess(() -> Component.literal("Your StoryQuest " + what + " reset."), false);
		return 1;
	}

	private static int complete(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		String id = StringArgumentType.getString(context, "quest");
		QuestBook book = book(source);
		var quest = book.quest(id);
		if (quest.isEmpty()) {
			source.sendFailure(Component.literal("Unknown quest: " + id));
			return 0;
		}
		QuestTracker.complete(source.getPlayerOrException(), book, quest.get());
		return 1;
	}

	/**
	 * Completes every quest and unlocks every discovery at once, quietly: no toasts or chat lines
	 * for each one. A testing tool, undone with /storyquest reset all.
	 */
	private static int unlockAll(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
		CommandSourceStack source = context.getSource();
		ServerPlayer player = source.getPlayerOrException();
		Set<String> quests = new HashSet<>();
		book(source).lines().forEach(line -> line.data().quests().forEach(q -> quests.add(q.id())));
		player.setAttached(QuestProgress.ATTACHMENT, new QuestProgress(quests));
		player.setAttached(LiveStatus.ATTACHMENT, LiveStatus.EMPTY);
		player.setAttached(Tracking.ATTACHMENT, Tracking.NONE); // nothing open is left to track

		List<String> keys = allDiscoveryKeys(source.getServer());
		Discoveries before = player.getAttachedOrElse(Discoveries.ATTACHMENT, Discoveries.EMPTY);
		player.setAttached(Discoveries.ATTACHMENT, before.with(keys));

		source.sendSuccess(() -> Component.literal("Completed " + quests.size() + " quests and unlocked "
			+ keys.size() + " discoveries."), false);
		return 1;
	}

	/** Every key the Discoveries tab can show, the same set the journal lists. */
	private static List<String> allDiscoveryKeys(MinecraftServer server) {
		DiscoveryBook book = server.getOrThrow(DiscoveryLoader.BOOK);
		List<String> keys = new ArrayList<>();
		book.structures().forEach(e -> keys.add(Category.STRUCTURE.key(e.id())));
		book.features().forEach(e -> keys.add(Category.FEATURE.key(e.id())));
		server.registryAccess().lookupOrThrow(Registries.BIOME).keySet().stream()
			.filter(Catalog::isDiscoverableBiome)
			.forEach(id -> keys.add(Category.BIOME.key(id.toString())));
		Catalog.mobs().forEach(t -> keys.add(Category.MOB.key(EntityType.getKey(t).toString())));
		Catalog.items().forEach(i -> keys.add(Category.ITEM.key(BuiltInRegistries.ITEM.getKey(i).toString())));
		Catalog.enchantments(server.registryAccess()).forEach(id -> keys.add(Category.ENCHANTMENT.key(id.toString())));
		Catalog.effects().forEach(e -> keys.add(Category.EFFECT.key(BuiltInRegistries.MOB_EFFECT.getKey(e).toString())));
		return keys;
	}
}
