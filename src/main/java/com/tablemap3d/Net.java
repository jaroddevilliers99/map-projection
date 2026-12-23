package com.tablemap3d;

import com.tablemap3d.client.ClientHooks;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.Optional;

public final class Net {
    private static final String VERSION = "1";
    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(TableMap3D.ID, "main"), () -> VERSION, VERSION::equals, VERSION::equals);

    /** Server -> client heartbeat for one frame. data is empty when the client already has this version. */
    public record Tile(int entity, boolean hologram, int baseY, double step, int rotation, long version, byte[] data) {
        void write(FriendlyByteBuf b) {
            b.writeVarInt(entity); b.writeBoolean(hologram); b.writeInt(baseY); b.writeDouble(step);
            b.writeByte(rotation); b.writeLong(version); b.writeByteArray(data);
        }
        static Tile read(FriendlyByteBuf b) {
            return new Tile(b.readVarInt(), b.readBoolean(), b.readInt(), b.readDouble(),
                    b.readByte(), b.readLong(), b.readByteArray(1_000_000));
        }
    }

    public record Open(int entity, float zoom, int baseY, boolean hologram) {
        void write(FriendlyByteBuf b) { b.writeVarInt(entity); b.writeFloat(zoom); b.writeInt(baseY); b.writeBoolean(hologram); }
        static Open read(FriendlyByteBuf b) { return new Open(b.readVarInt(), b.readFloat(), b.readInt(), b.readBoolean()); }
    }

    public record Apply(int entity, float zoom, int baseY, boolean hologram) {
        void write(FriendlyByteBuf b) { b.writeVarInt(entity); b.writeFloat(zoom); b.writeInt(baseY); b.writeBoolean(hologram); }
        static Apply read(FriendlyByteBuf b) { return new Apply(b.readVarInt(), b.readFloat(), b.readInt(), b.readBoolean()); }
    }

    static void register() {
        CHANNEL.registerMessage(0, Tile.class, Tile::write, Tile::read, (m, ctx) -> {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.tile(m)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(1, Open.class, Open::write, Open::read, (m, ctx) -> {
            ctx.get().enqueueWork(() -> DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> () -> ClientHooks.open(m)));
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_CLIENT));
        CHANNEL.registerMessage(2, Apply.class, Apply::write, Apply::read, (m, ctx) -> {
            ctx.get().enqueueWork(() -> {
                ServerPlayer p = ctx.get().getSender();
                if (p != null) Tables.apply(p, m);
            });
            ctx.get().setPacketHandled(true);
        }, Optional.of(NetworkDirection.PLAY_TO_SERVER));
    }

    public static void send(ServerPlayer player, Object message) {
        CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), message);
    }
}
