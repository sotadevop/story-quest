package io.github.sotadevop.storyquest.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;

/**
 * Plays the story intro in a real new world and screenshots every phase: black screen with dots,
 * third person in the straw bed, first person, awake, and the camp from above. Checks that the
 * player really lies in the bed during the intro and stands after it, and that the bed is gone.
 */
public class StoryIntroClientTest implements FabricClientGameTest {
	@Override
	public void runTest(ClientGameTestContext context) {
		// The test world is a Creative world; the intro normally skips Creative.
		System.setProperty("storyquest.introTest", "true");
		try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
			TestServerContext server = singleplayer.getServer();
			context.waitTicks(40);
			context.takeScreenshot("intro-01-black");
			check(server.computeOnServer(s -> player(s).isSleeping()), "the player should lie in the straw bed during the intro");
			BlockPos bed = server.computeOnServer(s -> player(s).getSleepingPos().orElse(BlockPos.ZERO));
			context.waitTicks(95);
			context.takeScreenshot("intro-02-flight-start");
			context.waitTicks(70);
			context.takeScreenshot("intro-03-flight-middle");
			context.waitTicks(60);
			context.takeScreenshot("intro-04-flight-end");
			check(server.computeOnServer(s -> player(s).isSleeping()), "the player should still lie in bed during the flight");
			context.waitTicks(60);
			context.takeScreenshot("intro-05-first-person");
			context.waitTicks(120);
			context.takeScreenshot("intro-06-awake");
			check(!server.computeOnServer(s -> player(s).isSleeping()), "the player should be awake after the intro");
			Block strawBed = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("straw_bed"));
			check(server.computeOnServer(s -> player(s).getInventory().countItem(strawBed.asItem()) == 0
				&& s.overworld().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
					new net.minecraft.world.phys.AABB(bed).inflate(5)).isEmpty()), "no straw bed should drop when waking up");
			check(!server.computeOnServer(s -> s.overworld().getBlockState(bed).is(strawBed)), "the straw bed should be gone after waking up");
			server.runCommand("gamemode spectator @a");
			server.runCommand("tp @a " + bed.getX() + " " + (bed.getY() + 18) + " " + (bed.getZ() + 6) + " 180 60");
			context.waitTicks(40);
			context.takeScreenshot("intro-07-camp");
			server.runCommand("tp @a " + bed.getX() + " " + (bed.getY() + 30) + " " + bed.getZ() + " 0 90");
			context.waitTicks(40);
			context.takeScreenshot("intro-08-camp-top");
		}
	}

	private static ServerPlayer player(net.minecraft.server.MinecraftServer server) {
		return server.getPlayerList().getPlayers().getFirst();
	}

	private static void check(boolean ok, String message) {
		if (!ok) {
			throw new AssertionError(message);
		}
	}
}
