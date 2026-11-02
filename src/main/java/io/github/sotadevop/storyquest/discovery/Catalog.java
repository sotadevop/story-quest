package io.github.sotadevop.storyquest.discovery;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;

/**
 * Which mobs and items count as discoverable. Shared by server and client so both agree on the
 * totals ("Items 212 / 1,500").
 */
public final class Catalog {

	/** Items a survival player can never get. They would make the list impossible to finish. */
	private static final Set<String> NOT_OBTAINABLE = Set.of(
		"air", "barrier", "light", "structure_block", "structure_void", "jigsaw", "debug_stick",
		"knowledge_book", "command_block", "chain_command_block", "repeating_command_block",
		"command_block_minecart", "test_block", "test_instance_block", "petrified_oak_slab", "bedrock",
		"end_portal_frame", "reinforced_deepslate", "budding_amethyst", "spawner", "trial_spawner", "vault",
		"farmland", "dirt_path", "chorus_plant", "frogspawn", "player_head", "end_gateway", "end_portal",
		"nether_portal");

	private Catalog() {
	}

	/** A mob is anything with a spawn egg: that's exactly the list of living mobs in the game. */
	public static boolean isDiscoverableMob(EntityType<?> type) {
		return SpawnEggItem.byId(type).isPresent();
	}

	/** The spawn egg of a mob, used as its icon. */
	public static Item mobIcon(EntityType<?> type) {
		return SpawnEggItem.byId(type).map(holder -> holder.value()).orElse(Items.BARRIER);
	}

	public static boolean isDiscoverableItem(Item item) {
		Identifier id = BuiltInRegistries.ITEM.getKey(item);
		if (!"minecraft".equals(id.getNamespace())) {
			return true; // other mods' items: count them, we can't know better
		}
		String path = id.getPath();
		return !NOT_OBTAINABLE.contains(path) && !path.endsWith("_spawn_egg") && !path.startsWith("infested_");
	}

	public static List<EntityType<?>> mobs() {
		return BuiltInRegistries.ENTITY_TYPE.stream().filter(Catalog::isDiscoverableMob).toList();
	}

	public static List<Item> items() {
		return BuiltInRegistries.ITEM.stream().filter(Catalog::isDiscoverableItem).toList();
	}

	/** Biomes you can stand in. The void biome only exists in superflat "the void" worlds. */
	public static boolean isDiscoverableBiome(Identifier id) {
		return !id.equals(Identifier.fromNamespaceAndPath("minecraft", "the_void"));
	}

	/** Every enchantment in the game (a data registry, so worlds and mods can add more). */
	public static List<Identifier> enchantments(RegistryAccess registries) {
		return registries.lookupOrThrow(Registries.ENCHANTMENT).keySet().stream()
			.sorted(Comparator.comparing(Identifier::toString)).toList();
	}

	public static List<MobEffect> effects() {
		return BuiltInRegistries.MOB_EFFECT.stream().toList();
	}

	public static Optional<EntityType<?>> mobById(String id) {
		return BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(id)).map(t -> (EntityType<?>) t);
	}
}
