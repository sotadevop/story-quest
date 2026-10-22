package io.github.sotadevop.storyquest.discovery;

import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import io.github.sotadevop.storyquest.progress.QuestTracker;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import java.util.LinkedHashMap;
import java.util.Map;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Notices new discoveries: the structure and biome a player stands in, mobs that come close (or
 * that the player kills) and items in the inventory. Called once per second per player by the
 * quest tracker, so both share the same schedule.
 *
 * <p>Creative and spectator mode discover nothing, otherwise the creative inventory would unlock
 * every item at once.
 */
public final class DiscoveryTracker {

	/** Mobs closer than this (and in line of sight) count as met. */
	private static final double MOB_RANGE = 8;
	/** At most this many popups per check, so finding a lot at once doesn't flood the screen. */
	private static final int MAX_POPUPS = 3;

	/** What the popup shows for a new discovery. Null means no popup (items: too many; backfill: old news). */
	private record Found(Component name, Item icon) {
	}

	private DiscoveryTracker() {
	}

	public static void register() {
		ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
			if (source.getEntity() instanceof ServerPlayer player && Catalog.isDiscoverableMob(entity.getType())) {
				Map<String, Found> found = new LinkedHashMap<>();
				addMob(found, entity.getType());
				unlock(player, found);
			}
		});
		// Things done before Discoveries existed (or while it was off) unlock quietly on join.
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			ServerPlayer player = handler.getPlayer();
			Map<String, Found> found = new LinkedHashMap<>();
			DiscoveryBackfill.keysFor(player, server.getOrThrow(DiscoveryLoader.BOOK), server.getOrThrow(QuestLoader.BOOK),
				QuestTracker.progressOf(player)).forEach(key -> found.put(key, null));
			unlock(player, found);
		});
	}

	static boolean canDiscover(ServerPlayer player) {
		return !player.isSpectator() && !player.gameMode().isCreative();
	}

	public static void check(ServerPlayer player, DiscoveryBook book) {
		if (!canDiscover(player)) {
			return;
		}
		Map<String, Found> found = new LinkedHashMap<>();
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();

		// Structures: every structure whose bounding area we are in, then "really inside a part of it".
		Registry<Structure> structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		for (Structure structure : level.structureManager().getAllStructuresAt(pos).keySet()) {
			if (!level.structureManager().getStructureWithPieceAt(pos, h -> h.value() == structure).isValid()) {
				continue;
			}
			Holder<Structure> holder = structures.wrapAsHolder(structure);
			book.structureFor(holder).ifPresent(entry -> found.put(Category.STRUCTURE.key(entry.id()),
				new Found(Component.literal(entry.name().orElse(entry.id())), entry.icon().orElse(Items.COMPASS))));
		}

		// Biome
		level.getBiome(pos).unwrapKey().ifPresent(key -> {
			Identifier id = key.identifier();
			if (Catalog.isDiscoverableBiome(id)) {
				String entryKey = Category.BIOME.key(id.toString());
				Item icon = book.entry(entryKey).flatMap(DiscoveryEntry::icon).orElse(Items.GRASS_BLOCK);
				found.put(entryKey, new Found(biomeName(id), icon));
			}
		});

		// Mobs close by and visible
		for (Entity entity : level.getEntities(player, player.getBoundingBox().inflate(MOB_RANGE),
				e -> e instanceof LivingEntity && Catalog.isDiscoverableMob(e.getType()) && player.hasLineOfSight(e))) {
			addMob(found, entity.getType());
		}

		// Items in the inventory (no popup, see Found)
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && Catalog.isDiscoverableItem(stack.getItem())) {
				found.putIfAbsent(Category.ITEM.key(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()), null);
			}
		}

		unlock(player, found);
	}

	private static void addMob(Map<String, Found> found, EntityType<?> type) {
		found.put(Category.MOB.key(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString()),
			new Found(type.getDescription(), Catalog.mobIcon(type)));
	}

	public static Component biomeName(Identifier id) {
		return Component.translatable("biome." + id.getNamespace() + "." + id.getPath());
	}

	private static void unlock(ServerPlayer player, Map<String, Found> found) {
		if (!canDiscover(player)) {
			return;
		}
		Discoveries before = player.getAttachedOrElse(Discoveries.ATTACHMENT, Discoveries.EMPTY);
		Map<String, Found> fresh = new LinkedHashMap<>();
		found.forEach((key, info) -> {
			if (!before.has(key)) {
				fresh.put(key, info);
			}
		});
		if (fresh.isEmpty()) {
			return;
		}
		player.setAttached(Discoveries.ATTACHMENT, before.with(fresh.keySet()));

		if (!ServerPlayNetworking.canSend(player, DiscoveryPayloads.Discovered.TYPE)) {
			return;
		}
		int popups = 0;
		for (Map.Entry<String, Found> entry : fresh.entrySet()) {
			if (entry.getValue() != null && popups++ < MAX_POPUPS) {
				ServerPlayNetworking.send(player,
					new DiscoveryPayloads.Discovered(entry.getKey(), entry.getValue().name(), entry.getValue().icon()));
			}
		}
	}
}
