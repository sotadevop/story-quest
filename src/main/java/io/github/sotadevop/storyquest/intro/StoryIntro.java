package io.github.sotadevop.storyquest.intro;

import com.mojang.serialization.Codec;
import io.github.sotadevop.storyquest.ServerConfig;
import io.github.sotadevop.storyquest.StoryQuest;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.RandomizableContainer;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The story start: in a new single player world, a vanilla abandoned camp (the variant for the
 * spawn biome, placed like /place structure, so world generation is untouched) appears as close to
 * the normal spawn as possible, with empty containers. The player lies in its straw bed at night,
 * sees himself from the front for a moment (client), and wakes up in the morning; the straw bed breaks. Spawn
 * stays the normal world spawn. Runs once per world; can be switched off in storyquest-server.json.
 *
 * <p>The camp isn't registered as a structure, so it doesn't count for the "Abandoned Camp" quest,
 * and lying down this way isn't "sleeping in a bed", so it doesn't count for any sleep quest.
 */
public final class StoryIntro {
	/** How long the player lies in the bed before waking up (the client shows the nightmare meanwhile). */
	static final int SLEEP_TICKS = 300;
	private static final int NEW_WORLD_TICKS = 1200;
	private static final List<String> VARIANTS = List.of("bamboo_jungle", "birch_forest", "cherry_grove", "dappled_forest",
		"flower_forest", "forest", "meadow", "old_growth_birch_forest", "old_growth_pine_taiga", "old_growth_spruce_taiga",
		"pale_garden", "savanna", "snowy_taiga", "sparse_jungle", "swamp", "taiga", "windswept_forest", "wooded_badlands");

	public static final AttachmentType<Boolean> DONE = AttachmentRegistry.<Boolean>builder()
		.persistent(Codec.BOOL)
		.initializer(() -> false)
		.buildAndRegister(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro_done"));

	private static final Map<UUID, Sleeper> SLEEPERS = new HashMap<>();

	private record Sleeper(BlockPos bed, int wakeAt) {
	}

	/** Server to client: 0 = the intro starts (lying in the bed), 1 = the player wakes up. */
	public record Stage(int stage) implements CustomPacketPayload {
		public static final Type<Stage> TYPE = new Type<>(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro_stage"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Stage> CODEC =
			ByteBufCodecs.VAR_INT.<RegistryFriendlyByteBuf>cast().map(Stage::new, Stage::stage);

		@Override
		public Type<Stage> type() {
			return TYPE;
		}
	}

	private StoryIntro() {
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Stage.TYPE, Stage.CODEC);
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> start(handler.player)));
		ServerTickEvents.END_SERVER_TICK.register(StoryIntro::tick);
	}

	private static void start(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		ServerLevel overworld = server.overworld();
		if (!ServerConfig.storyIntro() || !server.isSingleplayer() || overworld.getAttachedOrCreate(DONE)
				|| overworld.getGameTime() > NEW_WORLD_TICKS || player.level() != overworld
				|| !ServerPlayNetworking.canSend(player, Stage.TYPE)) {
			return;
		}
		overworld.setAttached(DONE, true);
		// Only for survival-style worlds (Survival, Hardcore, Adventure), not Creative or Spectator.
		if (player.isCreative() || player.isSpectator()) {
			return;
		}
		BlockPos bed = placeCamp(overworld, player.blockPosition());
		if (bed == null) {
			StoryQuest.LOGGER.info("Story intro: no spot for the camp found near spawn, skipping the intro");
			return;
		}
		run(server, "time set midnight");
		player.teleportTo(bed.getX() + 0.5, bed.getY() + 0.6, bed.getZ() + 0.5);
		player.startSleeping(bed);
		SLEEPERS.put(player.getUUID(), new Sleeper(bed, server.getTickCount() + SLEEP_TICKS));
		ServerPlayNetworking.send(player, new Stage(0));
	}

	private static void tick(MinecraftServer server) {
		if (SLEEPERS.isEmpty()) {
			return;
		}
		SLEEPERS.entrySet().removeIf(entry -> {
			if (server.getTickCount() < entry.getValue().wakeAt()) {
				return false;
			}
			ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
			if (player != null) {
				run(server, "time set day");
				BlockPos bed = entry.getValue().bed();
				player.stopSleeping();
				// The straw bed breaks when you get up, and you stand where it was.
				player.level().destroyBlock(bed, false);
				player.teleportTo(bed.getX() + 0.5, bed.getY(), bed.getZ() + 0.5);
				ServerPlayNetworking.send(player, new Stage(1));
			}
			return true;
		});
	}

	/** Places the camp for the spawn biome as close to the spawn as possible; returns its straw bed. */
	private static BlockPos placeCamp(ServerLevel level, BlockPos spawn) {
		String structure = "minecraft:abandoned_camp_" + variantFor(level, spawn);
		Block strawBed = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("straw_bed"));
		for (int distance = 6; distance <= 48; distance += 6) {
			for (int step = 0; step < 8; step++) {
				double angle = step * Math.PI / 4;
				int x = spawn.getX() + (int) Math.round(Math.cos(angle) * distance);
				int z = spawn.getZ() + (int) Math.round(Math.sin(angle) * distance);
				level.getChunk(x >> 4, z >> 4);
				int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
				// Dry, fairly flat ground at about the spawn's height: no water, no cliffs.
				if (!level.getFluidState(new BlockPos(x, y - 1, z)).isEmpty() || !flat(level, x, y, z)
						|| Math.abs(y - spawn.getY()) > 10) {
					continue;
				}
				run(level.getServer(), "place structure " + structure + " " + x + " " + y + " " + z);
				BlockPos bed = find(level, new BlockPos(x, y, z), strawBed);
				if (bed != null) {
					emptyContainers(level, bed);
					return bed;
				}
			}
		}
		return null;
	}

	/** The ground around a spot varies by at most 2 blocks (the camp is about 9 x 9 blocks). */
	private static boolean flat(ServerLevel level, int x, int y, int z) {
		for (int dx = -5; dx <= 5; dx += 5) {
			for (int dz = -5; dz <= 5; dz += 5) {
				int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x + dx, z + dz);
				if (Math.abs(h - y) > 2 || !level.getFluidState(new BlockPos(x + dx, h - 1, z + dz)).isEmpty()) {
					return false;
				}
			}
		}
		return true;
	}

	/** The camp variant whose biomes include the spawn biome; the forest camp otherwise. */
	private static String variantFor(ServerLevel level, BlockPos pos) {
		Holder<Biome> biome = level.getBiome(pos);
		var structures = level.registryAccess().lookupOrThrow(Registries.STRUCTURE);
		for (String variant : VARIANTS) {
			ResourceKey<Structure> key = ResourceKey.create(Registries.STRUCTURE,
				Identifier.withDefaultNamespace("abandoned_camp_" + variant));
			var holder = structures.get(key);
			if (holder.isPresent() && holder.get().value().biomes().contains(biome)) {
				return variant;
			}
		}
		return "forest";
	}

	private static BlockPos find(ServerLevel level, BlockPos center, Block block) {
		for (BlockPos pos : BlockPos.betweenClosed(center.offset(-20, -8, -20), center.offset(20, 8, 20))) {
			if (level.getBlockState(pos).is(block)) {
				return pos.immutable();
			}
		}
		return null;
	}

	/**
	 * An abandoned camp: no loot (the chests', barrels' and pots' loot tables are removed before anyone
	 * opens them) and no light left burning (lanterns are removed).
	 */
	private static void emptyContainers(ServerLevel level, BlockPos bed) {
		for (BlockPos pos : BlockPos.betweenClosed(bed.offset(-24, -10, -24), bed.offset(24, 10, 24))) {
			if (isLantern(level.getBlockState(pos).getBlock())) {
				level.removeBlock(pos, false);
				continue;
			}
			BlockEntity entity = level.getBlockEntity(pos);
			if (entity instanceof RandomizableContainer container) {
				container.setLootTable(null);
			}
			if (entity instanceof Container container) {
				container.clearContent();
			}
		}
	}

	/** Lanterns of every kind (iron, soul, copper), not sea lanterns or jack o'lanterns. */
	private static boolean isLantern(Block block) {
		if (block instanceof net.minecraft.world.level.block.LanternBlock) {
			return true;
		}
		String path = BuiltInRegistries.BLOCK.getKey(block).getPath();
		return path.endsWith("lantern") && !path.equals("sea_lantern") && !path.equals("jack_o_lantern");
	}

	private static void run(MinecraftServer server, String command) {
		CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
		server.getCommands().performPrefixedCommand(source, command);
	}
}
