package io.github.sotadevop.storyquest.discovery;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Compostable;
import net.minecraft.world.item.component.CookingFuel;

import java.io.Reader;
import java.util.HashMap;
import java.util.Map;

/**
 * Item values the client can't work out itself in 26.x, sent with the discovery index for the
 * property search: furnace fuel time and compost chance (both point at data-driven number providers
 * now) and what an item brews (brewing recipes are data too).
 *
 * <p>Fuel: every vanilla fuel provider is "burn ticks / speed factor"; the burn ticks are read from
 * the provider's file. Compost: the five vanilla chances by name.
 */
public final class ItemExtras {
	private static final Map<String, Integer> COMPOST = Map.of(
		"compostable/low", 30, "compostable/low_medium", 50, "compostable/medium", 65,
		"compostable/medium_high", 85, "compostable/always_add_one", 100);
	private static Map<String, String> cache;
	private static MinecraftServer cachedFor;

	private ItemExtras() {
	}

	public static synchronized Map<String, String> get(MinecraftServer server, FactIndex facts) {
		if (cache != null && cachedFor == server) {
			return cache;
		}
		Map<String, StringBuilder> out = new HashMap<>();
		Map<String, Integer> fuelTicks = new HashMap<>();
		for (Item item : BuiltInRegistries.ITEM) {
			ItemStack stack = new ItemStack(item);
			String id = BuiltInRegistries.ITEM.getKey(item).toString();
			CookingFuel fuel = stack.get(DataComponents.COOKING_FUEL);
			if (fuel != null) {
				String key = providerKey(CookingFuel.CODEC.encodeStart(JsonOps.INSTANCE, fuel).result().orElse(null), "burn_time");
				int ticks = key == null ? 0 : fuelTicks.computeIfAbsent(key, k -> readTicks(server, k));
				if (ticks > 0) {
					add(out, id, "fuel=" + ticks);
				}
			}
			Compostable compost = stack.get(DataComponents.COMPOSTABLE);
			if (compost != null) {
				String key = providerKey(Compostable.CODEC.encodeStart(JsonOps.INSTANCE, compost).result().orElse(null), "layers");
				Integer chance = key == null ? null : COMPOST.get(key.substring(key.indexOf(':') + 1));
				add(out, id, "compost=" + (chance == null ? 0 : chance));
			}
		}
		facts.brewingIngredients().forEach((id, potions) -> add(out, id, "brew=" + potions));
		Map<String, String> result = new HashMap<>();
		out.forEach((id, sb) -> result.put(id, sb.toString()));
		cache = result;
		cachedFor = server;
		return result;
	}

	private static void add(Map<String, StringBuilder> out, String id, String part) {
		StringBuilder sb = out.computeIfAbsent(id, k -> new StringBuilder());
		if (!sb.isEmpty()) {
			sb.append('|');
		}
		sb.append(part);
	}

	/** The provider id a component field points at ("minecraft:cooking/time_coal"), or null. */
	private static String providerKey(JsonElement json, String field) {
		if (json instanceof JsonObject object && object.get(field) != null && object.get(field).isJsonPrimitive()) {
			return object.get(field).getAsString();
		}
		return null;
	}

	/** The burn ticks of a fuel provider file: the "left" side of its division (or a plain number). */
	private static int readTicks(MinecraftServer server, String key) {
		Identifier id = Identifier.parse(key);
		Identifier file = Identifier.fromNamespaceAndPath(id.getNamespace(), "context_int_provider/" + id.getPath() + ".json");
		return server.getResourceManager().getResource(file).map(resource -> {
			try (Reader reader = resource.openAsReader()) {
				JsonElement json = JsonParser.parseReader(reader);
				if (json.isJsonPrimitive()) {
					return json.getAsInt();
				}
				JsonElement left = json.getAsJsonObject().get("left");
				return left != null && left.isJsonPrimitive() ? left.getAsInt() : 0;
			} catch (Exception e) {
				return 0;
			}
		}).orElse(0);
	}
}
