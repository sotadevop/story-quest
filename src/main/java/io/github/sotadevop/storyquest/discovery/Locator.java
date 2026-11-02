package io.github.sotadevop.storyquest.discovery;

import com.mojang.datafixers.util.Pair;
import io.github.sotadevop.storyquest.ServerConfig;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderSet;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.structure.Structure;

/**
 * "Locate nearest" for structures and biomes, like /locate. Only on request from a player who
 * turned it on in the settings, only if the server allows it (config/storyquest-server.json), and
 * at most once every few seconds per player, because a search can take a moment on big worlds.
 */
public final class Locator {

	/** Structure search radius in chunks (100 chunks = 1,600 blocks), the same as /locate. */
	private static final int STRUCTURE_RADIUS_CHUNKS = 100;
	/** Biome search radius in blocks and its step sizes, as /locate biome uses. */
	private static final int BIOME_RADIUS = 6400;
	private static final int BIOME_STEP_HORIZONTAL = 32;
	private static final int BIOME_STEP_VERTICAL = 64;
	private static final long COOLDOWN_TICKS = 60;

	private static final Map<UUID, Long> LAST_REQUEST = new HashMap<>();

	private Locator() {
	}

	static DiscoveryPayloads.Located locate(ServerPlayer player, DiscoveryBook book, String key) {
		if (!ServerConfig.allowLocator()) {
			return failed(key, "The locator is turned off on this server.");
		}
		ServerLevel level = player.level();
		long now = level.getGameTime();
		Long last = LAST_REQUEST.get(player.getUUID());
		if (last != null && now - last < COOLDOWN_TICKS) {
			return failed(key, "Wait a few seconds before searching again.");
		}
		LAST_REQUEST.put(player.getUUID(), now);
		BlockPos from = player.blockPosition();

		Optional<Category> category = Category.ofKey(key);
		if (category.isEmpty()) {
			return failed(key, "Nothing to locate.");
		}
		return switch (category.get()) {
			case STRUCTURE -> book.entry(key).map(entry -> structure(level, from, key, entry))
				.orElse(failed(key, "Nothing to locate."));
			case BIOME -> biome(level, from, key, Identifier.parse(Category.idOf(key)));
			default -> failed(key, "This kind of entry can't be located.");
		};
	}

	private static DiscoveryPayloads.Located structure(ServerLevel level, BlockPos from, String key, DiscoveryEntry entry) {
		Registry<Structure> registry = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		List<Holder<Structure>> holders = new ArrayList<>();
		for (String match : entry.matches()) {
			if (match.startsWith("#")) {
				registry.get(TagKey.create(Registries.STRUCTURE, Identifier.parse(match.substring(1))))
					.ifPresent(set -> set.forEach(holders::add));
			} else {
				registry.get(ResourceKey.create(Registries.STRUCTURE, Identifier.parse(match))).ifPresent(holders::add);
			}
		}
		if (holders.isEmpty()) {
			return failed(key, "Nothing to locate.");
		}
		BlockPos found = level.findNearestMapStructure(HolderSet.direct(holders), from, STRUCTURE_RADIUS_CHUNKS, false);
		if (found == null) {
			return failed(key, "None within 1,600 blocks in this dimension.");
		}
		return new DiscoveryPayloads.Located(key, true, found.getX(), found.getZ(), "");
	}

	private static DiscoveryPayloads.Located biome(ServerLevel level, BlockPos from, String key, Identifier id) {
		Pair<BlockPos, Holder<Biome>> found = level.findClosestBiome3d(holder -> holder.is(id), from,
			BIOME_RADIUS, BIOME_STEP_HORIZONTAL, BIOME_STEP_VERTICAL);
		if (found == null) {
			return failed(key, "None within 6,400 blocks in this dimension.");
		}
		return new DiscoveryPayloads.Located(key, true, found.getFirst().getX(), found.getFirst().getZ(), "");
	}

	private static DiscoveryPayloads.Located failed(String key, String message) {
		return new DiscoveryPayloads.Located(key, false, 0, 0, message);
	}

	/** Forgets players who left, so the map doesn't grow forever on a busy server. */
	static void forget(UUID player) {
		LAST_REQUEST.remove(player);
	}
}
