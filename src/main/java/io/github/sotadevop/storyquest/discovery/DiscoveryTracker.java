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
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.ItemEnchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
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
	private static final double MAX_MOB_RANGE = 48;
	/** Blocks around the player searched for underground features (an 11x11x11 cube, once a second). */
	private static final int SCAN_RADIUS = 5;
	/** Bone blocks needed nearby to count as a fossil. */
	private static final int FOSSIL_BONES = 6;
	/** At most this many popups per check, so finding a lot at once doesn't flood the screen. */
	private static final int MAX_POPUPS = 3;
	/** The quest that unlocks the Discoveries tab; no popups before it. Same id as Reveal.FIRST_NIGHT. */
	private static final String FIRST_NIGHT = "c1_sleep";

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
		// A mob that hurts you counts as seen, even if it hit you from the dark or behind a wall
		// (a skeleton's arrow, a phantom diving out of the night sky).
		ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamage, damageTaken, blocked) -> {
			if (entity instanceof ServerPlayer player && canDiscover(player) && DiscoveryGate.open(player)
					&& source.getEntity() instanceof LivingEntity attacker && Catalog.isDiscoverableMob(attacker.getType())) {
				Map<String, Found> found = new LinkedHashMap<>();
				addMob(found, attacker.getType());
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
		// Not while loading in (see DiscoveryGate). Kills and the quiet backfill on join still count.
		if (!canDiscover(player) || !DiscoveryGate.open(player)) {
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

		// Underground features: the deepslate layer by height, the rest by the blocks around you.
		if (level.dimension() == Level.OVERWORLD) {
			Discoveries known = player.getAttachedOrElse(Discoveries.ATTACHMENT, Discoveries.EMPTY);
			if (pos.getY() < 0) {
				addFeature(found, book, "deepslate_layer");
			}
			if (!known.has(Category.FEATURE.key("dungeon")) || !known.has(Category.FEATURE.key("amethyst_geode"))
					|| !known.has(Category.FEATURE.key("fossil"))) {
				scanFeatures(level, pos, book, found);
			}
		}

		// Mobs close by and visible. Big mobs count from further away: you see a ghast or the
		// dragon long before it is 8 blocks away.
		for (Entity entity : level.getEntities(player, player.getBoundingBox().inflate(MAX_MOB_RANGE),
				e -> e instanceof LivingEntity && Catalog.isDiscoverableMob(e.getType())
					&& player.distanceTo(e) <= seenRange(e) && player.hasLineOfSight(e))) {
			addMob(found, entity.getType());
		}

		// Items in the inventory (no popup, see Found)
		Inventory inventory = player.getInventory();
		for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
			ItemStack stack = inventory.getItem(slot);
			if (!stack.isEmpty() && Catalog.isDiscoverableItem(stack.getItem())) {
				found.putIfAbsent(Category.ITEM.key(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString()), null);
			}
			if (!stack.isEmpty()) {
				enchantmentsAndEffects(stack, found);
			}
		}
		// Effects you have right now (from potions, beacons, mobs, food...)
		for (MobEffectInstance effect : player.getActiveEffects()) {
			addEffect(found, effect.getEffect());
		}

		unlock(player, found);
	}

	/**
	 * Looks at the blocks within {@link #SCAN_RADIUS}: a spawner standing on cobblestone is a
	 * dungeon (other spawners stand on nether bricks, stone bricks or wood); budding amethyst only
	 * exists in geodes; several bone blocks close together are a fossil (one placed bone block isn't).
	 */
	private static void scanFeatures(ServerLevel level, BlockPos center, DiscoveryBook book, Map<String, Found> found) {
		int bones = 0;
		boolean dungeon = false;
		boolean geode = false;
		for (BlockPos p : BlockPos.betweenClosed(center.offset(-SCAN_RADIUS, -SCAN_RADIUS, -SCAN_RADIUS),
				center.offset(SCAN_RADIUS, SCAN_RADIUS, SCAN_RADIUS))) {
			BlockState state = level.getBlockState(p);
			if (state.is(Blocks.SPAWNER)) {
				BlockState below = level.getBlockState(p.below());
				dungeon |= below.is(Blocks.COBBLESTONE) || below.is(Blocks.MOSSY_COBBLESTONE);
			} else if (state.is(Blocks.BUDDING_AMETHYST)) {
				geode = true;
			} else if (state.is(Blocks.BONE_BLOCK)) {
				bones++;
			}
		}
		if (dungeon) {
			addFeature(found, book, "dungeon");
		}
		if (geode) {
			addFeature(found, book, "amethyst_geode");
		}
		if (bones >= FOSSIL_BONES) {
			addFeature(found, book, "fossil");
		}
	}

	/**
	 * 8 blocks for mobs up to 2 blocks big, plus 4 blocks for every block above that, up to 48:
	 * a ghast (4 blocks) counts from 16, the Ender Dragon from 48.
	 */
	private static double seenRange(Entity entity) {
		double size = Math.max(entity.getBbWidth(), entity.getBbHeight());
		return Math.min(MAX_MOB_RANGE, MOB_RANGE + 4 * Math.max(0, size - 2));
	}

	/** Enchantments on an item or book, and effects of a potion, arrow or stew you carry. No popups. */
	private static void enchantmentsAndEffects(ItemStack stack, Map<String, Found> found) {
		for (ItemEnchantments enchantments : new ItemEnchantments[] {
				stack.get(DataComponents.ENCHANTMENTS), stack.get(DataComponents.STORED_ENCHANTMENTS)}) {
			if (enchantments != null) {
				for (Holder<Enchantment> holder : enchantments.keySet()) {
					holder.unwrapKey().ifPresent(key -> found.putIfAbsent(Category.ENCHANTMENT.key(key.identifier().toString()), null));
				}
			}
		}
		PotionContents potion = stack.get(DataComponents.POTION_CONTENTS);
		if (potion != null) {
			for (MobEffectInstance effect : potion.getAllEffects()) {
				addEffect(found, effect.getEffect());
			}
		}
	}

	private static void addEffect(Map<String, Found> found, Holder<MobEffect> effect) {
		effect.unwrapKey().ifPresent(key -> found.putIfAbsent(Category.EFFECT.key(key.identifier().toString()), null));
	}

	private static void addFeature(Map<String, Found> found, DiscoveryBook book, String id) {
		String key = Category.FEATURE.key(id);
		book.entry(key).ifPresent(entry ->
			found.put(key, new Found(Component.literal(entry.name().orElse(id)), entry.icon().orElse(Items.STONE))));
	}

	private static void addMob(Map<String, Found> found, EntityType<?> type) {
		found.put(Category.MOB.key(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString()),
			new Found(Component.translatable(type.getDescriptionId()), Catalog.mobIcon(type)));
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

		// Before the first night the Discoveries tab is still hidden (see Reveal on the client), so
		// finds are only saved; they are waiting in the tab when it opens.
		if (!ServerPlayNetworking.canSend(player, DiscoveryPayloads.Discovered.TYPE)
				|| !QuestTracker.progressOf(player).isDone(FIRST_NIGHT)) {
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
