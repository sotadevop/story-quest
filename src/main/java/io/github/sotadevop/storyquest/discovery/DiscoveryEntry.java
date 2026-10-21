package io.github.sotadevop.storyquest.discovery;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

/**
 * The hand-written part of one Discoveries entry, from data/<ns>/storyquest/discovery/<file>.json.
 * Facts like loot, spawn biomes and recipes are not written here: the server reads them from the
 * game data (see {@link FactIndex}), so they can't go out of date.
 *
 * @param id      structures: an own id ("trial_chambers"); biomes, mobs, items: the game id ("minecraft:plains")
 * @param name    display name, only needed for structures (the game has no names for them)
 * @param matches structures only: structure ids or #tags this entry covers (all village styles, ...)
 * @param loot    structures only: loot table path prefixes of the structure ("chests/trial_chambers/")
 * @param hint    shown while the entry is still locked
 */
public record DiscoveryEntry(
	String id,
	Optional<String> name,
	Optional<Item> icon,
	List<String> matches,
	List<String> loot,
	Optional<String> hint,
	Optional<String> what,
	Optional<String> where,
	Optional<String> there,
	Optional<String> get,
	Optional<String> todo,
	Optional<String> dangers,
	Optional<String> related
) {

	public static final Codec<DiscoveryEntry> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.STRING.fieldOf("id").forGetter(DiscoveryEntry::id),
		Codec.STRING.optionalFieldOf("name").forGetter(DiscoveryEntry::name),
		BuiltInRegistries.ITEM.byNameCodec().optionalFieldOf("icon").forGetter(DiscoveryEntry::icon),
		Codec.STRING.listOf().optionalFieldOf("matches", List.of()).forGetter(DiscoveryEntry::matches),
		Codec.STRING.listOf().optionalFieldOf("loot", List.of()).forGetter(DiscoveryEntry::loot),
		Codec.STRING.optionalFieldOf("hint").forGetter(DiscoveryEntry::hint),
		Codec.STRING.optionalFieldOf("what").forGetter(DiscoveryEntry::what),
		Codec.STRING.optionalFieldOf("where").forGetter(DiscoveryEntry::where),
		Codec.STRING.optionalFieldOf("there").forGetter(DiscoveryEntry::there),
		Codec.STRING.optionalFieldOf("get").forGetter(DiscoveryEntry::get),
		Codec.STRING.optionalFieldOf("todo").forGetter(DiscoveryEntry::todo),
		Codec.STRING.optionalFieldOf("dangers").forGetter(DiscoveryEntry::dangers),
		Codec.STRING.optionalFieldOf("related").forGetter(DiscoveryEntry::related)
	).apply(i, DiscoveryEntry::new));

	/** One data file: a category and its entries. */
	public record File(Category category, List<DiscoveryEntry> entries) {
		public static final Codec<File> CODEC = RecordCodecBuilder.create(i -> i.group(
			Category.CODEC.fieldOf("category").forGetter(File::category),
			DiscoveryEntry.CODEC.listOf().fieldOf("entries").forGetter(File::entries)
		).apply(i, File::new));
	}
}
