package io.github.sotadevop.storyquest;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Server settings, saved as config/storyquest-server.json. In singleplayer the built-in server
 * uses the same file. Written with the defaults on first start, so admins can find and edit it.
 */
public final class ServerConfig {

	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("storyquest-server.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	private static final class Values {
		/**
		 * Whether players may use "Locate nearest" in Discoveries (they also have to turn it on in
		 * their own settings). Server owners who think it makes exploring too easy can switch it off.
		 */
		boolean allowLocator = true;
		/** The story start in new single player worlds: waking up in an abandoned camp. */
		boolean storyIntro = true;
	}

	private static Values values = new Values();

	private ServerConfig() {
	}

	public static void load() {
		if (Files.exists(FILE)) {
			try (Reader reader = Files.newBufferedReader(FILE)) {
				Values loaded = GSON.fromJson(reader, Values.class);
				if (loaded != null) {
					values = loaded;
				}
			} catch (IOException | RuntimeException e) {
				StoryQuest.LOGGER.warn("Could not read {}, using defaults", FILE, e);
			}
		}
		try (Writer writer = Files.newBufferedWriter(FILE)) {
			GSON.toJson(values, writer);
		} catch (IOException e) {
			StoryQuest.LOGGER.warn("Could not write {}", FILE, e);
		}
	}

	public static boolean allowLocator() {
		return values.allowLocator;
	}

	public static boolean storyIntro() {
		return values.storyIntro;
	}
}
