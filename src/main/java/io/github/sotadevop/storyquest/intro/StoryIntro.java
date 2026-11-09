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
import net.minecraft.core.Direction;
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
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.AbstractBedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The story start in a new Survival/Hardcore/Adventure single player world: you wake up in an
 * abandoned camp near spawn. The world spawn stays the normal one; only the very first spawn is in
 * the camp.
 * <ol>
 * <li>A spot near spawn where a cleared square won't look odd: level natural ground (grass, dirt,
 * sand, snow; never water or ice), as few trees as possible, up to 96 blocks away if needed.</li>
 * <li>Every tree reaching into the area is removed completely (logs and leaves).</li>
 * <li>That square (15 x 15) is cleared and levelled, then the vanilla abandoned camp for the spawn
 * biome is placed on it (like /place structure; world generation is untouched).</li>
 * <li>The camp is stripped to the tent, the fences, one straw bed and a burnt-out campfire.</li>
 * <li>The player lies in the straw bed at night. The client plays the intro and tells the server
 * when it's over (or the server wakes him after 30 s); then it's morning and the bed breaks.</li>
 * </ol>
 * The camp isn't a registered structure, so it doesn't count for the "Abandoned Camp" quest, and
 * lying in it isn't "sleeping in a bed" for any quest.
 */
public final class StoryIntro {
	private static final int TIMEOUT_TICKS = 600;
	private static final int NEW_WORLD_TICKS = 1200;
	private static final int PAD = 7;
	private static final int SEARCH = 96;
	private static final List<String> VARIANTS = List.of("bamboo_jungle", "birch_forest", "cherry_grove", "dappled_forest",
		"flower_forest", "forest", "meadow", "old_growth_birch_forest", "old_growth_pine_taiga", "old_growth_spruce_taiga",
		"pale_garden", "savanna", "snowy_taiga", "sparse_jungle", "swamp", "taiga", "windswept_forest", "wooded_badlands");

	public static final AttachmentType<Boolean> DONE = AttachmentRegistry.<Boolean>builder()
		.persistent(Codec.BOOL)
		.initializer(() -> false)
		.buildAndRegister(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro_done"));

	private static final Map<UUID, Sleeper> SLEEPERS = new HashMap<>();
	/** Set while the intro wakes the player itself, so IntroSleepMixin lets it through. */
	private static boolean waking;

	/** Set by the client while it plays the intro (the client must not wake the player either). */
	public static volatile boolean clientIntro;

	/** Whether the player lies in the intro's bed and must not be woken by the game (see IntroSleepMixin). */
	public static boolean holdsInBed(net.minecraft.world.entity.LivingEntity entity) {
		if (!(entity instanceof net.minecraft.world.entity.player.Player player)) {
			return false;
		}
		return player.level().isClientSide() ? clientIntro : !waking && SLEEPERS.containsKey(player.getUUID());
	}

	private record Sleeper(BlockPos bed, int deadline) {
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

	/** Client to server: the intro has played to the end, wake me up. */
	public record Finished() implements CustomPacketPayload {
		public static final Type<Finished> TYPE = new Type<>(Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "intro_finished"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Finished> CODEC = StreamCodec.unit(new Finished());

		@Override
		public Type<Finished> type() {
			return TYPE;
		}
	}

	private StoryIntro() {
	}

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Stage.TYPE, Stage.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Finished.TYPE, Finished.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(Finished.TYPE, (payload, context) -> wake(context.player()));
		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() -> start(handler.player)));
		ServerTickEvents.END_SERVER_TICK.register(StoryIntro::tick);
	}

	private static void start(ServerPlayer player) {
		MinecraftServer server = player.level().getServer();
		ServerLevel overworld = server.overworld();
		if (!ServerConfig.storyIntro() || overworld.getAttachedOrCreate(DONE)) {
			return;
		}
		if (!server.isSingleplayer() || overworld.getGameTime() > NEW_WORLD_TICKS || player.level() != overworld
				|| !ServerPlayNetworking.canSend(player, Stage.TYPE)) {
			StoryQuest.LOGGER.info("Story intro: skipped (singleplayer {}, game time {}, in overworld {}, client has StoryQuest {})",
				server.isSingleplayer(), overworld.getGameTime(), player.level() == overworld, ServerPlayNetworking.canSend(player, Stage.TYPE));
			return;
		}
		overworld.setAttached(DONE, true);
		// Only for survival-style worlds (Survival, Hardcore, Adventure), not Creative or Spectator.
		// The game test sets storyquest.introTest to run it in its creative test world.
		if ((player.isCreative() || player.isSpectator()) && !Boolean.getBoolean("storyquest.introTest")) {
			StoryQuest.LOGGER.info("Story intro: skipped in Creative/Spectator");
			return;
		}
		BlockPos bed = buildCamp(overworld, player.blockPosition());
		if (bed == null) {
			StoryQuest.LOGGER.info("Story intro: no good spot for the camp near spawn, starting normally");
			return;
		}
		// Early night: dark sky, but still enough light to see the camp in the camera flight.
		run(server, "time set 13500");
		player.teleportTo(bed.getX() + 0.5, bed.getY() + 0.6, bed.getZ() + 0.5);
		boolean sleeping = player.startSleeping(bed);
		StoryQuest.LOGGER.info("Story intro: camp at {}, straw bed {} ({}), sleeping {}", player.blockPosition(), bed,
			level(player).getBlockState(bed), sleeping);
		SLEEPERS.put(player.getUUID(), new Sleeper(bed, server.getTickCount() + TIMEOUT_TICKS));
		ServerPlayNetworking.send(player, new Stage(0));
	}

	/** Safety net: if the client never says the intro is over, wake the player anyway. */
	private static void tick(MinecraftServer server) {
		if (SLEEPERS.isEmpty()) {
			return;
		}
		for (UUID id : List.copyOf(SLEEPERS.keySet())) {
			if (server.getTickCount() >= SLEEPERS.get(id).deadline()) {
				ServerPlayer player = server.getPlayerList().getPlayer(id);
				if (player != null) {
					wake(player);
				} else {
					SLEEPERS.remove(id);
				}
			}
		}
	}

	private static ServerLevel level(ServerPlayer player) {
		return player.level();
	}

	private static void wake(ServerPlayer player) {
		Sleeper sleeper = SLEEPERS.remove(player.getUUID());
		if (sleeper == null) {
			return;
		}
		StoryQuest.LOGGER.info("Story intro: waking up (still sleeping: {})", player.isSleeping());
		run(player.level().getServer(), "time set day");
		BlockPos bed = sleeper.bed();
		ServerLevel level = player.level();
		// The straw bed is gone when you get up (removed first, so nothing drops), and you stand where it was.
		BlockState state = level.getBlockState(bed);
		if (state.getBlock() instanceof AbstractBedBlock) {
			level.setBlock(bed.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING)), Blocks.AIR.defaultBlockState(),
				Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS);
			level.setBlock(bed, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS);
		}
		waking = true;
		try {
			player.stopSleeping();
		} finally {
			waking = false;
		}
		player.teleportTo(bed.getX() + 0.5, bed.getY(), bed.getZ() + 0.5);
		level.getEntitiesOfClass(ItemEntity.class, new AABB(bed).inflate(4)).forEach(Entity::discard);
		ServerPlayNetworking.send(player, new Stage(1));
	}

	// ---------------------------------------------------------------- The camp

	private record Site(int x, int y, int z, double score) {
	}

	/** Builds the camp near spawn and returns its straw bed, or null if there is no good spot. */
	private static BlockPos buildCamp(ServerLevel level, BlockPos spawn) {
		Site site = findSite(level, spawn);
		if (site == null) {
			return null;
		}
		StoryQuest.LOGGER.info("Story intro: camp site {} {} {} (score {}) for spawn {}", site.x(), site.y(), site.z(), site.score(), spawn);
		String structure = "minecraft:abandoned_camp_" + variantFor(level, new BlockPos(site.x(), site.y(), site.z()));
		BlockState surface = level.getBlockState(new BlockPos(site.x(), site.y() - 1, site.z()));
		removeTrees(level, site);
		clearPad(level, site, surface);
		run(level.getServer(), "place structure " + structure + " " + site.x() + " " + site.y() + " " + site.z());
		return strip(level, site, surface);
	}

	/**
	 * The best spot within 64 blocks: the 15 x 15 square must be dry and vary at most 2 blocks in
	 * height; fewer tree parts, flatter ground and being closer to spawn score better.
	 */
	private static Site findSite(ServerLevel level, BlockPos spawn) {
		Site best = null;
		for (int distance = 0; distance <= SEARCH; distance += 12) {
			int steps = distance == 0 ? 1 : 8 + distance / 6;
			for (int step = 0; step < steps; step++) {
				double angle = step * 2 * Math.PI / steps;
				int x = spawn.getX() + (int) Math.round(Math.cos(angle) * distance);
				int z = spawn.getZ() + (int) Math.round(Math.sin(angle) * distance);
				Site site = rate(level, x, z, distance);
				if (site != null && (best == null || site.score() < best.score())) {
					best = site;
				}
			}
			// A spot with level ground and no trees: no need to look further away.
			if (best != null && best.score() <= distance / 4.0 + 20) {
				break;
			}
		}
		return best;
	}

	private static Site rate(ServerLevel level, int cx, int cz, int distance) {
		int min = Integer.MAX_VALUE;
		int max = Integer.MIN_VALUE;
		Map<Integer, Integer> counts = new HashMap<>();
		int trees = 0;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int dx = -PAD; dx <= PAD; dx++) {
			for (int dz = -PAD; dz <= PAD; dz++) {
				int x = cx + dx;
				int z = cz + dz;
				int h = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
				BlockState ground = level.getBlockState(pos.set(x, h - 1, z));
				// Only natural ground a camp would stand on: no water, ice, rock, logs or leaves.
				if (!ground.getFluidState().isEmpty() || !goodGround(ground)) {
					return null;
				}
				min = Math.min(min, h);
				max = Math.max(max, h);
				counts.merge(h, 1, Integer::sum);
				if ((dx & 1) == 0 && (dz & 1) == 0) {
					for (int y = h; y < h + 12; y++) {
						BlockState state = level.getBlockState(pos.set(x, y, z));
						if (state.is(BlockTags.LOGS)) {
							trees += 10;
						} else if (state.is(BlockTags.LEAVES)) {
							trees++;
						}
					}
				}
			}
		}
		if (max - min > 2) {
			return null;
		}
		int ground = counts.entrySet().stream().max(Map.Entry.comparingByValue()).get().getKey();
		return new Site(cx, ground, cz, trees * 4 + (max - min) * 20 + distance / 4.0);
	}

	/** Natural ground a camp would stand on. Not water, ice, stone, gravel, mud, logs or leaves. */
	private static final java.util.Set<String> GROUND = java.util.Set.of("grass_block", "dirt", "coarse_dirt", "podzol",
		"rooted_dirt", "mycelium", "moss_block", "pale_moss_block", "sand", "red_sand", "snow_block", "dirt_path");

	private static boolean goodGround(BlockState state) {
		String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
		return GROUND.contains(id);
	}

	/**
	 * Removes every tree that stands on or reaches into the camp's area, completely: all connected
	 * logs, and the leaves around them. Done before levelling, so no half trees are left.
	 */
	private static void removeTrees(ServerLevel level, Site site) {
		int reach = PAD + 4;
		java.util.Set<BlockPos> logs = new java.util.HashSet<>();
		java.util.ArrayDeque<BlockPos> queue = new java.util.ArrayDeque<>();
		for (BlockPos pos : BlockPos.betweenClosed(site.x() - reach, site.y() - 2, site.z() - reach,
				site.x() + reach, site.y() + 30, site.z() + reach)) {
			if (level.getBlockState(pos).is(BlockTags.LOGS) && logs.add(pos.immutable())) {
				queue.add(pos.immutable());
			}
		}
		while (!queue.isEmpty() && logs.size() < 4000) {
			BlockPos pos = queue.poll();
			for (BlockPos next : BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1))) {
				if (Math.abs(next.getX() - site.x()) <= reach + 12 && Math.abs(next.getZ() - site.z()) <= reach + 12
						&& level.getBlockState(next).is(BlockTags.LOGS) && logs.add(next.immutable())) {
					queue.add(next.immutable());
				}
			}
		}
		for (BlockPos log : logs) {
			level.setBlock(log, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS);
		}
		for (BlockPos log : logs) {
			for (BlockPos leaf : BlockPos.betweenClosed(log.offset(-4, -2, -4), log.offset(4, 4, 4))) {
				if (level.getBlockState(leaf).is(BlockTags.LEAVES)) {
					level.setBlock(leaf, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_SUPPRESS_DROPS);
				}
			}
		}
		StoryQuest.LOGGER.info("Story intro: removed {} log blocks of trees around the camp", logs.size());
	}

	/** Clears and levels the square: everything above the ground goes, holes are filled with soil. */
	private static void clearPad(ServerLevel level, Site site, BlockState surface) {
		BlockState filler = surface.is(Blocks.GRASS_BLOCK) || surface.is(Blocks.PODZOL) || surface.is(Blocks.MYCELIUM)
			? Blocks.DIRT.defaultBlockState() : surface;
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
		for (int dx = -PAD; dx <= PAD; dx++) {
			for (int dz = -PAD; dz <= PAD; dz++) {
				int x = site.x() + dx;
				int z = site.z() + dz;
				for (int y = site.y() + 24; y >= site.y(); y--) {
					if (!level.getBlockState(pos.set(x, y, z)).isAir()) {
						level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
					}
				}
				for (int y = site.y() - 4; y < site.y() - 1; y++) {
					BlockState state = level.getBlockState(pos.set(x, y, z));
					if (state.isAir() || !state.getFluidState().isEmpty() || state.canBeReplaced()) {
						level.setBlock(pos, filler, Block.UPDATE_CLIENTS);
					}
				}
				level.setBlock(pos.set(x, site.y() - 1, z), surface, Block.UPDATE_CLIENTS);
			}
		}
	}

	/**
	 * Keeps the tent, the fences, one straw bed and a burnt-out campfire. Chests, barrels, pots,
	 * lanterns, torches, other beds, suspicious blocks, item frames and dropped items are removed;
	 * anything removed below the ground is filled with soil. Returns the kept straw bed.
	 */
	private static BlockPos strip(ServerLevel level, Site site, BlockState surface) {
		Block strawBed = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("straw_bed"));
		BlockPos center = new BlockPos(site.x(), site.y(), site.z());
		BlockPos low = center.offset(-PAD - 3, -4, -PAD - 3);
		BlockPos high = center.offset(PAD + 3, 12, PAD + 3);
		BlockPos keep = null;
		List<BlockPos> beds = new ArrayList<>();
		for (BlockPos pos : BlockPos.betweenClosed(low, high)) {
			BlockState state = level.getBlockState(pos);
			if (state.getBlock() instanceof AbstractBedBlock && state.hasProperty(BlockStateProperties.BED_PART)
					&& state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT) {
				beds.add(pos.immutable());
			}
		}
		for (BlockPos bed : beds) {
			if (level.getBlockState(bed).is(strawBed) && (keep == null || bed.distSqr(center) < keep.distSqr(center))) {
				keep = bed;
			}
		}
		for (BlockPos pos : BlockPos.betweenClosed(low, high)) {
			BlockState state = level.getBlockState(pos);
			if (state.isAir()) {
				continue;
			}
			if (state.getBlock() instanceof AbstractBedBlock) {
				// The head lies in the bed's facing direction from the foot.
				BlockPos foot = state.getValue(BlockStateProperties.BED_PART) == BedPart.FOOT ? pos
					: pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getOpposite());
				if (!foot.equals(keep)) {
					level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
				}
				continue;
			}
			if (state.hasProperty(BlockStateProperties.LIT) && state.is(BlockTags.CAMPFIRES)) {
				level.setBlock(pos, state.setValue(BlockStateProperties.LIT, false), Block.UPDATE_ALL);
				continue;
			}
			BlockEntity entity = level.getBlockEntity(pos);
			String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
			boolean remove = entity instanceof Container || path.startsWith("suspicious_")
				|| (path.endsWith("lantern") && !path.equals("sea_lantern") && !path.equals("jack_o_lantern"))
				|| path.endsWith("torch") || path.endsWith("wall_torch");
			if (remove) {
				if (entity instanceof Container container) {
					container.clearContent();
				}
				BlockState replacement = pos.getY() < site.y() - 1 ? Blocks.DIRT.defaultBlockState()
					: pos.getY() == site.y() - 1 ? surface : Blocks.AIR.defaultBlockState();
				level.setBlock(pos, replacement, Block.UPDATE_ALL);
			}
		}
		AABB box = new AABB(low.getX(), low.getY(), low.getZ(), high.getX() + 1, high.getY() + 1, high.getZ() + 1);
		for (Entity entity : level.getEntitiesOfClass(Entity.class, box,
				e -> e instanceof HangingEntity || e instanceof ItemEntity
					|| BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath().equals("armor_stand"))) {
			entity.discard();
		}
		if (keep == null) {
			// This camp had no straw bed: put one next to the middle.
			keep = center.relative(Direction.SOUTH, 2);
			BlockState foot = strawBed.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
				.setValue(BlockStateProperties.BED_PART, BedPart.FOOT);
			level.setBlock(keep, foot, Block.UPDATE_ALL);
			level.setBlock(keep.north(), foot.setValue(BlockStateProperties.BED_PART, BedPart.HEAD), Block.UPDATE_ALL);
		}
		return keep;
	}

	/** The camp variant whose biomes include this biome; the forest camp otherwise. */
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

	private static void run(MinecraftServer server, String command) {
		CommandSourceStack source = server.createCommandSourceStack().withSuppressedOutput();
		server.getCommands().performPrefixedCommand(source, command);
	}
}
