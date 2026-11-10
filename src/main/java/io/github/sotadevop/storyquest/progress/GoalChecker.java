package io.github.sotadevop.storyquest.progress;

import io.github.sotadevop.storyquest.StoryQuest;
import io.github.sotadevop.storyquest.api.ExtraInventories;
import io.github.sotadevop.storyquest.discovery.Category;
import io.github.sotadevop.storyquest.discovery.Discoveries;
import io.github.sotadevop.storyquest.discovery.DiscoveryBook;
import io.github.sotadevop.storyquest.discovery.DiscoveryEntry;
import io.github.sotadevop.storyquest.discovery.DiscoveryLoader;
import io.github.sotadevop.storyquest.quest.Goal;
import io.github.sotadevop.storyquest.quest.Quest;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.StatType;
import net.minecraft.stats.Stats;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Checks how far a player is with a quest's goal. Returns a {@link Status} (current / target)
 * instead of a plain yes/no, so the HUD can later show "2 / 3".
 */
public final class GoalChecker {

	private GoalChecker() {
	}

	/** Progress towards a goal. Yes/no goals use 0/1. */
	public record Status(int current, int target) {
		public boolean done() {
			return current >= target;
		}

		static Status of(boolean done) {
			return new Status(done ? 1 : 0, 1);
		}
	}

	public static Status check(ServerPlayer player, Quest quest) {
		return switch (quest.goal()) {
			case Goal.Items g -> items(player, g);
			case Goal.Stat g -> stat(player, g);
			case Goal.Location g -> Status.of(location(player, g));
			case Goal.Event g -> Status.of(advancementDone(player, eventAdvancement(quest)));
			case Goal.Advancement g -> Status.of(advancementDone(player, g.advancement()));
			case Goal.Level g -> new Status(Math.min(player.experienceLevel, g.level()), g.level());
			case Goal.Riding g -> Status.of(player.getVehicle() != null && isType(player.getVehicle(), g.entity()));
			case Goal.Near g -> Status.of(near(player, g));
			case Goal.Discovered g -> Status.of(g.keys().stream().anyMatch(discoveries(player)::has));
			case Goal.Action g -> new Status(Math.min(g.count(),
				player.getAttachedOrElse(CombatStats.ATTACHMENT, CombatStats.EMPTY).count(g.action())), g.count());
		};
	}

	/** The hidden advancement generated for an event goal (see tools/convert_quests.py). */
	public static Identifier eventAdvancement(Quest quest) {
		return Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "event/" + quest.id());
	}

	// Items: every entry counts separately, capped at its target, so 10/4 logs can't hide 0/1 table.
	private static Status items(ServerPlayer player, Goal.Items goal) {
		Inventory inventory = player.getInventory();
		// Backpacks and other storage from other mods count as carried (see ExtraInventories).
		List<ItemStack> extra = ExtraInventories.of(player);
		int current = 0;
		int target = 0;
		for (Goal.ItemCount entry : goal.items()) {
			Predicate<Holder<Item>> matches = holderMatcher(Registries.ITEM, entry.item());
			int found = 0;
			for (int slot = 0; slot < inventory.getContainerSize(); slot++) {
				ItemStack stack = inventory.getItem(slot);
				if (!stack.isEmpty() && stack.is(matches)) {
					found += stack.getCount();
				}
			}
			for (ItemStack stack : extra) {
				if (!stack.isEmpty() && stack.is(matches)) {
					found += stack.getCount();
				}
			}
			current += Math.min(found, entry.count());
			target += entry.count();
		}
		return new Status(current, target);
	}

	// Stats count everything since the world started, like vanilla statistics, minus what was
	// gained in Creative or Spectator (see CreativePause).
	private static Status stat(ServerPlayer player, Goal.Stat goal) {
		int total = 0;
		for (Identifier id : goal.ids()) {
			total += Math.max(0, rawStat(player, goal.stat(), id) - CreativePause.offset(player, statKey(goal.stat(), id)));
		}
		return new Status(Math.min(total, goal.count()), goal.count());
	}

	static String statKey(String stat, Identifier id) {
		return stat + ":" + id;
	}

	static int rawStat(ServerPlayer player, String stat, Identifier id) {
		return switch (stat) {
			case "mined" -> statValue(player, Stats.BLOCK_MINED, BuiltInRegistries.BLOCK, id);
			case "crafted" -> statValue(player, Stats.ITEM_CRAFTED, BuiltInRegistries.ITEM, id);
			case "used" -> statValue(player, Stats.ITEM_USED, BuiltInRegistries.ITEM, id);
			case "killed" -> statValue(player, Stats.ENTITY_KILLED, BuiltInRegistries.ENTITY_TYPE, id);
			default -> 0;
		};
	}

	private static <T> int statValue(ServerPlayer player, StatType<T> type, Registry<T> registry, Identifier id) {
		return registry.getOptional(id).map(value -> player.getStats().getValue(type, value)).orElse(0);
	}

	private static Discoveries discoveries(ServerPlayer player) {
		return player.getAttachedOrElse(Discoveries.ATTACHMENT, Discoveries.EMPTY);
	}

	private static boolean location(ServerPlayer player, Goal.Location goal) {
		if (alreadyDiscovered(player, goal)) {
			return true;
		}
		ServerLevel level = player.level();
		BlockPos pos = player.blockPosition();

		if (goal.dimension().isPresent()
				&& !level.dimension().equals(ResourceKey.create(Registries.DIMENSION, goal.dimension().get()))) {
			return false;
		}
		if (goal.yBelow().isPresent() && pos.getY() >= goal.yBelow().get()) {
			return false;
		}
		if (goal.yAbove().isPresent() && pos.getY() <= goal.yAbove().get()) {
			return false;
		}
		if (goal.biome().isPresent()) {
			Predicate<Holder<Biome>> matches = holderMatcher(Registries.BIOME, goal.biome().get());
			if (!matches.test(level.getBiome(pos))) {
				return false;
			}
		}
		if (goal.structure().isPresent()) {
			Predicate<Holder<Structure>> matches = holderMatcher(Registries.STRUCTURE, goal.structure().get());
			// "With piece" means standing inside an actual building part, not just its bounding box.
			if (!level.structureManager().getStructureWithPieceAt(pos, matches).isValid()) {
				return false;
			}
		}
		return true;
	}

	/**
	 * A place the player already visited counts: Discoveries remembers structures and biomes, also
	 * from before the quest was open. Only for plain structure or biome goals; height and dimension
	 * goals are about where the player is right now.
	 */
	private static boolean alreadyDiscovered(ServerPlayer player, Goal.Location goal) {
		if (goal.dimension().isPresent() || goal.yBelow().isPresent() || goal.yAbove().isPresent()) {
			return false;
		}
		Discoveries found = discoveries(player);
		if (goal.biome().isPresent()) {
			String biome = goal.biome().get();
			return !biome.startsWith("#") && found.has(Category.BIOME.key(biome));
		}
		if (goal.structure().isPresent()) {
			DiscoveryBook book = player.level().getServer().getOrThrow(DiscoveryLoader.BOOK);
			String wanted = goal.structure().get();
			for (DiscoveryEntry entry : book.structures()) {
				if (found.has(Category.STRUCTURE.key(entry.id())) && covers(player, entry, wanted)) {
					return true;
				}
			}
		}
		return false;
	}

	private static boolean covers(ServerPlayer player, DiscoveryEntry entry, String wanted) {
		if (entry.matches().contains(wanted)) {
			return true;
		}
		if (wanted.startsWith("#")) {
			return false;
		}
		return player.level().registryAccess().lookupOrThrow(Registries.STRUCTURE)
			.get(ResourceKey.create(Registries.STRUCTURE, Identifier.parse(wanted)))
			.flatMap(holder -> player.level().getServer().getOrThrow(DiscoveryLoader.BOOK).structureFor(holder))
			.filter(e -> e.id().equals(entry.id()))
			.isPresent();
	}

	private static boolean advancementDone(ServerPlayer player, Identifier id) {
		AdvancementHolder advancement = player.level().getServer().getAdvancements().get(id);
		return advancement != null && player.getAdvancements().getOrStartProgress(advancement).isDone();
	}

	private static boolean near(ServerPlayer player, Goal.Near goal) {
		return !player.level().getEntities(player, player.getBoundingBox().inflate(goal.distance()),
			entity -> isType(entity, goal.entity()) && matchesFilters(entity, goal)).isEmpty();
	}

	private static boolean matchesFilters(Entity entity, Goal.Near goal) {
		if (goal.baby().isPresent()) {
			if (!(entity instanceof LivingEntity living) || living.isBaby() != goal.baby().get()) {
				return false;
			}
		}
		if (goal.profession().isPresent()) {
			return entity instanceof Villager villager && villager.getVillagerData().profession().is(goal.profession().get());
		}
		return true;
	}

	private static boolean isType(Entity entity, Identifier type) {
		return type.equals(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()));
	}

	/** "minecraft:oak_log" matches that entry, "#minecraft:logs" matches every entry in the tag. */
	private static <T> Predicate<Holder<T>> holderMatcher(ResourceKey<? extends Registry<T>> registry, String idOrTag) {
		if (idOrTag.startsWith("#")) {
			TagKey<T> tag = TagKey.create(registry, Identifier.parse(idOrTag.substring(1)));
			return holder -> holder.is(tag);
		}
		Identifier id = Identifier.parse(idOrTag);
		return holder -> holder.is(id);
	}
}
