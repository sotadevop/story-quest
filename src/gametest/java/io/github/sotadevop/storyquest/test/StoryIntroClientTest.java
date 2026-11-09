package io.github.sotadevop.storyquest.test;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.minecraft.server.level.ServerPlayer;

/**
 * Plays the story intro in a real new world and screenshots it: black screen with dots, the fade-in
 * and the world afterwards. Checks the player is not put into a bed (the intro changes nothing).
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
			check(!server.computeOnServer(s -> player(s).isSleeping()), "the intro should not put the player into a bed");
			context.waitTicks(90);
			context.takeScreenshot("intro-02-fade");
			context.waitTicks(60);
			context.takeScreenshot("intro-03-done");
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
