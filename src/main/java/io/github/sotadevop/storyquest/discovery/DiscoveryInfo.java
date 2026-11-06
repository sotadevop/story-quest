package io.github.sotadevop.storyquest.discovery;

import io.github.sotadevop.storyquest.network.DiscoveryPayloads;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads.Icon;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads.Row;
import io.github.sotadevop.storyquest.network.DiscoveryPayloads.Section;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;

/**
 * Builds the content of one Discoveries entry: the written sections from data, then the facts
 * from the game data. An entry you haven't found yet shows how to get there (its hint, where to
 * look, recipes, loot, drops, biomes); what it is and what to do there show once you've found it.
 */
public final class DiscoveryInfo {

	/** "Used to make" can list hundreds of items; it shows this many until "Show all" is clicked. */
	private static final int USED_IN_PREVIEW = 36;
	private static final int MAX_SOURCES = 12;
	private static final int MAX_BIOMES = 15;
	/** Generating in more Overworld biomes than this reads as "almost everywhere". */
	private static final int MOST_BIOMES = 40;
	private static final int MAX_RECIPES = 4;
	/** An axe strips dozens of blocks; its row shows this many until "Show all". */
	private static final int INTERACTION_ICONS = 12;

	private DiscoveryInfo() {
	}

	public static DiscoveryPayloads.Info build(MinecraftServer server, DiscoveryBook book, String key, boolean unlocked) {
		Optional<Category> category = Category.ofKey(key);
		if (category.isEmpty()) {
			return new DiscoveryPayloads.Info(key, false, List.of());
		}
		Optional<DiscoveryEntry> entry = book.entryOrTag(key);
		FactIndex facts = FactIndex.get(server, book);
		String id = Category.idOf(key);
		List<Section> sections = new ArrayList<>();

		if (!unlocked) {
			// Not found yet: everything that gets you there (where to look, recipes, loot, drops,
			// biomes). What it is and what to do there waits until you find it.
			boolean item = category.get() == Category.ITEM;
			entry.flatMap(DiscoveryEntry::hint).ifPresent(hint -> sections.add(text(item ? "How to get it" : "How to find it", hint)));
			entry.flatMap(DiscoveryEntry::where).ifPresent(where -> sections.add(text("Where to find it", where)));
		} else {
			entry.ifPresent(e -> written(sections, e, category.get()));
		}
		facts(server, sections, facts, book, category.get(), id);
		// Related quests are shown by the client, which can link them to the journal (see ClientDiscoveries).
		return new DiscoveryPayloads.Info(key, unlocked, sections);
	}

	private static void facts(MinecraftServer server, List<Section> sections, FactIndex facts, DiscoveryBook book,
			Category category, String id) {
		switch (category) {
			case ENCHANTMENT -> enchantmentFacts(server, sections, id);
			case EFFECT -> effectFacts(sections, facts, id);
			case STRUCTURE -> structureFacts(sections, facts, id);
			case FEATURE -> lootSections(sections, facts, id);
			case BIOME -> biomeFacts(sections, facts, book, Identifier.parse(id));
			case MOB -> Catalog.mobById(id).ifPresent(type -> mobFacts(sections, facts, type));
			case ITEM -> parseItem(id).ifPresent(item -> itemFacts(sections, facts, item));
		}
	}


	private static void written(List<Section> sections, DiscoveryEntry e, Category category) {
		e.what().ifPresent(t -> sections.add(text(category == Category.ITEM ? "What it's for" : "What it is", t)));
		e.where().ifPresent(t -> sections.add(text("Where to find it", t)));
		e.there().ifPresent(t -> sections.add(text(category == Category.MOB ? "How it behaves" : "What's there", t)));
		e.get().ifPresent(t -> sections.add(text("What you can get", t)));
		e.todo().ifPresent(t -> sections.add(text(category == Category.STRUCTURE ? "What to do there" : "What to do", t)));
		e.dangers().ifPresent(t -> sections.add(new Section("Dangers", Component.literal(t), List.of(), true)));
	}

	private static void structureFacts(List<Section> sections, FactIndex facts, String id) {
		lootSections(sections, facts, id);
		Set<Identifier> biomes = facts.structureBiomes.getOrDefault(id, Set.of());
		if (!biomes.isEmpty()) {
			sections.add(new Section("Appears in", join(biomes.stream().map(DiscoveryTracker::biomeName).toList()), List.of(), false));
		}
	}

	/**
	 * One section per loot source ("Loot: Vault", "Loot: Chest: Supply"), the rarest source first,
	 * and inside each the rarest item first. The chance shows in the item's tooltip.
	 */
	private static void lootSections(List<Section> sections, FactIndex facts, String id) {
		Map<String, Map<Item, Double>> groups = facts.structureLoot.getOrDefault(id, Map.of());
		List<Map.Entry<String, Map<Item, Double>>> sorted = new ArrayList<>(groups.entrySet());
		sorted.removeIf(e -> e.getValue().isEmpty());
		sorted.sort(Comparator.comparingDouble(e -> rarest(e.getValue())));
		for (Map.Entry<String, Map<Item, Double>> group : sorted) {
			sections.add(new Section("Loot: " + group.getKey(), Component.empty(),
				List.of(new Row(byRarity(group.getValue()), Component.empty())), false));
		}
	}

	private static double rarest(Map<Item, Double> chances) {
		return chances.values().stream().mapToDouble(Double::doubleValue).min().orElse(1);
	}

	/** Rarest first; equal chances keep the data order. */
	private static List<Icon> byRarity(Map<Item, Double> chances) {
		List<Map.Entry<Item, Double>> list = new ArrayList<>(chances.entrySet());
		list.sort(Comparator.comparingDouble(Map.Entry::getValue));
		return list.stream().map(e -> new Icon(e.getKey(), 1, (float) (double) e.getValue())).toList();
	}

	private static void biomeFacts(List<Section> sections, FactIndex facts, DiscoveryBook book, Identifier biome) {
		Set<EntityType<?>> mobs = facts.biomeMobs.getOrDefault(biome, Set.of());
		List<EntityType<?>> shown = mobs.stream().filter(Catalog::isDiscoverableMob).toList();
		if (!shown.isEmpty()) {
			List<Icon> icons = shown.stream().map(t -> new Icon(Catalog.mobIcon(t), 1)).toList();
			sections.add(new Section("Mobs living here", join(shown.stream().map(t -> (Component) Component.translatable(t.getDescriptionId())).toList()),
				List.of(new Row(icons, Component.empty())), false));
		}
		Set<String> structures = facts.biomeStructures.getOrDefault(biome, Set.of());
		if (!structures.isEmpty()) {
			List<Component> names = structures.stream()
				.map(s -> (Component) Component.literal(book.entry(Category.STRUCTURE.key(s)).flatMap(DiscoveryEntry::name).orElse(s)))
				.toList();
			sections.add(new Section("Structures here", join(names), List.of(), false));
		}
	}

	private static void mobFacts(List<Section> sections, FactIndex facts, EntityType<?> type) {
		interactions(sections, "What you can do with it", facts.mobInteractions.getOrDefault(type, List.of()));
		Map<Item, Double> drops = facts.mobDrops.getOrDefault(type, Map.of());
		if (!drops.isEmpty()) {
			sections.add(new Section("Drops", Component.empty(), List.of(new Row(byRarity(drops), Component.empty())), false));
		}
		Set<Identifier> biomes = facts.mobBiomes.getOrDefault(type, Set.of());
		if (!biomes.isEmpty()) {
			sections.add(new Section("Spawns naturally in", join(biomes.stream().map(DiscoveryTracker::biomeName).toList()), List.of(), false));
		}
	}

	// ------------------------------------------------------------------ enchantments and effects

	private static void enchantmentFacts(MinecraftServer server, List<Section> sections, String id) {
		Registry<Enchantment> registry = server.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
		Optional<Holder.Reference<Enchantment>> found = registry.get(ResourceKey.create(Registries.ENCHANTMENT, Identifier.parse(id)));
		if (found.isEmpty()) {
			return;
		}
		Holder<Enchantment> holder = found.get();
		Enchantment enchantment = holder.value();
		int max = enchantment.getMaxLevel();
		sections.add(text("Levels", max == 1 ? "Only one level." : "Level I to " + roman(max) + "."));

		List<Icon> items = enchantment.definition().supportedItems().stream().map(h -> new Icon(h.value(), 1)).toList();
		if (!items.isEmpty()) {
			sections.add(new Section("Works on", Component.empty(),
				List.of(new Row(items, Component.empty(), items.size() > USED_IN_PREVIEW ? USED_IN_PREVIEW : 0)), false));
		}
		List<Component> exclusive = enchantment.exclusiveSet().stream().filter(h -> !h.equals(holder))
			.map(h -> h.value().description()).toList();
		if (!exclusive.isEmpty()) {
			sections.add(new Section("Can't be combined with", join(exclusive), List.of(), false));
		}

		List<Row> rows = new ArrayList<>();
		boolean table = holder.is(EnchantmentTags.IN_ENCHANTING_TABLE);
		rows.add(new Row(List.of(), Component.literal(table
			? "Enchanting table: yes (with enough bookshelves and levels for the higher levels)"
			: "Enchanting table: no, it's a treasure enchantment")));
		if (holder.is(EnchantmentTags.TRADEABLE)) {
			rows.add(new Row(List.of(), Component.literal("Librarian villagers can sell it as an enchanted book")));
		}
		if (holder.is(EnchantmentTags.CURSE)) {
			rows.add(new Row(List.of(), Component.literal("A curse: it only comes with loot you find, never by choice")));
		}
		rows.add(new Row(List.of(), Component.literal("Combine books and items in an anvil to put it on an item")));
		sections.add(new Section("Where it comes from", Component.empty(), rows, false));
	}

	private static void effectFacts(List<Section> sections, FactIndex facts, String id) {
		Optional<Holder.Reference<MobEffect>> found = BuiltInRegistries.MOB_EFFECT.get(Identifier.parse(id));
		if (found.isEmpty()) {
			return;
		}
		Holder<MobEffect> effect = found.get();
		MobEffectCategory kind = effect.value().getCategory();
		sections.add(text("Type", switch (kind) {
			case BENEFICIAL -> "Good for you.";
			case HARMFUL -> "Bad for you.";
			default -> "Neither good nor bad.";
		}));

		List<Row> rows = new ArrayList<>();
		for (Holder.Reference<Potion> potion : BuiltInRegistries.POTION.listElements().toList()) {
			for (MobEffectInstance instance : potion.value().getEffects()) {
				if (instance.getEffect().equals(effect)) {
					String level = instance.getAmplifier() > 0 ? " " + roman(instance.getAmplifier() + 1) : "";
					String duration = instance.getDuration() > 20 ? " - " + time(instance.getDuration()) : " - instant";
					// The ingredients in brewing order, starting with a water bottle.
					List<Icon> steps = facts.brewingSteps(potion.key().identifier().toString()).stream()
						.map(item -> new Icon(item, 1)).toList();
					MutableComponent label = Component.translatable("item.minecraft.potion.effect." + potion.value().name())
						.append(level + duration);
					if (!steps.isEmpty()) {
						label.append(": water bottle, then these left to right");
					}
					rows.add(new Row(steps, label));
				}
			}
		}
		if (!rows.isEmpty()) {
			sections.add(new Section("Potions with it", Component.literal("Add gunpowder for a splash potion (same length), then dragon's breath for a lingering one (a quarter as long)."), rows, false));
		}
	}

	private static String time(int ticks) {
		int seconds = ticks / 20;
		return seconds / 60 + ":" + String.format(java.util.Locale.ROOT, "%02d", seconds % 60);
	}

	private static String roman(int n) {
		String[] numerals = {"", "I", "II", "III", "IV", "V", "VI", "VII", "VIII", "IX", "X"};
		return n >= 0 && n < numerals.length ? numerals[n] : String.valueOf(n);
	}

	// ------------------------------------------------------------------ weapons

	/**
	 * Damage and speed of a weapon, from the item's own attribute modifiers: a player hits with 1
	 * damage and 4 attacks per second, and the weapon adds to both. Without enchantments; critical
	 * hits do 50% more, and the mace and spear charge attacks depend on fall height and speed.
	 */
	private static void weaponFacts(List<Section> sections, Item item) {
		ItemStack stack = new ItemStack(item);
		ItemAttributeModifiers modifiers = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
		if (modifiers == null) {
			return;
		}
		double[] damage = {1};
		double[] speed = {4};
		boolean[] weapon = {false};
		modifiers.forEach(EquipmentSlot.MAINHAND, (attribute, modifier) -> {
			if (modifier.operation() != AttributeModifier.Operation.ADD_VALUE) {
				return;
			}
			if (attribute.equals(Attributes.ATTACK_DAMAGE)) {
				damage[0] += modifier.amount();
				weapon[0] = true;
			} else if (attribute.equals(Attributes.ATTACK_SPEED)) {
				speed[0] += modifier.amount();
			}
		});
		if (!weapon[0] || speed[0] <= 0) {
			return;
		}
		List<Row> rows = new ArrayList<>();
		rows.add(new Row(List.of(), Component.literal("Damage per hit: " + number(damage[0]) + " (" + number(damage[0] / 2) + " hearts)")));
		rows.add(new Row(List.of(), Component.literal("Full-strength hits: " + number(speed[0]) + " per second, one every "
			+ number(1 / speed[0]) + " s")));
		rows.add(new Row(List.of(), Component.literal("Damage per second: " + number(damage[0] * speed[0]))));
		rows.add(new Row(List.of(), Component.literal("Critical hit (jump, hit while falling): " + number(damage[0] * 1.5))));
		if (stack.getMaxDamage() > 0) {
			rows.add(new Row(List.of(), Component.literal("Durability: " + stack.getMaxDamage() + " uses")));
		}
		sections.add(new Section("As a weapon", Component.literal("Without enchantments. Hitting before the attack bar is full does much less."),
			rows, false));
	}

	private static String number(double value) {
		double rounded = Math.round(value * 100) / 100.0;
		return rounded == Math.rint(rounded) ? String.valueOf((long) rounded) : String.valueOf(rounded);
	}

	private static void itemFacts(List<Section> sections, FactIndex facts, Item item) {
		// First, because clicking something is usually the normal way to get these (shears on a
		// pumpkin), while the loot below lists the rare ways (a pillager outpost chest).
		interactions(sections, "Ways to get it", facts.obtainedBy.getOrDefault(item, List.of()));
		weaponFacts(sections, item);
		List<FactIndex.Recipe> recipes = facts.makes.getOrDefault(item, List.of());
		if (!recipes.isEmpty()) {
			List<Row> rows = new ArrayList<>();
			for (FactIndex.Recipe recipe : recipes.subList(0, Math.min(MAX_RECIPES, recipes.size()))) {
				List<Icon> icons = recipe.inputs().stream().map(i -> new Icon(i.item(), i.count())).toList();
				String makes = recipe.count() > 1 ? " - makes " + recipe.count() : "";
				rows.add(new Row(icons, Component.literal(recipe.station() + makes)));
			}
			sections.add(new Section("How to make it", Component.empty(), rows, false));
		}
		if (recipes.isEmpty() && (facts.obtainedBy.containsKey(item) || facts.generatesIn.containsKey(item) || hasSources(facts, item))) {
			sections.add(text("How to make it", "Can't be crafted. Only from the sources below."));
		}
		sources(sections, facts, item);
		int[] light = LightLevels.of(item);
		if (light != null) {
			sections.add(text("Light", "Light level: " + LightLevels.describe(light) + ". 15 is the brightest; mobs can't spawn where the light is above 0."));
		}
		Set<Identifier> biomes = facts.generatesIn.getOrDefault(item, Set.of());
		if (!biomes.isEmpty()) {
			sections.add(new Section("Found naturally in", biomeList(biomes), List.of(), false));
		}
		Set<Item> uses = facts.usedIn.getOrDefault(item, Set.of());
		if (!uses.isEmpty()) {
			List<Icon> icons = uses.stream().map(i -> new Icon(i, 1)).toList();
			int preview = icons.size() > USED_IN_PREVIEW ? USED_IN_PREVIEW : 0;
			sections.add(new Section("Used to make", Component.empty(), List.of(new Row(icons, Component.empty(), preview)), false));
		}
		interactions(sections, "What you can do with it", facts.usesFor.getOrDefault(item, List.of()));
		if (sections.isEmpty()) {
			// Said as what it is: the game data has no other source for it.
			sections.add(text("How to get it", "The game data has no recipe, chest loot, mob drop or trade for it. "
				+ "Blocks like this drop themselves when you break them where they generate; a few items only exist in Creative mode."));
		}
	}

	/** One row per interaction: the items involved, then the sentence. Long icon lists fold away. */
	private static void interactions(List<Section> sections, String title, List<Interactions.Interaction> list) {
		if (list.isEmpty()) {
			return;
		}
		List<Row> rows = new ArrayList<>();
		for (Interactions.Interaction interaction : list) {
			List<Icon> icons = interaction.icons().stream().map(i -> new Icon(i, 1)).toList();
			rows.add(new Row(icons, interaction.how(), icons.size() > INTERACTION_ICONS ? INTERACTION_ICONS : 0));
		}
		sections.add(new Section(title, Component.empty(), rows, false));
	}

	private static boolean hasSources(FactIndex facts, Item item) {
		return !facts.sources.getOrDefault(item, Map.of()).isEmpty();
	}

	/** "Where it comes from": loot, drops, trades, and the tool it needs. */
	private static void sources(List<Section> sections, FactIndex facts, Item item) {
		Map<String, Component> found = facts.sources.getOrDefault(item, Map.of());
		List<Row> rows = new ArrayList<>();
		String tool = facts.toolNeeded.get(item);
		if (tool != null) {
			rows.add(new Row(List.of(), Component.literal(tool.equals("shears")
				? "Only drops when you break it with shears"
				: "Only drops when you break it with a Silk Touch tool")));
		}
		found.values().stream().limit(MAX_SOURCES).forEach(label -> rows.add(new Row(List.of(), label)));
		if (found.size() > MAX_SOURCES) {
			rows.add(new Row(List.of(), Component.literal("... and " + (found.size() - MAX_SOURCES) + " more")));
		}
		if (!rows.isEmpty()) {
			sections.add(new Section("Where it comes from", Component.empty(), rows, false));
		}
	}

	/** Biome names, or "almost every Overworld biome" when it's in most of them. */
	private static Component biomeList(Set<Identifier> biomes) {
		if (biomes.size() > MOST_BIOMES) {
			return Component.literal("Almost every Overworld biome");
		}
		List<Component> names = new ArrayList<>(biomes.stream().limit(MAX_BIOMES).map(DiscoveryTracker::biomeName).toList());
		if (biomes.size() > MAX_BIOMES) {
			names.add(Component.literal("and " + (biomes.size() - MAX_BIOMES) + " more"));
		}
		return join(names);
	}

	private static Section text(String title, String text) {
		return new Section(title, Component.literal(text), List.of(), false);
	}

	private static Component join(List<Component> parts) {
		MutableComponent out = Component.empty();
		for (int i = 0; i < parts.size(); i++) {
			if (i > 0) {
				out.append(", ");
			}
			out.append(parts.get(i));
		}
		return out;
	}

	private static Optional<Item> parseItem(String id) {
		try {
			return BuiltInRegistries.ITEM.getOptional(Identifier.parse(id));
		} catch (RuntimeException e) {
			return Optional.empty();
		}
	}
}
