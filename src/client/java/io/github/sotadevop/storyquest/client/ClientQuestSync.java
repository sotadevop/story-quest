package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.network.QuestBookPayload;
import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.progress.Unlocks;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.network.chat.Component;

/**
 * Receives the quest book and offers /sqclient, which prints what the client knows.
 * /sqclient is a temporary check for step 4; the HUD replaces it.
 */
public final class ClientQuestSync {

	private ClientQuestSync() {
	}

	public static void register() {
		// Fabric runs this handler on the client thread, so updating the book here is safe.
		ClientPlayNetworking.registerGlobalReceiver(QuestBookPayload.TYPE,
			(payload, context) -> ClientQuests.setBook(ClientQuests.rebuild(payload.lines())));

		// Don't carry one server's quests over to the next world or server.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientQuests.clear());

		ClientCommandRegistrationCallback.EVENT.register((dispatcher, buildContext) ->
			dispatcher.register(ClientCommands.literal("sqclient").executes(context -> {
				QuestBook book = ClientQuests.book();
				QuestProgress progress = ClientQuests.progress();
				var source = context.getSource();

				source.sendFeedback(Component.literal("Client knows " + book.lines().size() + " questlines, "
					+ book.questCount() + " quests, " + progress.completed().size() + " completed"));
				for (Quest quest : Unlocks.available(book, progress)) {
					String numbers = ClientQuests.status(quest.id())
						.map(s -> s.current() + "/" + s.target())
						.orElse("?");
					source.sendFeedback(Component.literal("  > " + quest.title() + "  " + numbers));
				}
				return 1;
			})));
	}
}
