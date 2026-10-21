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

	/** A structure in the list: the game has no names for structures, so the server sends them. */
	public record Listing(String id, String name, Item icon) {
		static final StreamCodec<RegistryFriendlyByteBuf, Listing> CODEC = StreamCodec.composite(
			ByteBufCodecs.STRING_UTF8, Listing::id,
			ByteBufCodecs.STRING_UTF8, Listing::name,
			ITEM, Listing::icon,
			Listing::new);
	}

	/**
	 * Server -> client on join and /reload: the structure entries, plus icons that written entries
	 * set for biomes (biomes have no item of their own).
	 */
	public record Index(List<Listing> structures, Map<String, Item> icons) implements CustomPacketPayload {
		public static final Type<Index> TYPE = new Type<>(id("discovery_index"));
		public static final StreamCodec<RegistryFriendlyByteBuf, Index> CODEC = StreamCodec.composite(
			Listing.CODEC.apply(ByteBufCodecs.list()), Index::structures,
			ByteBufCodecs.<RegistryFriendlyByteBuf, String, Item, Map<String, Item>>map(java.util.HashMap::new, ByteBufCodecs.STRING_UTF8, ITEM), Index::icons,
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

	public record Icon(Item item, int count) {
		static final StreamCodec<RegistryFriendlyByteBuf, Icon> CODEC = StreamCodec.composite(
			ITEM, Icon::item, ByteBufCodecs.VAR_INT, Icon::count, Icon::new);
	}

	/** A line in an entry: optional item icons, then a label. */
	public record Row(List<Icon> icons, Component label) {
		static final StreamCodec<RegistryFriendlyByteBuf, Row> CODEC = StreamCodec.composite(
			Icon.CODEC.apply(ByteBufCodecs.list()), Row::icons,
			ComponentSerialization.STREAM_CODEC, Row::label,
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

	/** Server -> client: the content of one entry. Locked entries only get their hint. */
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

	public static void register() {
		PayloadTypeRegistry.clientboundPlay().register(Index.TYPE, Index.CODEC);
		PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
		// An item entry can list many sources; "large" lets Fabric split it if needed.
		PayloadTypeRegistry.clientboundPlay().registerLarge(Info.TYPE, Info.CODEC, 1024 * 1024);
		PayloadTypeRegistry.clientboundPlay().register(Discovered.TYPE, Discovered.CODEC);
	}
}
