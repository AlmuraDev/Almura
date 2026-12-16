/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.server;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ClientboundWorldControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ServerboundWorldControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.WorldEntry;
import com.almuradev.almura.mixin.ChunkGeneratorInvoker;
import com.almuradev.almura.shared.WorldNames;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.LevelStem;
import net.neoforged.neoforge.network.PacketDistributor;
import org.jspecify.annotations.Nullable;
import org.spongepowered.api.ResourceKey;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.registry.RegistryTypes;
import org.spongepowered.api.world.WorldType;
import org.spongepowered.api.world.server.ServerLocation;
import org.spongepowered.api.world.server.ServerWorld;
import org.spongepowered.api.world.server.WorldManager;
import org.spongepowered.api.world.server.storage.ServerWorldProperties;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Only loaded with Sponge present; see {@link WorldControl}. Sponge loads worlds and their properties off the server thread, so each answer
 * is sent once they're in, back on the server thread.
 */
final class SpongeWorldControl {

    // How far up and around a world's spawn a safe spot is looked for
    private static final int SAFE_HEIGHT = 16, SAFE_WIDTH = 8;
    private static final String TERRAIN_CONTROL = "terraincontrol";
    private static final ResourceKey OVERWORLD = ResourceKey.minecraft("overworld");

    private SpongeWorldControl() {
    }

    static void handle(final ServerPlayer player, final ServerboundWorldControl message) {
        final MinecraftServer server = player.level().getServer();
        switch (message.action()) {
            case ServerboundWorldControl.LOAD -> withKey(player, message.world(), key -> load(player, server, key));
            case ServerboundWorldControl.TELEPORT -> withKey(player, message.world(), key -> teleport(player, server, key));
            case ServerboundWorldControl.AUTOLOAD_ON, ServerboundWorldControl.AUTOLOAD_OFF -> withKey(player, message.world(),
                key -> autoload(player, server, key, message.action() == ServerboundWorldControl.AUTOLOAD_ON));
            default -> send(player, server, true, "");
        }
    }

    private static void withKey(final ServerPlayer player, final String id, final java.util.function.Consumer<ResourceKey> action) {
        final ResourceKey key;
        try {
            key = ResourceKey.resolve(id);
        } catch (final RuntimeException e) {
            send(player, player.level().getServer(), false, "That world no longer exists.");
            return;
        }
        if (!manager().worldExists(key)) {
            send(player, player.level().getServer(), false, "That world no longer exists.");
            return;
        }
        action.accept(key);
    }

    private static WorldManager manager() {
        return Sponge.server().worldManager();
    }

    // As Almura names worlds everywhere else: the save's name for the default world, "Asgard" for terraincontrol:asgard
    private static String name(final ResourceKey key, final MinecraftServer server) {
        return WorldNames.of(server, net.minecraft.resources.ResourceKey.create(Registries.DIMENSION,
            Identifier.fromNamespaceAndPath(key.namespace(), key.value())));
    }

    private static void load(final ServerPlayer player, final MinecraftServer server, final ResourceKey key) {
        final String name = name(key, server);
        if (manager().world(key).isPresent()) {
            send(player, server, true, name + " is already loaded.");
            return;
        }
        loadWorld(key).whenComplete((world, thrown) -> server.execute(() -> {
            if (world.isPresent()) {
                Almura.LOGGER.info("{} loaded world {}", player.getScoreboardName(), name);
                send(player, server, true, "Loaded " + name + ".");
            } else {
                send(player, server, false, "Couldn't load " + name + "; see the server log.");
            }
        }));
    }

    private static CompletableFuture<Optional<ServerWorld>> loadWorld(final ResourceKey key) {
        try {
            return manager().loadWorld(key).handle((world, thrown) -> {
                if (thrown != null) {
                    Almura.LOGGER.error("Couldn't load world {}", key.formatted(), thrown);
                    return Optional.empty();
                }
                return world;
            });
        } catch (final RuntimeException e) {
            Almura.LOGGER.error("Couldn't load world {}", key.formatted(), e);
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }

    /**
     * Sets whether the world loads when the server starts (Sponge's load-on-startup), which Sponge saves with the world's properties.
     */
    private static void autoload(final ServerPlayer player, final MinecraftServer server, final ResourceKey key, final boolean autoload) {
        final String name = name(key, server);
        if (!autoload && key.equals(OVERWORLD)) {
            send(player, server, false, name + " is the default world: it always loads when the server starts.");
            return;
        }
        properties(key).whenComplete((found, thrown) -> server.execute(() -> {
            if (found == null || found.isEmpty()) {
                send(player, server, false, "Couldn't read " + name + "'s settings; see the server log.");
                return;
            }
            final ServerWorldProperties properties = found.get();
            if (properties.loadOnStartup() == autoload) {
                send(player, server, true, name + (autoload ? " already loads" : " already doesn't load") + " when the server starts.");
                return;
            }
            properties.setLoadOnStartup(autoload);
            manager().saveProperties(properties).whenComplete((saved, failed) -> server.execute(() -> {
                if (failed != null || !Boolean.TRUE.equals(saved)) {
                    Almura.LOGGER.warn("Couldn't save the properties of world {} after {} set it to {}load on startup", name,
                        player.getScoreboardName(), autoload ? "" : "not ", failed);
                    send(player, server, false, "Couldn't save " + name + "'s settings; see the server log.");
                    return;
                }
                Almura.LOGGER.info("{} set world {} to {}load on startup", player.getScoreboardName(), name, autoload ? "" : "not ");
                send(player, server, true, name + (autoload ? " will load" : " won't load") + " when the server starts.");
            }));
        }));
    }

    /**
     * A world's properties: a loaded world's own, otherwise read from its save.
     */
    private static CompletableFuture<Optional<ServerWorldProperties>> properties(final ResourceKey key) {
        final Optional<ServerWorld> world = manager().world(key);
        if (world.isPresent()) {
            return CompletableFuture.completedFuture(Optional.of(world.get().properties()));
        }
        try {
            return manager().loadProperties(key).handle((properties, thrown) -> {
                if (thrown != null) {
                    Almura.LOGGER.error("Couldn't read the properties of world {}", key.formatted(), thrown);
                    return Optional.empty();
                }
                return properties;
            });
        } catch (final RuntimeException e) {
            Almura.LOGGER.error("Couldn't read the properties of world {}", key.formatted(), e);
            return CompletableFuture.completedFuture(Optional.empty());
        }
    }

    /**
     * Teleports the player to a safe spot at the world's spawn, loading the world first when it isn't loaded. The window closes for the
     * teleport, so how it went is said in chat.
     */
    private static void teleport(final ServerPlayer player, final MinecraftServer server, final ResourceKey key) {
        final String name = name(key, server);
        final boolean wasLoaded = manager().world(key).isPresent();
        final CompletableFuture<Optional<ServerWorld>> world = wasLoaded ? CompletableFuture.completedFuture(manager().world(key))
            : loadWorld(key);
        world.whenComplete((found, thrown) -> server.execute(() -> {
            if (player.hasDisconnected()) {
                return;
            }
            if (found == null || found.isEmpty()) {
                tell(player, ChatFormatting.RED, "Couldn't load " + name + " to teleport there; see the server log.");
                return;
            }
            if (!wasLoaded) {
                Almura.LOGGER.info("{} loaded world {} to teleport there", player.getScoreboardName(), name);
            }
            final ServerWorld target = found.get();
            final ServerLocation spawn = ServerLocation.of(target, target.properties().spawnPosition());
            final ServerLocation safe = Sponge.server().teleportHelper().findSafeLocation(spawn, SAFE_HEIGHT, SAFE_WIDTH).orElse(null);
            if (safe == null) {
                tell(player, ChatFormatting.RED, "There's no safe spot at the spawn of " + name + ".");
                return;
            }
            final ServerLevel level = (ServerLevel) target;
            if (!player.teleportTo(level, safe.blockX() + 0.5, safe.blockY(), safe.blockZ() + 0.5, Set.of(), player.getYRot(), player.getXRot(), true)) {
                tell(player, ChatFormatting.RED, "The teleport to " + name + " was stopped.");
                return;
            }
            player.sendSystemMessage(Component.literal("Teleported to the spawn of ").withStyle(ChatFormatting.GREEN)
                .append(Component.literal(name).withStyle(ChatFormatting.AQUA))
                .append(Component.literal(wasLoaded ? "." : ", which was loaded for it.").withStyle(ChatFormatting.GREEN)));
        }));
    }

    private static void tell(final ServerPlayer player, final ChatFormatting color, final String text) {
        player.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    private static int kind(final String dimension, final boolean terrainControl) {
        // Terrain Control's worlds are overworlds with their own world type (terraincontrol:tall, for their height)
        if (terrainControl) {
            return ClientboundWorldControl.OVERWORLD;
        }
        return switch (dimension) {
            case "minecraft:overworld" -> ClientboundWorldControl.OVERWORLD;
            case "minecraft:the_nether" -> ClientboundWorldControl.NETHER;
            case "minecraft:the_end" -> ClientboundWorldControl.END;
            default -> ClientboundWorldControl.OTHER;
        };
    }

    private static String dimension(final ServerWorldProperties properties) {
        try {
            final WorldType type = properties.worldType();
            return type.findKey(RegistryTypes.WORLD_TYPE).map(ResourceKey::formatted).orElse("Unknown");
        } catch (final RuntimeException e) {
            return "Unknown";
        }
    }

    /**
     * A world's chunk generator, by its registered name: a loaded world's own, an unloaded one's from its dimension (a datapack's or
     * the level's). Empty when the world must load first to know it.
     */
    private static String generator(final MinecraftServer server, final ResourceKey key, final @Nullable ServerWorld world) {
        final ChunkGenerator generator;
        if (world != null) {
            generator = ((ServerLevel) world).getChunkSource().getGenerator();
        } else {
            generator = server.registryAccess().lookupOrThrow(Registries.LEVEL_STEM)
                .getOptional(Identifier.fromNamespaceAndPath(key.namespace(), key.value()))
                .map(LevelStem::generator)
                .orElse(null);
            if (generator == null) {
                return "";
            }
        }
        final Identifier id = BuiltInRegistries.CHUNK_GENERATOR.getKey(((ChunkGeneratorInvoker) generator).almura$codec());
        return id == null ? "Unknown" : id.toString();
    }

    /**
     * Whether Terrain Control generates the world: its world type or its generator is Terrain Control's.
     */
    private static boolean terrainControl(final String dimension, final String generator) {
        return dimension.toLowerCase(Locale.ROOT).contains(TERRAIN_CONTROL) || generator.toLowerCase(Locale.ROOT).contains(TERRAIN_CONTROL);
    }

    private static void send(final ServerPlayer player, final MinecraftServer server, final boolean success, final String message) {
        // Sponge can list a world twice (the default one); once each
        final List<ResourceKey> keys = new ArrayList<>(new java.util.LinkedHashSet<>(manager().worldKeys()));
        final List<CompletableFuture<@Nullable WorldEntry>> entries = new ArrayList<>();
        for (final ResourceKey key : keys) {
            entries.add(properties(key).thenApply(found -> {
                if (found.isEmpty()) {
                    return null;
                }
                final ServerWorldProperties properties = found.get();
                final ServerWorld world = manager().world(key).orElse(null);
                final String dimension = dimension(properties);
                final String generator = generator(server, key, world);
                final boolean terrainControl = terrainControl(dimension, generator);
                return new WorldEntry(key.formatted(), name(key, server), kind(dimension, terrainControl), dimension, generator,
                    terrainControl, world != null, properties.loadOnStartup() || key.equals(OVERWORLD),
                    key.equals(OVERWORLD), world == null ? 0 : world.players().size());
            }).exceptionally(thrown -> null));
        }
        CompletableFuture.allOf(entries.toArray(CompletableFuture[]::new)).whenComplete((ignored, thrown) -> server.execute(() -> {
            if (player.hasDisconnected()) {
                return;
            }
            final List<WorldEntry> worlds = new ArrayList<>();
            for (final CompletableFuture<@Nullable WorldEntry> entry : entries) {
                final WorldEntry world = entry.getNow(null);
                if (world != null) {
                    worlds.add(world);
                }
            }
            // The default world first, then the rest by name
            worlds.sort(Comparator.comparing((WorldEntry world) -> !world.isDefault())
                .thenComparing(world -> world.name().toLowerCase(Locale.ROOT)));
            PacketDistributor.sendToPlayer(player, new ClientboundWorldControl(worlds, success, message));
        }));
    }
}
