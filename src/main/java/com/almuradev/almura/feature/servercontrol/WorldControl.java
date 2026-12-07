/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol;

import com.almuradev.almura.feature.servercontrol.network.ClientboundWorldControlPacket;
import com.almuradev.almura.feature.servercontrol.network.ServerboundWorldControlPacket;
import com.almuradev.almura.shared.network.NetworkConfig;
import org.slf4j.Logger;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;
import org.spongepowered.api.text.Text;
import org.spongepowered.api.text.format.TextColors;
import org.spongepowered.api.world.DimensionType;
import org.spongepowered.api.world.DimensionTypes;
import org.spongepowered.api.world.GeneratorType;
import org.spongepowered.api.world.Location;
import org.spongepowered.api.world.World;
import org.spongepowered.api.world.storage.WorldProperties;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

import javax.annotation.Nullable;
import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * World Control: lists every world the server knows of, loaded or not, with its kind (overworld, nether, end), its generator and whether
 * Terrain Control generates it; loads a world that isn't loaded, and teleports the administrator ({@code almura.server.admin}) to a world's
 * spawn, loading it first when it isn't loaded, and sets whether a world loads when the server starts (Sponge's load-on-startup).
 */
@Singleton
public final class WorldControl {

    // How far up and around a world's spawn a safe spot is looked for
    private static final int SAFE_HEIGHT = 16, SAFE_WIDTH = 8;
    private static final String TERRAIN_CONTROL = "terraincontrol";

    private final ChannelBinding.IndexedMessageChannel network;
    private final Logger logger;

    @Inject
    public WorldControl(@ChannelId(NetworkConfig.CHANNEL) final ChannelBinding.IndexedMessageChannel network, final Logger logger) {
        this.network = network;
        this.logger = logger;
    }

    public void handle(final Player player, final ServerboundWorldControlPacket message) {
        if (!player.hasPermission(ServerControl.PERMISSION)) {
            player.sendMessage(Text.of(TextColors.WHITE, "Access denied, missing permission: ", TextColors.AQUA, ServerControl.PERMISSION,
                TextColors.WHITE, "."));
            return;
        }
        switch (message.action) {
            case ServerboundWorldControlPacket.LOAD:
                this.load(player, message.world);
                break;
            case ServerboundWorldControlPacket.TELEPORT:
                this.teleport(player, message.world);
                break;
            case ServerboundWorldControlPacket.AUTOLOAD_ON:
            case ServerboundWorldControlPacket.AUTOLOAD_OFF:
                this.autoload(player, message.world, message.action == ServerboundWorldControlPacket.AUTOLOAD_ON);
                break;
            default:
                this.send(player, true, "");
        }
    }

    @Nullable
    private static WorldProperties properties(final String id) {
        try {
            return Sponge.getServer().getWorldProperties(UUID.fromString(id)).orElse(null);
        } catch (final IllegalArgumentException e) {
            return null;
        }
    }

    private void load(final Player player, final String id) {
        final WorldProperties properties = properties(id);
        if (properties == null) {
            this.send(player, false, "That world no longer exists.");
            return;
        }
        if (Sponge.getServer().getWorld(properties.getUniqueId()).isPresent()) {
            this.send(player, true, properties.getWorldName() + " is already loaded.");
            return;
        }
        final Optional<World> world = this.loadWorld(properties);
        if (world.isPresent()) {
            this.logger.info(player.getName() + " loaded world " + properties.getWorldName());
            this.send(player, true, "Loaded " + properties.getWorldName() + ".");
        } else {
            this.send(player, false, "Couldn't load " + properties.getWorldName() + (properties.isEnabled() ? "; see the server log." : ": it's disabled."));
        }
    }

    /**
     * Sets whether the world loads when the server starts. Sponge keeps this in the world's config, which saving its properties writes.
     */
    private void autoload(final Player player, final String id, final boolean autoload) {
        final WorldProperties properties = properties(id);
        if (properties == null) {
            this.send(player, false, "That world no longer exists.");
            return;
        }
        if (!autoload && properties.getWorldName().equals(Sponge.getServer().getDefaultWorldName())) {
            this.send(player, false, properties.getWorldName() + " is the default world: it always loads when the server starts.");
            return;
        }
        if (properties.loadOnStartup() == autoload) {
            this.send(player, true, properties.getWorldName() + (autoload ? " already loads" : " already doesn't load") + " when the server starts.");
            return;
        }
        properties.setLoadOnStartup(autoload);
        if (!Sponge.getServer().saveWorldProperties(properties)) {
            this.logger.warn("Couldn't save the properties of world " + properties.getWorldName() + " after " + player.getName() + " set it to "
                + (autoload ? "" : "not ") + "load on startup");
            this.send(player, false, "Couldn't save " + properties.getWorldName() + "'s settings; see the server log.");
            return;
        }
        this.logger.info(player.getName() + " set world " + properties.getWorldName() + " to " + (autoload ? "" : "not ") + "load on startup");
        this.send(player, true, properties.getWorldName() + (autoload ? " will load" : " won't load") + " when the server starts.");
    }

    private Optional<World> loadWorld(final WorldProperties properties) {
        try {
            return Sponge.getServer().loadWorld(properties);
        } catch (final RuntimeException e) {
            this.logger.error("Couldn't load world " + properties.getWorldName(), e);
            return Optional.empty();
        }
    }

    /**
     * Teleports the player to a safe spot at the world's spawn, loading the world first when it isn't loaded. The window closes for the
     * teleport, so how it went is said in chat.
     */
    private void teleport(final Player player, final String id) {
        final WorldProperties properties = properties(id);
        if (properties == null) {
            player.sendMessage(Text.of(TextColors.RED, "That world no longer exists."));
            return;
        }
        final boolean wasLoaded = Sponge.getServer().getWorld(properties.getUniqueId()).isPresent();
        final World world = Sponge.getServer().getWorld(properties.getUniqueId()).map(Optional::of).orElseGet(() -> this.loadWorld(properties))
            .orElse(null);
        if (world == null) {
            player.sendMessage(Text.of(TextColors.RED, "Couldn't load ", properties.getWorldName(), " to teleport there",
                properties.isEnabled() ? "; see the server log." : ": it's disabled."));
            return;
        }
        if (!wasLoaded) {
            this.logger.info(player.getName() + " loaded world " + properties.getWorldName() + " to teleport there");
        }
        final Location<World> spawn = world.getSpawnLocation();
        final Location<World> target = Sponge.getTeleportHelper().getSafeLocation(spawn, SAFE_HEIGHT, SAFE_WIDTH).orElse(null);
        if (target == null) {
            player.sendMessage(Text.of(TextColors.RED, "There's no safe spot at the spawn of ", world.getName(), "."));
            return;
        }
        if (!player.setLocation(target)) {
            player.sendMessage(Text.of(TextColors.RED, "The teleport to ", world.getName(), " was stopped."));
            return;
        }
        player.sendMessage(Text.of(TextColors.GREEN, "Teleported to the spawn of ", TextColors.AQUA, world.getName(), TextColors.GREEN,
            wasLoaded ? "." : ", which was loaded for it."));
    }

    private static byte kind(final DimensionType type) {
        if (type == DimensionTypes.OVERWORLD) {
            return ClientboundWorldControlPacket.OVERWORLD;
        }
        if (type == DimensionTypes.NETHER) {
            return ClientboundWorldControlPacket.NETHER;
        }
        if (type == DimensionTypes.THE_END) {
            return ClientboundWorldControlPacket.END;
        }
        return ClientboundWorldControlPacket.OTHER;
    }

    /**
     * Whether Terrain Control generates the world: its generator is Terrain Control's world type, or Terrain Control has settings for it in
     * its worlds folder.
     */
    private static boolean terrainControl(final WorldProperties properties) {
        final GeneratorType generator = properties.getGeneratorType();
        if (generator != null && (generator.getId().toLowerCase(Locale.ROOT).contains(TERRAIN_CONTROL)
            || generator.getName().toLowerCase(Locale.ROOT).contains(TERRAIN_CONTROL))) {
            return true;
        }
        final Path game = Sponge.getGame().getGameDirectory();
        for (final String folder : new String[] {"mods", "config"}) {
            if (Files.isDirectory(game.resolve(folder).resolve("TerrainControl").resolve("worlds").resolve(properties.getWorldName()))) {
                return true;
            }
        }
        return false;
    }

    private void send(final Player player, final boolean success, final String message) {
        final String defaultWorld = Sponge.getServer().getDefaultWorldName();
        final List<ClientboundWorldControlPacket.World> worlds = new ArrayList<>();
        for (final WorldProperties properties : Sponge.getServer().getAllWorldProperties()) {
            final Optional<World> world = Sponge.getServer().getWorld(properties.getUniqueId());
            final DimensionType dimension = properties.getDimensionType();
            final GeneratorType generator = properties.getGeneratorType();
            worlds.add(new ClientboundWorldControlPacket.World(properties.getUniqueId().toString(), properties.getWorldName(), kind(dimension),
                dimension == null ? "Unknown" : dimension.getName(), generator == null ? "Unknown" : generator.getName(), terrainControl(properties),
                world.isPresent(), properties.isEnabled(), properties.loadOnStartup(), properties.getWorldName().equals(defaultWorld),
                world.map(loaded -> loaded.getPlayers().size()).orElse(0)));
        }
        // The default world first, then the rest by name
        worlds.sort(Comparator.comparing((ClientboundWorldControlPacket.World world) -> !world.isDefault)
            .thenComparing(world -> world.name.toLowerCase(Locale.ROOT)));
        this.network.sendTo(player, new ClientboundWorldControlPacket(worlds, success, message));
    }
}
