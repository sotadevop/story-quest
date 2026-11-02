package io.github.sotadevop.storyquest.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;

/**
 * What a quest asks the player to do. Stored in JSON as an object with a "type" field,
 * e.g. {"type": "items", "items": [...]}. Only parsed here; checking happens in a later step.
 */
public sealed interface Goal {

	String type();

	/** {"type": "items"}: the player has all listed items. Item may be an id or a #tag. */
	record Items(List<ItemCount> items) implements Goal {
		static final MapCodec<Items> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			ItemCount.CODEC.listOf(1, Integer.MAX_VALUE).fieldOf("items").forGetter(Items::items)
		).apply(i, Items::new));

		@Override
		public String type() {
			return "items";
		}
	}

	record ItemCount(String item, int count) {
		static final Codec<ItemCount> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.STRING.fieldOf("item").forGetter(ItemCount::item),
			Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("count", 1).forGetter(ItemCount::count)
		).apply(i, ItemCount::new));
	}

	/** {"type": "stat"}: a Minecraft statistic (mined, crafted, killed, used) summed over ids. */
	record Stat(String stat, List<Identifier> ids, int count) implements Goal {
		static final MapCodec<Stat> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.STRING.validate(Stat::validateStat).fieldOf("stat").forGetter(Stat::stat),
			Identifier.CODEC.listOf(1, Integer.MAX_VALUE).fieldOf("ids").forGetter(Stat::ids),
			Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("count", 1).forGetter(Stat::count)
		).apply(i, Stat::new));

		private static DataResult<String> validateStat(String s) {
			return List.of("mined", "crafted", "killed", "used").contains(s)
				? DataResult.success(s)
				: DataResult.error(() -> "Unknown stat '" + s + "', expected mined, crafted, killed or used");
		}

		@Override
		public String type() {
			return "stat";
		}
	}

	/** {"type": "location"}: be in a dimension / above or below a height / in a structure or biome. */
	record Location(Optional<Identifier> dimension, Optional<Integer> yBelow, Optional<Integer> yAbove,
			Optional<String> structure, Optional<String> biome) implements Goal {
		static final MapCodec<Location> CODEC = RecordCodecBuilder.<Location>mapCodec(i -> i.group(
			Identifier.CODEC.optionalFieldOf("dimension").forGetter(Location::dimension),
			Codec.INT.optionalFieldOf("y_below").forGetter(Location::yBelow),
			Codec.INT.optionalFieldOf("y_above").forGetter(Location::yAbove),
			Codec.STRING.optionalFieldOf("structure").forGetter(Location::structure),
			Codec.STRING.optionalFieldOf("biome").forGetter(Location::biome)
		).apply(i, Location::new)).validate(l ->
			l.dimension.isEmpty() && l.structure.isEmpty() && l.biome.isEmpty()
				? DataResult.error(() -> "location needs a dimension, structure or biome")
				: DataResult.success(l));

		@Override
		public String type() {
			return "location";
		}
	}

	/**
	 * {"type": "event"}: an advancement trigger fires. The trigger and its conditions live in a
	 * generated hidden advancement, storyquest:event/<quest id>; the trigger here is informational.
	 */
	record Event(Identifier trigger) implements Goal {
		static final MapCodec<Event> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Identifier.CODEC.fieldOf("trigger").forGetter(Event::trigger)
		).apply(i, Event::new));

		@Override
		public String type() {
			return "event";
		}
	}

	/** {"type": "advancement"}: a vanilla advancement is completed. */
	record Advancement(Identifier advancement) implements Goal {
		static final MapCodec<Advancement> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Identifier.CODEC.fieldOf("advancement").forGetter(Advancement::advancement)
		).apply(i, Advancement::new));

		@Override
		public String type() {
			return "advancement";
		}
	}

	/** {"type": "level"}: reach an experience level. */
	record Level(int level) implements Goal {
		static final MapCodec<Level> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.intRange(1, Integer.MAX_VALUE).fieldOf("level").forGetter(Level::level)
		).apply(i, Level::new));

		@Override
		public String type() {
			return "level";
		}
	}

	/** {"type": "riding"}: ride an entity of this type. */
	record Riding(Identifier entity) implements Goal {
		static final MapCodec<Riding> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Identifier.CODEC.fieldOf("entity").forGetter(Riding::entity)
		).apply(i, Riding::new));

		@Override
		public String type() {
			return "riding";
		}
	}

	/**
	 * {"type": "near"}: be within a distance of an entity of this type.
	 * Optional filters: "baby" (true = only babies) and "profession" (villagers with this job,
	 * e.g. "minecraft:librarian"). The game's advancement predicates can't check a villager's job,
	 * so the mod does it itself.
	 */
	record Near(Identifier entity, int distance, Optional<Boolean> baby, Optional<Identifier> profession) implements Goal {
		static final MapCodec<Near> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Identifier.CODEC.fieldOf("entity").forGetter(Near::entity),
			Codec.intRange(1, 64).optionalFieldOf("distance", 8).forGetter(Near::distance),
			Codec.BOOL.optionalFieldOf("baby").forGetter(Near::baby),
			Identifier.CODEC.optionalFieldOf("profession").forGetter(Near::profession)
		).apply(i, Near::new));

		@Override
		public String type() {
			return "near";
		}
	}

	/**
	 * {"type": "discovered"}: one of these Discoveries entries is found, e.g. "feature/dungeon". For
	 * places the game has no structure or biome for (dungeons, fossils), and for enchantments.
	 */
	record Discovered(List<String> keys) implements Goal {
		static final MapCodec<Discovered> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.STRING.listOf(1, 32).fieldOf("keys").forGetter(Discovered::keys)
		).apply(i, Discovered::new));

		@Override
		public String type() {
			return "discovered";
		}
	}

	/**
	 * {"type": "action"}: a fighting move the mod counts itself, e.g. "critical_hit" 3 times
	 * (see CombatStats for the list).
	 */
	record Action(String action, int count) implements Goal {
		static final MapCodec<Action> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			Codec.STRING.validate(a -> io.github.sotadevop.storyquest.progress.CombatStats.ACTIONS.contains(a)
				? DataResult.success(a)
				: DataResult.error(() -> "Unknown action '" + a + "'")).fieldOf("action").forGetter(Action::action),
			Codec.intRange(1, Integer.MAX_VALUE).optionalFieldOf("count", 1).forGetter(Action::count)
		).apply(i, Action::new));

		@Override
		public String type() {
			return "action";
		}
	}

	Map<String, MapCodec<? extends Goal>> TYPES = Map.of(
		"items", Items.CODEC,
		"stat", Stat.CODEC,
		"location", Location.CODEC,
		"event", Event.CODEC,
		"advancement", Advancement.CODEC,
		"level", Level.CODEC,
		"riding", Riding.CODEC,
		"near", Near.CODEC,
		"discovered", Discovered.CODEC,
		"action", Action.CODEC
	);

	Codec<Goal> CODEC = Codec.STRING
		.validate(t -> TYPES.containsKey(t)
			? DataResult.success(t)
			: DataResult.error(() -> "Unknown goal type '" + t + "', expected one of " + TYPES.keySet()))
		.dispatch("type", Goal::type, TYPES::get);
}
