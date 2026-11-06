package io.github.sotadevop.storyquest.discovery;

import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** Sends the structure list to clients and answers entry requests. */
public final class DiscoveryNetwork {

	/** Longest allowed key; anything longer is not a real entry and is ignored. */
	private static final int MAX_KEY_LENGTH = 200;

	private DiscoveryNetwork() {
	}

	public static void register() {
		DiscoveryPayloads.register();
		ServerLifecycleEvents.SYNC_DATA_PACK_CONTENTS.register((player, joined) -> sendIndex(player));

		// Fabric runs this on the server thread. The server decides what is unlocked, never the client.
		ServerPlayNetworking.registerGlobalReceiver(DiscoveryPayloads.Request.TYPE, (payload, context) -> {
			String key = payload.key();
			if (key.length() > MAX_KEY_LENGTH || Category.ofKey(key).isEmpty()) {
				return;
			}
			ServerPlayer player = context.player();
			DiscoveryBook book = player.level().getServer().getOrThrow(DiscoveryLoader.BOOK);
			boolean unlocked = player.getAttachedOrElse(Discoveries.ATTACHMENT, Discoveries.EMPTY).has(key);
			context.responseSender().sendPacket(DiscoveryInfo.build(player.level().getServer(), book, key, unlocked));
		});
		registerLocator();
	}

	private static void registerLocator() {
		ServerPlayNetworking.registerGlobalReceiver(DiscoveryPayloads.Locate.TYPE, (payload, context) -> {
			String key = payload.key();
			if (key.length() > MAX_KEY_LENGTH) {
				return;
			}
			ServerPlayer player = context.player();
			DiscoveryBook book = player.level().getServer().getOrThrow(DiscoveryLoader.BOOK);
			context.responseSender().sendPacket(Locator.locate(player, book, key));
		});
		ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> Locator.forget(handler.getPlayer().getUUID()));
	}

	private static void sendIndex(ServerPlayer player) {
		if (!ServerPlayNetworking.canSend(player, DiscoveryPayloads.Index.TYPE)) {
			return;
		}
		DiscoveryBook book = player.level().getServer().getOrThrow(DiscoveryLoader.BOOK);
		List<DiscoveryPayloads.Listing> structures = new ArrayList<>();
		for (Category category : new Category[] {Category.STRUCTURE, Category.FEATURE}) {
			for (DiscoveryEntry entry : book.named(category)) {
				structures.add(new DiscoveryPayloads.Listing(category.key(entry.id()), entry.name().orElse(entry.id()),
					entry.icon().orElse(Items.COMPASS), entry.matches()));
			}
		}
		Map<String, Item> icons = new HashMap<>(book.icons());
		ServerPlayNetworking.send(player, new DiscoveryPayloads.Index(structures, icons, book.related(),
			ItemExtras.get(player.level().getServer(), FactIndex.get(player.level().getServer(), book))));
	}
}
