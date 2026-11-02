package io.github.sotadevop.storyquest.discovery;

import com.mojang.serialization.Codec;
import java.util.Locale;
import java.util.Optional;

/**
 * The Discoveries categories. A discovery is stored as a key "category/id", for example
 * "structure/trial_chambers", "feature/dungeon", "biome/minecraft:plains", "mob/minecraft:zombie", "item/minecraft:stone",
 * "enchantment/minecraft:mending", "effect/minecraft:speed".
 */
public enum Category {
	// The declaration order is the order of the tabs in the journal (Category.values()).
	// Saved keys use the names, so reordering is safe for existing worlds.
	ITEM("Items"),
	BIOME("Biomes"),
	STRUCTURE("Structures"),
	/** Places that are neither biomes nor structures: the deepslate layer, dungeons, geodes, fossils. */
	FEATURE("Underground"),
	MOB("Mobs"),
	ENCHANTMENT("Enchantments"),
	/** Status effects (speed, poison...), with the potions that give them. */
	EFFECT("Effects");

	public static final Codec<Category> CODEC = Codec.STRING.xmap(
		s -> Category.valueOf(s.toUpperCase(Locale.ROOT)),
		c -> c.name().toLowerCase(Locale.ROOT));

	private final String title;

	Category(String title) {
		this.title = title;
	}

	public String title() {
		return title;
	}

	public String prefix() {
		return name().toLowerCase(Locale.ROOT) + "/";
	}

	public String key(String id) {
		return prefix() + id;
	}

	public static Optional<Category> ofKey(String key) {
		for (Category c : values()) {
			if (key.startsWith(c.prefix())) {
				return Optional.of(c);
			}
		}
		return Optional.empty();
	}

	/** The id part of a key: "biome/minecraft:plains" -> "minecraft:plains". */
	public static String idOf(String key) {
		int slash = key.indexOf('/');
		return slash < 0 ? key : key.substring(slash + 1);
	}
}
