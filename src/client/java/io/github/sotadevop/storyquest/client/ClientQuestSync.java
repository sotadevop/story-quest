package io.github.sotadevop.storyquest.client;

import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import io.github.sotadevop.storyquest.network.QuestBookPayload;
import io.github.sotadevop.storyquest.network.QuestCompletedPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;

/** Receives quest and discovery data from the server. Fabric runs these handlers on the client thread. */
public final class ClientQuestSync {

	private ClientQuestSync() {
	}

	public static void register() {
		ClientPlayNetworking.registerGlobalReceiver(QuestBookPayload.TYPE,
			(payload, context) -> ClientQuests.setBook(ClientQuests.rebuild(payload.lines())));

		ClientPlayNetworking.registerGlobalReceiver(QuestCompletedPayload.TYPE,
			(payload, context) -> ClientQuests.book().quest(payload.questId())
				.ifPresent(quest -> context.client().gui.toastManager().addToast(new QuestToast(quest))));

		ClientPlayNetworking.registerGlobalReceiver(DiscoveryPayloads.Index.TYPE,
			(payload, context) -> ClientDiscoveries.setIndex(payload));
		ClientPlayNetworking.registerGlobalReceiver(DiscoveryPayloads.Info.TYPE,
			(payload, context) -> ClientDiscoveries.receive(payload));
		ClientPlayNetworking.registerGlobalReceiver(DiscoveryPayloads.Located.TYPE,
			(payload, context) -> ClientDiscoveries.located(payload));
		ClientPlayNetworking.registerGlobalReceiver(DiscoveryPayloads.Discovered.TYPE,
			(payload, context) -> context.client().gui.toastManager().addToast(new DiscoveryToast(payload.name(), payload.icon())));

		// Don't carry one server's data over to the next world or server.
		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			ClientQuests.clear();
			ClientDiscoveries.clear();
		});
	}
}
