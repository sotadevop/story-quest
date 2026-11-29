package io.github.sotadevop.storyquest.quest;

import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import io.github.sotadevop.storyquest.StoryQuest;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.resource.v1.DataResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.resource.v1.DataResourceStore;
import net.fabricmc.fabric.api.resource.v1.reloader.SimpleReloadListener;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.PreparableReloadListener;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.util.StrictJsonParser;

/**
 * Loads all questline files when a world starts and on /reload.
 *
 * <p>Files live at data/<namespace>/storyquest/questline/*.json in the mod or any data pack, like
 * recipes or advancements. The "storyquest/" folder keeps them apart from other mods' data.
 *
 * <p>The result is put into Fabric's data resource store, so the server can read it with
 * {@code server.getOrThrow(QuestLoader.BOOK)}. The listener itself keeps no state.
 */
public final class QuestLoader extends SimpleReloadListener<QuestLoader.Result> {

	public static final Identifier ID = Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, "questlines");
	public static final DataResourceStore.Key<QuestBook> BOOK = new DataResourceStore.Key<>();

	private static final FileToIdConverter FILES = FileToIdConverter.json("storyquest/questline");

	/** Parsed files plus everything that went wrong while reading them. */
	record Result(Map<Identifier, Questline> lines, List<String> problems) {
	}

	@Override
	protected Result prepare(PreparableReloadListener.SharedState state) {
		Map<Identifier, Questline> lines = new HashMap<>();
		List<String> problems = new ArrayList<>();

		for (Map.Entry<Identifier, Resource> file : FILES.listMatchingResources(state.resourceManager()).entrySet()) {
			Identifier id = FILES.fileToId(file.getKey());
			try (Reader reader = file.getValue().openAsReader()) {
				JsonElement json = StrictJsonParser.parse(reader);
				// a line for another mod (e.g. the Kingdom tab for KingdomQuest) is only loaded when that mod is there
				if (json.isJsonObject() && json.getAsJsonObject().has("requires_mod")
						&& !FabricLoader.getInstance().isModLoaded(json.getAsJsonObject().get("requires_mod").getAsString())) {
					continue;
				}
				Questline.CODEC.parse(JsonOps.INSTANCE, json)
					.ifSuccess(line -> lines.put(id, line))
					.ifError(error -> problems.add("Questline " + id + " could not be read: " + error.message()));
			} catch (Exception e) {
				problems.add("Questline " + id + " could not be read: " + e.getMessage());
			}
		}
		return new Result(lines, problems);
	}

	@Override
	protected void apply(Result result, PreparableReloadListener.SharedState state) {
		List<String> problems = new ArrayList<>(result.problems());
		QuestBook book = QuestBook.build(result.lines(), problems);

		state.get(DataResourceLoader.DATA_RESOURCE_STORE_KEY).put(BOOK, book);

		for (String problem : problems) {
			StoryQuest.LOGGER.error(problem);
		}
		StoryQuest.LOGGER.info("Loaded {} questlines with {} quests{}", book.lines().size(), book.questCount(),
			problems.isEmpty() ? "" : " (" + problems.size() + " problems, see above)");
	}
}
