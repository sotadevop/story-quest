package io.github.sotadevop.storyquest.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import io.github.sotadevop.storyquest.StoryQuest;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * Client settings, saved as config/storyquest.json in the game folder.
 * Client-only on purpose: these are personal display choices, not part of the world.
 */
public final class ClientConfig {

	private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("storyquest.json");
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

	/**
	 * The saved values. Fields are read and written by Gson, so names are the JSON keys.
	 * A setting missing from an older file keeps the default given here.
	 */
	private static final class Values {
		/** Only read from older files: the theme was a dark mode on/off switch before 1.5. */
		Boolean darkMode;
		/** "auto" (follow the resource pack's windows), "light" or "dark". */
		String theme;
		boolean showTracker = true;
		/** "modern" (rounded, flat) or "vanilla" (square, bevelled), for all of the mod's own screens. */
		String style = "modern";
		/** How the Quests tab shows a questline: "list" or "map". */
		String questView = "list";
		/** "Locate nearest" in Discoveries. Off by default: it makes exploring much easier. */
		boolean locator = false;
		/** Spoilers: show every quest and tab from the start instead of uncovering them step by step. */
		boolean showAllQuests = false;
		/** The one-time explanations of the Discoveries and Guide tabs were confirmed. */
		boolean seenDiscoveriesIntro = false;
		boolean seenGuideIntro = false;
		boolean seenKingdomIntro;
	}

	private static Values values = new Values();

	private ClientConfig() {
	}

	public static void load() {
		if (!Files.exists(FILE)) {
			return;
		}
		try (Reader reader = Files.newBufferedReader(FILE)) {
			Values loaded = GSON.fromJson(reader, Values.class);
			if (loaded != null) {
				values = loaded;
			}
		} catch (IOException | RuntimeException e) {
			// A broken file must not stop the game; defaults are used and the file is rewritten on next save.
			StoryQuest.LOGGER.warn("Could not read {}, using defaults", FILE, e);
		}
	}

	private static void save() {
		try (Writer writer = Files.newBufferedWriter(FILE)) {
			GSON.toJson(values, writer);
		} catch (IOException e) {
			StoryQuest.LOGGER.warn("Could not save {}", FILE, e);
		}
	}

	/** The saved theme; an older file's dark mode switch becomes "dark", otherwise "auto". */
	public static String theme() {
		if (values.theme == null) {
			return Boolean.TRUE.equals(values.darkMode) ? "dark" : "auto";
		}
		return values.theme;
	}

	public static void setTheme(String theme) {
		values.theme = theme;
		values.darkMode = null;
		save();
	}

	/** Dark colors right now: chosen, or picked from the resource pack when the theme is "auto". */
	public static boolean darkMode() {
		return switch (theme()) {
			case "dark" -> true;
			case "light" -> false;
			default -> PackTheme.dark();
		};
	}

	public static boolean showTracker() {
		return values.showTracker;
	}

	public static void setShowTracker(boolean show) {
		values.showTracker = show;
		save();
	}

	public static boolean modernStyle() {
		return !"vanilla".equals(values.style);
	}

	public static void setModernStyle(boolean modern) {
		values.style = modern ? "modern" : "vanilla";
		save();
	}

	public static boolean locator() {
		return values.locator;
	}

	public static void setLocator(boolean on) {
		values.locator = on;
		save();
	}

	public static boolean showAllQuests() {
		return values.showAllQuests;
	}

	public static void setShowAllQuests(boolean on) {
		values.showAllQuests = on;
		save();
	}

	/** Whether the one-time explanation of a tab (1 = Discoveries, 2 = Guide, 3 = Kingdom) was confirmed. */
	public static boolean seenIntro(int tab) {
		return tab == 1 ? values.seenDiscoveriesIntro : tab == 3 ? values.seenKingdomIntro : values.seenGuideIntro;
	}

	public static void setSeenIntro(int tab) {
		if (tab == 1) {
			values.seenDiscoveriesIntro = true;
		} else if (tab == 3) {
			values.seenKingdomIntro = true;
		} else {
			values.seenGuideIntro = true;
		}
		save();
	}

	public static boolean mapView() {
		return "map".equals(values.questView);
	}

	public static void setMapView(boolean map) {
		values.questView = map ? "map" : "list";
		save();
	}
}
