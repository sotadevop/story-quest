package io.github.sotadevop.storyquest.discovery;

import io.github.sotadevop.storyquest.progress.QuestProgress;
import io.github.sotadevop.storyquest.quest.Goal;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * Unlocks what a player already did before Discoveries existed, from records the game keeps anyway:
 *
 * <ul>
 * <li>mobs: killed it, or was killed by it (statistics)</li>
 * <li>items: picked up, crafted or used (statistics)</li>
 * <li>biomes: the "Adventuring Time" advancement remembers every biome you visited</li>
 * <li>structures: completed StoryQuest location quests, plus the vanilla advancements for the
 *     fortress, bastion, stronghold, End city and trial chambers</li>
 * </ul>
 *
 * <p>Structures visited without either of those can't be recovered: the game doesn't remember them.
 * Runs on join; it only adds, so running it again changes nothing.
 */
public final class DiscoveryBackfill {

	/** Vanilla advancements that prove you were inside a structure, and that structure's id. */
	private static final List<String[]> STRUCTURE_ADVANCEMENTS = List.of(
		new String[] {"nether/find_fortress", "minecraft:fortress"},
		new String[] {"nether/find_bastion", "minecraft:bastion_remnant"},
		new String[] {"story/follow_ender_eye", "minecraft:stronghold"},
		new String[] {"end/find_end_city", "minecraft:end_city"},
		new String[] {"adventure/minecraft_trials_edition", "minecraft:trial_chambers"});

	private DiscoveryBackfill() {
	}

	public static Set<String> keysFor(ServerPlayer player, DiscoveryBook book, QuestBook quests, QuestProgress progress) {
		Set<String> keys = new LinkedHashSet<>();
		ServerStatsCounter stats = player.getStats();

		for (EntityType<?> type : Catalog.mobs()) {
			if (stats.getValue(Stats.ENTITY_KILLED, type) > 0 || stats.getValue(Stats.ENTITY_KILLED_BY, type) > 0) {
				keys.add(Category.MOB.key(BuiltInRegistries.ENTITY_TYPE.getKey(type).toString()));
			}
		}

		for (Item item : Catalog.items()) {
			if (stats.getValue(Stats.ITEM_PICKED_UP, item) > 0 || stats.getValue(Stats.ITEM_CRAFTED, item) > 0
					|| stats.getValue(Stats.ITEM_USED, item) > 0) {
				keys.add(Category.ITEM.key(BuiltInRegistries.ITEM.getKey(item).toString()));
			}
		}

		// Adventuring Time has one criterion per biome, named after the biome id.
		progress(player, "adventure/adventuring_time").ifPresent(advancement -> {
			for (String criterion : advancement.getCompletedCriteria()) {
				Identifier id = Identifier.tryParse(criterion);
				if (id != null && Catalog.isDiscoverableBiome(id)) {
					keys.add(Category.BIOME.key(id.toString()));
				}
			}
		});

		Registry<Structure> structures = player.level().registryAccess().lookupOrThrow(Registries.STRUCTURE);
		for (String[] pair : STRUCTURE_ADVANCEMENTS) {
			if (progress(player, pair[0]).map(AdvancementProgress::isDone).orElse(false)) {
				structureKey(book, structures, pair[1]).ifPresent(keys::add);
			}
		}
		for (QuestBook.Line line : quests.lines()) {
			for (Quest quest : line.data().quests()) {
				if (progress.isDone(quest.id()) && quest.goal() instanceof Goal.Location location) {
					location.structure().flatMap(s -> structureKey(book, structures, s)).ifPresent(keys::add);
				}
			}
		}
		return keys;
	}

	private static Optional<AdvancementProgress> progress(ServerPlayer player, String path) {
		MinecraftServer server = player.level().getServer();
		AdvancementHolder holder = server.getAdvancements().get(Identifier.fromNamespaceAndPath("minecraft", path));
		return holder == null ? Optional.empty() : Optional.of(player.getAdvancements().getOrStartProgress(holder));
	}

	/** "minecraft:village_plains" or "#minecraft:village" to the Discoveries key of the entry that covers it. */
	private static Optional<String> structureKey(DiscoveryBook book, Registry<Structure> structures, String name) {
		for (DiscoveryEntry entry : book.structures()) {
			if (entry.matches().contains(name)) {
				return Optional.of(Category.STRUCTURE.key(entry.id()));
			}
		}
		if (name.startsWith("#")) {
			return Optional.empty();
		}
		Identifier id = Identifier.tryParse(name);
		return Optional.ofNullable(id).flatMap(structures::get)
			.flatMap(book::structureFor)
			.map(entry -> Category.STRUCTURE.key(entry.id()));
	}
}
