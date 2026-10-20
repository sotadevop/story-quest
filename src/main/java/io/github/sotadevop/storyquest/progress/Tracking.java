package io.github.sotadevop.storyquest.progress;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.github.sotadevop.storyquest.StoryQuest;
import io.netty.buffer.ByteBuf;
import java.util.Optional;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * The quests a player pinned with the journal's Track button: at most one main and one side quest.
 * Empty means "choose automatically" (the HUD then follows the next main quest).
 *
 * <p>Stored on the server so it is per player and per world, like the progress itself.
 */
public record Tracking(Optional<String> main, Optional<String> side) {

	public static final Tracking NONE = new Tracking(Optional.empty(), Optional.empty());

	public static final Codec<Tracking> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.STRING.optionalFieldOf("main").forGetter(Tracking::main),
		Codec.STRING.optionalFieldOf("side").forGetter(Tracking::side)
	).apply(i, Tracking::new));

	// An empty string stands for "nothing pinned"; quest ids are never empty.
	private static final StreamCodec<ByteBuf, Optional<String>> OPTIONAL_ID = ByteBufCodecs.STRING_UTF8
		.map(s -> s.isEmpty() ? Optional.<String>empty() : Optional.of(s), o -> o.orElse(""));

	public static final StreamCodec<ByteBuf, Tracking> STREAM_CODEC = StreamCodec.composite(
		OPTIONAL_ID, Tracking::main,
		OPTIONAL_ID, Tracking::side,
		Tracking::new);

	public static final AttachmentType<Tracking> ATTACHMENT = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "tracking"),
		builder -> builder
			.persistent(CODEC)
			.copyOnDeath()
			.initializer(() -> NONE)
			.syncWith(STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	public boolean isTracked(String questId) {
		return main.filter(questId::equals).isPresent() || side.filter(questId::equals).isPresent();
	}

	/** Makes sure the class is loaded, which registers the attachment type. */
	public static void register() {
	}
}
