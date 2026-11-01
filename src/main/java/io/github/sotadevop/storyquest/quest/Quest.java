package io.github.sotadevop.storyquest.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

/**
 * One quest, as written in a questline JSON file.
 *
 * @param id                unique across all questlines; progress is saved under it, so it must never change
 * @param requires          quests (from any line) that must be done first; empty = open as soon as the line is
 * @param where             how to find what the quest asks for, shown in its own box
 * @param warning           a danger the player must know about, shown highlighted
 * @param recommendedBefore for side quests: the main quest this one prepares for
 * @param milestone         the big final quest of a line
 */
public record Quest(
	String id,
	Kind kind,
	String title,
	Item icon,
	String summary,
	String text,
	List<String> requires,
	Optional<String> where,
	Optional<String> warning,
	Optional<String> recommendedBefore,
	boolean milestone,
	List<Need> needs,
	Goal goal
) {

	/**
	 * Something the player must have to make progress, shown on the tracker while it's missing
	 * ("Needs: an iron pickaxe or better"). {@code item} is an item id or a #tag.
	 */
	public record Need(String item, String label) {
		static final Codec<Need> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.STRING.fieldOf("item").forGetter(Need::item),
			Codec.STRING.fieldOf("label").forGetter(Need::label)
		).apply(i, Need::new));
	}

	public enum Kind {
		MAIN, SIDE;

		static final Codec<Kind> CODEC = Codec.STRING.comapFlatMap(
			s -> switch (s) {
				case "main" -> DataResult.success(MAIN);
				case "side" -> DataResult.success(SIDE);
				default -> DataResult.error(() -> "Unknown quest kind '" + s + "', expected main or side");
			},
			k -> k.name().toLowerCase(Locale.ROOT));
	}

	public static final Codec<Quest> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.STRING.fieldOf("id").forGetter(Quest::id),
		Kind.CODEC.fieldOf("kind").forGetter(Quest::kind),
		Codec.STRING.fieldOf("title").forGetter(Quest::title),
		BuiltInRegistries.ITEM.byNameCodec().fieldOf("icon").forGetter(Quest::icon),
		Codec.STRING.fieldOf("short").forGetter(Quest::summary),
		Codec.STRING.fieldOf("text").forGetter(Quest::text),
		Codec.STRING.listOf().optionalFieldOf("requires", List.of()).forGetter(Quest::requires),
		Codec.STRING.optionalFieldOf("where").forGetter(Quest::where),
		Codec.STRING.optionalFieldOf("warning").forGetter(Quest::warning),
		Codec.STRING.optionalFieldOf("recommended_before").forGetter(Quest::recommendedBefore),
		Codec.BOOL.optionalFieldOf("milestone", false).forGetter(Quest::milestone),
		Need.CODEC.listOf().optionalFieldOf("needs", List.of()).forGetter(Quest::needs),
		Goal.CODEC.fieldOf("goal").forGetter(Quest::goal)
	).apply(i, Quest::new));

	public boolean isMain() {
		return kind == Kind.MAIN;
	}
}
