package io.github.sotadevop.storyquest.network;

import io.github.sotadevop.storyquest.StoryQuest;
import io.netty.buffer.ByteBuf;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;

/** The network messages of the Discoveries tab. */
public final class DiscoveryPayloads {

	private DiscoveryPayloads() {
	}

	private static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(StoryQuest.MOD_ID, path);
	}

	private static final StreamCodec<RegistryFriendlyByteBuf, Item> ITEM = ByteBufCodecs.registry(Registries.ITEM);

	/**
	 * A structure or underground feature in the list, by its key ("structure/village"): the game has
	 * no names for these, so the server sends them.
	 */
	public record Listing(String key, String name, Item icon, List<String> matches) {
		static final StreamCodec<RegistryFriendlyByteBuf, Listing> CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, Listing::key,
			ByteBufCodecs.STRING_UTF8, Listing::name,
			ITEM, Listing::icon,
			ByteBufCodecs.STRING_UTF8.apply(ByteBufCodecs.list()), Listing::matches,
			Listing::new);
	}

	/**
	 * Server -> client on join and /reload: the structure and feature entries, plus icons that
	 * written entries set for biomes (biomes have no item of their own), and the written "related
	 * quests" of every entry (the client links them to the journal).
	 */
	/** {@code extras}: item id -> "fuel=ticks", "compost=percent", "brew=potions" joined by "|" (for the property search). */
	public record Index(List<Listing> named, Map<String, Item> icons, Map<String, String> related, Map<String, String> extras)
			implements CustomPacketPayload {
		public static final Type<Index> TYPE = new Type<>(id("discovery_index"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Index> CODEC = StreamCodec.composite(
			Listing.CODEC.apply(ByteBufCodecs.list()), Index::named,
			ByteBufCodecs.<RegistryFriendlyByteBuf, String, Item, Map<String, Item>>map(java.util.HashMap::new, ByteBufCodecs.STRING_UTF8, ITEM), Index::icons,
			ByteBufCodecs.<RegistryFriendlyByteBuf, String, String, Map<String, String>>map(java.util.HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.STRING_UTF8), Index::related,
			ByteBufCodecs.<RegistryFriendlyByteBuf, String, String, Map<String, String>>map(java.util.HashMap::new, ByteBufCodecs.STRING_UTF8, ByteBufCodecs.STRING_UTF8), Index::extras,
			Index::new);

		@Override
		public Type<Index> type() {
			return TYPE;
		}
	}

	/** Client -> server: "show me this entry". */
	public record Request(String key) implements CustomPacketPayload {
		public static final Type<Request> TYPE = new Type<>(id("discovery_request"));
		public static final StreamCodec<ByteBuf, Request> CODEC =
			ByteBufCodecs.stringUtf8(256).map(Request::new, Request::key);

		@Override
		public Type<Request> type() {
			return TYPE;
		}
	}

	/** An item icon; {@code chance} is 0..1 per chest/kill for loot, or negative when not known. */
	public record Icon(Item item, int count, float chance) {
		public Icon(Item item, int count) {
			this(item, count, -1);
		}

		static final StreamCodec<RegistryFriendlyByteBuf, Icon> CODEC = StreamCodec.composite(
			ITEM, Icon::item, ByteBufCodecs.VAR_INT, Icon::count, ByteBufCodecs.FLOAT, Icon::chance, Icon::new);
	}

	/**
	 * A line in an entry: optional item icons, then a label. {@code preview} > 0 shows only that many
	 * icons until the player clicks "Show all"; 0 shows everything.
	 */
	public record Row(List<Icon> icons, Component label, int preview) {
		public Row(List<Icon> icons, Component label) {
			this(icons, label, 0);
		}

		static final StreamCodec<RegistryFriendlyByteBuf, Row> CODEC = StreamCodec.composite(
			Icon.CODEC.apply(ByteBufCodecs.list()), Row::icons,
			ComponentSerialization.STREAM_CODEC, Row::label,
			ByteBufCodecs.VAR_INT, Row::preview,
			Row::new);
	}

	/** One section of an entry ("What it is", "Drops", ...). */
	public record Section(String title, Component text, List<Row> rows, boolean warning) {
		static final StreamCodec<RegistryFriendlyByteBuf, Section> CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, Section::title,
			ComponentSerialization.STREAM_CODEC, Section::text,
			Row.CODEC.apply(ByteBufCodecs.list()), Section::rows,
			ByteBufCodecs.BOOL, Section::warning,
			Section::new);
	}

	/** Server -> client: the content of one entry (for entries not found yet: how to get there). */
	public record Info(String key, boolean unlocked, List<Section> sections) implements CustomPacketPayload {
		public static final Type<Info> TYPE = new Type<>(id("discovery_info"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Info> CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, Info::key,
			ByteBufCodecs.BOOL, Info::unlocked,
			Section.CODEC.apply(ByteBufCodecs.list()), Info::sections,
			Info::new);

		@Override
		public Type<Info> type() {
			return TYPE;
		}
	}

	/** Server -> client: something new was discovered, show the popup. */
	public record Discovered(String key, Component name, Item icon) implements CustomPacketPayload {
		public static final Type<Discovered> TYPE = new Type<>(id("discovered"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Discovered> CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, Discovered::key,
			ComponentSerialization.STREAM_CODEC, Discovered::name,
			ITEM, Discovered::icon,
			Discovered::new);

		@Override
		public Type<Discovered> type() {
			return TYPE;
		}
	}

	/** Client -> server: "where is the nearest one of this structure or biome?" (the locator setting). */
	public record Locate(String key) implements CustomPacketPayload {
		public static final Type<Locate> TYPE = new Type<>(id("discovery_locate"));
		public static final StreamCodec<ByteBuf, Locate> CODEC =
			ByteBufCodecs.stringUtf8(256).map(Locate::new, Locate::key);

		@Override
		public Type<Locate> type() {
			return TYPE;
		}
	}

	/**
	 * Server -> client: the answer. {@code found} with the block position (x, z), otherwise
	 * {@code message} says why not (none in range, other dimension, turned off on this server).
	 */
	public record Located(String key, boolean found, int x, int z, String message) implements CustomPacketPayload {
		public static final Type<Located> TYPE = new Type<>(id("discovery_located"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Located> CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, Located::key,
			ByteBufCodecs.BOOL, Located::found,
			ByteBufCodecs.VAR_INT, Located::x,
			ByteBufCodecs.VAR_INT, Located::z,
			ByteBufCodecs.STRING_UTF8, Located::message,
			Located::new);

		@Override
		public Type<Located> type() {
			return TYPE;
		}
	}

	public static void register() {
		PayloadTypeRegistry.serverboundPlay().register(Locate.TYPE, Locate.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Located.TYPE, Located.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(Index.TYPE, Index.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
		// An item entry can list many sources; "large" lets Fabric split it if needed.
		PayloadTypeRegistry.clientboundPlay().registerLarge(Info.TYPE, Info.CODEC, 1024 * 1024);
		PayloadTypeRegistry.clientboundPlay().register(Discovered.TYPE, Discovered.CODEC);
	}
}
