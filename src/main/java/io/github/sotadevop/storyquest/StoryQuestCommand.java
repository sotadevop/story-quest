package io.github.sotadevop.storyquest;

import com.mojang.brigadier.CommandDispatcher;
import io.github.sotadevop.storyquest.quest.QuestBook;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;

/**
 * /storyquest info: lists the loaded questlines. Read-only, so every player may use it.
 * Mainly for checking that quest files load correctly.
 */
final class StoryQuestCommand {

	private StoryQuestCommand() {
	}

	static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal(StoryQuest.MOD_ID)
			.then(Commands.literal("info").executes(context -> {
				CommandSourceStack source = context.getSource();
				QuestBook book = source.getServer().getOrThrow(QuestLoader.BOOK);

				source.sendSuccess(() -> Component.literal(
					"StoryQuest: " + book.lines().size() + " questlines, " + book.questCount() + " quests"), false);
				for (QuestBook.Line line : book.lines()) {
					source.sendSuccess(() -> Component.literal(
						"- " + line.data().title() + " (" + line.data().quests().size() + ")"), false);
				}
				return book.questCount();
			})));
	}
}
