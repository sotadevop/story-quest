package io.github.sotadevop.storyquest.discovery;

import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import io.github.sotadevop.storyquest.quest.Goal;
import io.github.sotadevop.storyquest.quest.Quest;
import io.github.sotadevop.storyquest.quest.QuestBook;
import io.github.sotadevop.storyquest.quest.QuestLoader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Items;

/**
 * Builds every Discoveries entry once, locked and unlocked, and checks that the facts read from
 * the game data are not empty where they can't be. Run with /storyquest selftest (operators only);
 * CI runs it on a real dedicated server, because the data format can change between versions
 * without the code failing to compile.
 */
public final class DiscoverySelfTest {

	private DiscoverySelfTest() {
	}

	/** Returns problems; an empty list means everything worked. {@code summary} gets one info line. */
	public static List<String> run(MinecraftServer server, List<String> summary) {
		List<String> problems = new ArrayList<>();
		DiscoveryBook book = server.getOrThrow(DiscoveryLoader.BOOK);
		FactIndex.invalidate();
		FactIndex facts = FactIndex.get(server, book);

		List<String> keys = new ArrayList<>();
		book.structures().forEach(e -> keys.add(Category.STRUCTURE.key(e.id())));
		book.features().forEach(e -> keys.add(Category.FEATURE.key(e.id())));
		server.registryAccess().lookupOrThrow(Registries.BIOME).keySet().stream()
			.filter(Catalog::isDiscoverableBiome)
			.forEach(id -> keys.add(Category.BIOME.key(id.toString())));
		Catalog.mobs().forEach(t -> keys.add(Category.MOB.key(EntityType.getKey(t).toString())));
		Catalog.items().forEach(i -> keys.add(Category.ITEM.key(BuiltInRegistries.ITEM.getKey(i).toString())));

		int sections = 0;
		for (String key : keys) {
			for (boolean unlocked : new boolean[] {false, true}) {
				try {
					DiscoveryPayloads.Info info = DiscoveryInfo.build(server, book, key, unlocked);
					if (info.sections().isEmpty()) {
						problems.add("no sections: " + key + (unlocked ? "" : " (locked)"));
					}
					sections += info.sections().size();
				} catch (RuntimeException e) {
					problems.add("error in " + key + ": " + e);
				}
			}
		}

		// Written entries must point at things that exist in this version.
		for (String key : keys) {
			book.entry(key).ifPresent(e -> {
				Category c = Category.ofKey(key).orElseThrow();
				if (c != Category.STRUCTURE && c != Category.FEATURE && e.what().isEmpty()) {
					problems.add("written entry without 'what': " + key);
				}
			});
		}
		book.structures().forEach(e -> {
			if (facts.structureBiomes.getOrDefault(e.id(), Set.of()).isEmpty()) {
				problems.add("structure matches nothing: " + e.id());
			}
		});

		expect(problems, "recipes", !facts.makes.getOrDefault(Items.DIAMOND_PICKAXE, List.of()).isEmpty());
		expect(problems, "item sources", !facts.sources.getOrDefault(Items.DIAMOND, Map.of()).isEmpty());
		expect(problems, "villager trades", facts.sources.values().stream()
			.flatMap(m -> m.keySet().stream()).anyMatch(label -> label.startsWith("Sold by")));
		expect(problems, "vault loot", facts.structureLoot.getOrDefault("trial_chambers", Map.of()).containsKey("Ominous vault"));
		expect(problems, "dungeon loot", !facts.structureLoot.getOrDefault("dungeon", Map.of()).isEmpty());
		expect(problems, "world generation (seagrass in oceans)", !facts.generatesIn.getOrDefault(Items.SEAGRASS, Set.of()).isEmpty());
		expect(problems, "tool requirements (seagrass needs shears)", "shears".equals(facts.toolNeeded.get(Items.SEAGRASS)));
		expect(problems, "loot chances (heavy core is rare)", facts.structureLoot.getOrDefault("trial_chambers", Map.of())
			.getOrDefault("Ominous vault", Map.of()).getOrDefault(Items.HEAVY_CORE, 1.0) < 0.2);
		expect(problems, "biome mobs", !facts.biomeMobs.getOrDefault(Identifier.fromNamespaceAndPath("minecraft", "plains"), Set.of()).isEmpty());
		expect(problems, "mob drops", Catalog.mobById("minecraft:zombie")
			.map(zombie -> !facts.mobDrops.getOrDefault(zombie, Map.of()).isEmpty()).orElse(false));

		expect(problems, "block transformers (an axe strips oak logs)",
			!facts.obtainedBy.getOrDefault(Items.STRIPPED_OAK_LOG, List.of()).isEmpty());
		expect(problems, "written interactions (shears carve pumpkins)",
			!facts.obtainedBy.getOrDefault(Items.CARVED_PUMPKIN, List.of()).isEmpty());
		facts.interactionProblems.forEach(p -> problems.add("interaction: " + p));
		problems.addAll(questItemsWithoutSource(server, facts, book));

		long written = keys.stream().filter(k -> book.entry(k).isPresent()).count();
		summary.add(keys.size() + " entries (" + written + " written), " + sections + " sections, "
			+ facts.makes.size() + " craftable items, " + facts.sources.size() + " items with sources");
		return problems;
	}

	/**
	 * Every item a quest asks for must say somewhere how to get it: a recipe, loot, a drop, world
	 * generation, an interaction, or a written Discoveries note saying where to find it. Otherwise the player is stuck (like carved pumpkins were).
	 * Tags are skipped: one of their items is enough, and they always contain craftable ones.
	 */
	private static List<String> questItemsWithoutSource(MinecraftServer server, FactIndex facts, DiscoveryBook book) {
		List<String> problems = new ArrayList<>();
		QuestBook quests = server.getOrThrow(QuestLoader.BOOK);
		for (QuestBook.Line line : quests.lines()) {
			for (Quest quest : line.data().quests()) {
				List<String> ids = new ArrayList<>();
				if (quest.goal() instanceof Goal.Items items) {
					items.items().forEach(count -> ids.add(count.item()));
				}
				quest.needs().forEach(need -> ids.add(need.item()));
				for (String id : ids) {
					if (id.startsWith("#")) {
						continue;
					}
					BuiltInRegistries.ITEM.getOptional(Identifier.tryParse(id)).ifPresent(item -> {
						boolean known = facts.makes.containsKey(item) || facts.sources.containsKey(item)
							|| facts.obtainedBy.containsKey(item) || facts.generatesIn.containsKey(item)
							|| facts.toolNeeded.containsKey(item)
							|| book.entryOrTag(Category.ITEM.key(id)).filter(e -> e.where().isPresent() || e.hint().isPresent()).isPresent();
						if (!known) {
							problems.add("quest " + quest.id() + " needs " + id + ", but nothing says how to get it"
								+ " (add it to quests/interactions.toml, or a 'where' to its Discoveries entry)");
						}
					});
				}
			}
		}
		return problems;
	}

	private static void expect(List<String> problems, String what, boolean ok) {
		if (!ok) {
			problems.add("no " + what + " found in the game data");
		}
	}
}
