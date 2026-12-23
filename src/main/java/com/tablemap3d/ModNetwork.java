package com.tablemap3d;

import com.tablemap3d.client.ProjectionControlScreen;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Optional HUD channel. The projection itself remains server-authoritative; vanilla clients
 * can still join and use the fallback chest menu, while modded clients get the live HUD sliders.
 */
public final class ModNetwork {
    private static final String PROTOCOL = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.ChannelBuilder
            .named(new ResourceLocation(TableMap3D.ID, "main"))
            .networkProtocolVersion(() -> PROTOCOL)
            .clientAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL))
            .serverAcceptedVersions(NetworkRegistry.acceptMissingOr(PROTOCOL))
            .simpleChannel();

    private static boolean registered;

    private ModNetwork() {}

    public static void register() {
        if (registered) return;
        registered = true;
        CHANNEL.registerMessage(0, OpenControlsPacket.class,
                OpenControlsPacket::encode, OpenControlsPacket::decode,
                OpenControlsPacket::handle, java.util.Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, UpdateControlsPacket.class,
                UpdateControlsPacket::encode, UpdateControlsPacket::decode,
                UpdateControlsPacket::handle, java.util.Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    static void openControls(ServerPlayer player, ItemFrame frame) {
        var settings = Tables.current(frame);
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                new OpenControlsPacket(frame.getUUID(), settings.getFloat("zoom"),
                        settings.getInt("baseY"), settings.getBoolean("holo")));
    }

    public static void sendUpdate(UUID frameId, float zoom, int baseY, boolean hologram) {
        CHANNEL.sendToServer(new UpdateControlsPacket(frameId, zoom, baseY, hologram));
    }

    private static final class OpenControlsPacket {
        private final UUID frameId;
        private final float zoom;
        private final int baseY;
        private final boolean hologram;

        private OpenControlsPacket(UUID frameId, float zoom, int baseY, boolean hologram) {
            this.frameId = frameId;
            this.zoom = zoom;
            this.baseY = baseY;
            this.hologram = hologram;
        }

        private static void encode(OpenControlsPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUUID(packet.frameId);
            buffer.writeFloat(packet.zoom);
            buffer.writeVarInt(packet.baseY);
            buffer.writeBoolean(packet.hologram);
        }

        private static OpenControlsPacket decode(FriendlyByteBuf buffer) {
            return new OpenControlsPacket(buffer.readUUID(), buffer.readFloat(),
                    buffer.readVarInt(), buffer.readBoolean());
        }

        private static void handle(OpenControlsPacket packet, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT,
                    () -> () -> ProjectionControlScreen.open(
                            packet.frameId, packet.zoom, packet.baseY, packet.hologram)));
            ctx.setPacketHandled(true);
        }
    }

    private static final class UpdateControlsPacket {
        private final UUID frameId;
        private final float zoom;
        private final int baseY;
        private final boolean hologram;

        private UpdateControlsPacket(UUID frameId, float zoom, int baseY, boolean hologram) {
            this.frameId = frameId;
            this.zoom = zoom;
            this.baseY = baseY;
            this.hologram = hologram;
        }

        private static void encode(UpdateControlsPacket packet, FriendlyByteBuf buffer) {
            buffer.writeUUID(packet.frameId);
            buffer.writeFloat(packet.zoom);
            buffer.writeVarInt(packet.baseY);
            buffer.writeBoolean(packet.hologram);
        }

        private static UpdateControlsPacket decode(FriendlyByteBuf buffer) {
            return new UpdateControlsPacket(buffer.readUUID(), buffer.readFloat(),
                    buffer.readVarInt(), buffer.readBoolean());
        }

        private static void handle(UpdateControlsPacket packet, Supplier<NetworkEvent.Context> context) {
            NetworkEvent.Context ctx = context.get();
            ctx.enqueueWork(() -> {
                ServerPlayer player = ctx.getSender();
                if (player != null) {
                    Tables.apply(player, packet.frameId, packet.zoom, packet.baseY, packet.hologram);
                }
            });
            ctx.setPacketHandled(true);
        }
    }
}
