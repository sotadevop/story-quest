package io.github.sotadevop.storyquest.discovery;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import io.github.sotadevop.storyquest.StoryQuest;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.resource.v1.DataResourceLoader;
import net.fabricmc.fabric.api.resource.v1.DataResourceStore;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.StrictJsonParser;

/**
 * Loads data/<ns>/storyquest/discovery/*.json on world start and /reload, like the questlines.
 * Also clears the fact index, so recipes and loot from changed data packs are read again.
 */
public final class DiscoveryLoader extends SimpleReloadListener<List<DiscoveryEntry.File>> {

	public static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "discoveries");
	public static final DataResourceStore.Key<DiscoveryBook> BOOK = new DataResourceStore.Key<>();

	private static final FileToIdConverter FILES = FileToIdConverter.json("storyquest/discovery");

	@Override
	protected List<DiscoveryEntry.File> prepare(PreparableReloadListener.SharedState state) {
		List<DiscoveryEntry.File> files = new ArrayList<>();
		for (Map.Entry<Identifier, Resource> file : FILES.listMatchingResources(state.resourceManager()).entrySet()) {
			try (Reader reader = file.getValue().openAsReader()) {
				JsonElement json = StrictJsonParser.parse(reader);
				DiscoveryEntry.File.CODEC.parse(JsonOps.INSTANCE, json)
					.ifSuccess(files::add)
					.ifError(error -> StoryQuest.LOGGER.error("Discovery file {} could not be read: {}", file.getKey(), error.message()));
			} catch (Exception e) {
				StoryQuest.LOGGER.error("Discovery file {} could not be read: {}", file.getKey(), e.getMessage());
			}
		}
		return files;
	}

	@Override
	protected void apply(List<DiscoveryEntry.File> files, PreparableReloadListener.SharedState state) {
		DiscoveryBook book = DiscoveryBook.build(files);
		state.get(DataResourceLoader.DATA_RESOURCE_STORE_KEY).put(BOOK, book);
		FactIndex.invalidate();
		StoryQuest.LOGGER.info("Loaded {} structure entries and {} written discovery entries in total",
			book.structures().size(), files.stream().mapToInt(f -> f.entries().size()).sum());
	}
}
