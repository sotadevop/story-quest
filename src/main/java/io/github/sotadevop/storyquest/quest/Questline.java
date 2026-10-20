package io.github.sotadevop.storyquest.quest;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;

/**
 * One questline file: data/<namespace>/storyquest/questline/<name>.json.
 * The line's id is the file's identifier (e.g. storyquest:start), so it is not stored inside the file.
 *
 * @param order    sort position in the journal (lower first)
 * @param requires quest ids (from any line) that must be done before this line unlocks
 */
public record Questline(
	String title,
	String description,
	String group,
	Item icon,
	int order,
	List<String> requires,
	List<Quest> quests
) {

	public static final Codec<Questline> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.STRING.fieldOf("title").forGetter(Questline::title),
		Codec.STRING.fieldOf("description").forGetter(Questline::description),
		Codec.STRING.fieldOf("group").forGetter(Questline::group),
		BuiltInRegistries.ITEM.byNameCodec().fieldOf("icon").forGetter(Questline::icon),
		Codec.INT.optionalFieldOf("order", 0).forGetter(Questline::order),
		Codec.STRING.listOf().optionalFieldOf("requires", List.of()).forGetter(Questline::requires),
		Quest.CODEC.listOf().fieldOf("quests").forGetter(Questline::quests)
	).apply(i, Questline::new));
}
