package io.github.sotadevop.storyquest.discovery;

import com.mojang.serialization.Codec;
import io.github.sotadevop.storyquest.StoryQuest;
import io.netty.buffer.ByteBuf;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentSyncPredicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * Everything one player has discovered, as keys like "structure/trial_chambers".
 * Stored on the player like quest progress: saved, kept on death, synced only to that player.
 */
public record Discoveries(Set<String> keys) {

	public static final Discoveries EMPTY = new Discoveries(Set.of());

	public static final Codec<Discoveries> CODEC = Codec.STRING.listOf().xmap(
		list -> new Discoveries(new LinkedHashSet<>(list)), d -> List.copyOf(d.keys));

	public static final StreamCodec<ByteBuf, Discoveries> STREAM_CODEC = ByteBufCodecs.STRING_UTF8
		.apply(ByteBufCodecs.list())
		.map(list -> new Discoveries(new LinkedHashSet<>(list)), d -> List.copyOf(d.keys));

	public static final AttachmentType<Discoveries> ATTACHMENT = AttachmentRegistry.create(
		Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "discoveries"),
		builder -> builder
			.persistent(CODEC)
			.copyOnDeath()
			.initializer(() -> EMPTY)
			.syncWith(STREAM_CODEC, AttachmentSyncPredicate.targetOnly()));

	public Discoveries {
		keys = Collections.unmodifiableSet(new LinkedHashSet<>(keys));
	}

	public boolean has(String key) {
		return keys.contains(key);
	}

	public Discoveries with(Collection<String> added) {
		Set<String> next = new LinkedHashSet<>(keys);
		next.addAll(added);
		return new Discoveries(next);
	}

	public long count(Category category) {
		return keys.stream().filter(k -> k.startsWith(category.prefix())).count();
	}

	/** Makes sure the class is loaded, which registers the attachment type. */
	public static void register() {
	}
}
