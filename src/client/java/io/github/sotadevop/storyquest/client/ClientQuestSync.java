package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.network.QuestBookPayload;
import io.github.sotadevop.storyquest.network.QuestCompletedPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Receives quest data from the server. Fabric runs these handlers on the client thread. */
public final class ClientQuestSync {

	private ClientQuestSync() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(QuestBookPayload.TYPE,
			(payload, context) -> ClientQuests.setBook(ClientQuests.rebuild(payload.lines())));

		ClientPlayNetworking.registerGlobalReceiver(QuestCompletedPayload.TYPE,
			(payload, context) -> ClientQuests.book().quest(payload.questId())
				.ifPresent(quest -> context.client().gui.toastManager().addToast(new QuestToast(quest))));

		// Don't carry one server's quests over to the next world or server.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ClientQuests.clear());
	}
}
