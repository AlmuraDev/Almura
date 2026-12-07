/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol;

import com.almuradev.almura.Almura;
import com.almuradev.almura.feature.servercontrol.network.ClientboundServerControlPacket;
import com.almuradev.almura.feature.servercontrol.network.ServerboundServerControlPacket;
import com.almuradev.almura.shared.network.NetworkConfig;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.management.PlayerList;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import org.slf4j.Logger;
import org.spongepowered.api.Sponge;
import org.spongepowered.api.entity.living.player.Player;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;
import org.spongepowered.api.plugin.PluginContainer;
import org.spongepowered.api.profile.GameProfile;
import org.spongepowered.api.scheduler.Task;
import org.spongepowered.api.service.whitelist.WhitelistService;
import org.spongepowered.api.text.Text;
import org.spongepowered.api.text.format.TextColors;
import org.spongepowered.api.world.World;
import org.spongepowered.api.world.storage.WorldProperties;
import org.spongepowered.api.world.weather.Weathers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.inject.Inject;
import javax.inject.Singleton;

/**
 * Server Control: turns the whitelist on and off, adds players to it and takes them off, sets the MOTD and how many players may be
 * online at once, and edits Nucleus's login message ({@code config/nucleus/motd.txt}), as an administrator
 * ({@code almura.server.admin}) asks from the menu. Each change is saved as the server saves its own: the whitelist to
 * {@code whitelist.json}, whether it's on, the MOTD and the player limit to {@code server.properties}.
 */
@Singleton
public final class ServerControl {

    public static final String PERMISSION = Almura.ID + ".server.admin";
    // The MOTD is shown in two lines in the server list; more are cut off
    private static final int MOTD_LINES = 2, MOTD_LINE_LENGTH = 120, MOST_PLAYERS = 1000, LOGIN_LINES = 10, LOGIN_LINE_LENGTH = 256;
    private static final String NUCLEUS = "nucleus", LOGIN_FILE = "motd.txt";
    // PlayerList.maxPlayers, which has no setter: its name in development, then in the game
    private static final String[] MAX_PLAYERS_FIELD = {"maxPlayers", "field_72405_c"};
    // A day is 24,000 ticks from 6am; 7am is 1,000 ticks in
    private static final long TICKS_PER_DAY = 24000L, SEVEN_AM = 1000L;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern AMPERSAND_CODE = Pattern.compile("&([0-9a-fk-orA-FK-OR])");
    private static final Pattern SECTION_CODE = Pattern.compile("\u00a7([0-9a-fk-orA-FK-OR])");

    private final ChannelBinding.IndexedMessageChannel network;
    private final PluginContainer container;
    private final Logger logger;

    @Inject
    public ServerControl(@ChannelId(NetworkConfig.CHANNEL) final ChannelBinding.IndexedMessageChannel network, final PluginContainer container,
        final Logger logger) {
        this.network = network;
        this.container = container;
        this.logger = logger;
    }

    public void handle(final Player player, final ServerboundServerControlPacket message) {
        if (!player.hasPermission(PERMISSION)) {
            player.sendMessage(Text.of(TextColors.WHITE, "Access denied, missing permission: ", TextColors.AQUA, PERMISSION, TextColors.WHITE,
                "."));
            return;
        }
        switch (message.action) {
            case ServerboundServerControlPacket.OPEN:
                this.send(player, true, "");
                break;
            case ServerboundServerControlPacket.WHITELIST:
                this.setWhitelist(player, Boolean.parseBoolean(message.value));
                break;
            case ServerboundServerControlPacket.ADD:
                this.add(player, message.value.trim());
                break;
            case ServerboundServerControlPacket.REMOVE:
                this.remove(player, message.value);
                break;
            case ServerboundServerControlPacket.MOTD:
                this.setMotd(player, message.value);
                break;
            case ServerboundServerControlPacket.MAX_PLAYERS:
                this.setMaxPlayers(player, message.value.trim());
                break;
            case ServerboundServerControlPacket.LOGIN_MESSAGE:
                this.setLoginMessage(player, message.value);
                break;
            case ServerboundServerControlPacket.CLEAR_WEATHER:
                this.clearWeather(player);
                break;
            case ServerboundServerControlPacket.MORNING:
                this.morning(player);
                break;
            default:
                break;
        }
    }

    private void setWhitelist(final Player player, final boolean on) {
        // The dedicated server saves 'white-list' to server.properties as it's changed
        Sponge.getServer().setHasWhitelist(on);
        this.logger.info("{} turned the whitelist {}", player.getName(), on ? "on" : "off");
        this.send(player, true, on ? "Whitelist on: only the players listed (and operators) may join." : "Whitelist off: anyone may join.");
    }

    private void add(final Player player, final String name) {
        if (!NAME.matcher(name).matches()) {
            this.send(player, false, "\"" + name + "\" isn't a player name.");
            return;
        }
        final Optional<Player> online = Sponge.getServer().getPlayer(name);
        if (online.isPresent()) {
            this.addProfile(player, online.get().getProfile());
            return;
        }
        // Players who have never joined are looked up with Mojang, away from the server thread
        Sponge.getServer().getGameProfileManager().get(name).whenComplete((profile, thrown) -> Task.builder().execute(() -> {
            if (!player.isOnline()) {
                return;
            }
            if (profile == null || thrown != null) {
                this.send(player, false, "No player named \"" + name + "\" was found.");
            } else {
                this.addProfile(player, profile);
            }
        }).submit(this.container));
    }

    private void addProfile(final Player player, final GameProfile profile) {
        final WhitelistService whitelist = whitelist();
        final String name = profile.getName().orElse(profile.getUniqueId().toString());
        if (whitelist.isWhitelisted(profile)) {
            this.send(player, false, name + " is already on the whitelist.");
            return;
        }
        whitelist.addProfile(profile);
        this.logger.info("{} added {} to the whitelist", player.getName(), name);
        this.send(player, true, "Added " + name + " to the whitelist.");
    }

    private void remove(final Player player, final String id) {
        final WhitelistService whitelist = whitelist();
        final Optional<GameProfile> profile = whitelist.getWhitelistedProfiles().stream()
            .filter(candidate -> candidate.getUniqueId().toString().equals(id))
            .findFirst();
        if (!profile.isPresent()) {
            this.send(player, false, "That player is no longer on the whitelist.");
            return;
        }
        whitelist.removeProfile(profile.get());
        final String name = profile.get().getName().orElse(id);
        this.logger.info("{} removed {} from the whitelist", player.getName(), name);
        this.send(player, true, "Removed " + name + " from the whitelist.");
    }

    private void setMotd(final Player player, final String text) {
        final String[] lines = text.split("\n", -1);
        final StringBuilder motd = new StringBuilder();
        for (int i = 0; i < Math.min(lines.length, MOTD_LINES); i++) {
            String line = lines[i];
            line = line.length() > MOTD_LINE_LENGTH ? line.substring(0, MOTD_LINE_LENGTH) : line;
            if (i > 0) {
                motd.append('\n');
            }
            motd.append(AMPERSAND_CODE.matcher(line).replaceAll("\u00a7$1"));
        }
        final String value = motd.toString().replaceAll("\\s+$", "");
        final MinecraftServer server = (MinecraftServer) Sponge.getServer();
        server.setMOTD(value);
        // The server list shows the status the server built when it started, so it's changed too
        server.getServerStatusResponse().setServerDescription(new TextComponentString(value));
        if (server.isDedicatedServer()) {
            ServerControlProperties.saveMotd(server, value);
        }
        this.logger.info("{} set the MOTD to \"{}\"", player.getName(), value.replace("\n", "\\n"));
        this.send(player, true, "MOTD saved.");
    }

    private void setMaxPlayers(final Player player, final String text) {
        final int maxPlayers;
        try {
            maxPlayers = Integer.parseInt(text);
        } catch (final NumberFormatException e) {
            this.send(player, false, "\"" + text + "\" isn't a number.");
            return;
        }
        if (maxPlayers < 1 || maxPlayers > MOST_PLAYERS) {
            this.send(player, false, "Max players must be from 1 to " + MOST_PLAYERS + ".");
            return;
        }
        final MinecraftServer server = (MinecraftServer) Sponge.getServer();
        try {
            ObfuscationReflectionHelper.setPrivateValue(PlayerList.class, server.getPlayerList(), maxPlayers, MAX_PLAYERS_FIELD);
        } catch (final RuntimeException e) {
            this.logger.error("Couldn't change the server's player limit", e);
            this.send(player, false, "The player limit couldn't be changed.");
            return;
        }
        // The server list picks the new limit up within a few seconds
        if (server.isDedicatedServer()) {
            ServerControlProperties.saveMaxPlayers(server, maxPlayers);
        }
        this.logger.info("{} set max players to {}", player.getName(), maxPlayers);
        this.send(player, true, "Max players set to " + maxPlayers + ".");
    }

    private void setLoginMessage(final Player player, final String text) {
        final Optional<Path> file = loginFile();
        if (!file.isPresent()) {
            this.send(player, false, "Nucleus isn't installed, so there's no login message.");
            return;
        }
        final List<String> lines = new ArrayList<>();
        for (final String line : text.split("\n", -1)) {
            if (lines.size() < LOGIN_LINES) {
                lines.add(line.length() > LOGIN_LINE_LENGTH ? line.substring(0, LOGIN_LINE_LENGTH) : line);
            }
        }
        // Blank lines at the end would show as empty chat lines
        while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) {
            lines.remove(lines.size() - 1);
        }
        try {
            Files.write(file.get(), String.join(System.lineSeparator(), lines).getBytes(StandardCharsets.UTF_8));
        } catch (final IOException e) {
            this.logger.error("Couldn't save Nucleus's login message to " + file.get(), e);
            this.send(player, false, "The login message couldn't be saved.");
            return;
        }
        // Nucleus reads motd.txt again when it reloads
        Sponge.getCommandManager().process(Sponge.getServer().getConsole(), "nucleus reload");
        this.logger.info("{} changed Nucleus's login message", player.getName());
        this.send(player, true, "Login message saved.");
    }

    /**
     * Nucleus's login message, {@code motd.txt} in its config folder, when Nucleus is installed.
     */
    private static Optional<Path> loginFile() {
        return Sponge.getPluginManager().getPlugin(NUCLEUS)
            .map(nucleus -> Sponge.getConfigManager().getPluginConfig(nucleus).getDirectory().resolve(LOGIN_FILE));
    }

    private String readLoginMessage(final Path file) {
        if (!Files.exists(file)) {
            return "";
        }
        try {
            return String.join("\n", Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (final IOException e) {
            this.logger.error("Couldn't read Nucleus's login message from " + file, e);
            return "";
        }
    }

    /**
     * Clears the weather in the world the player is in, for as long as the game's own {@code /weather clear} would. Said in chat, as it
     * comes from the F12 menu rather than the Server Control window.
     */
    private void clearWeather(final Player player) {
        final World world = player.getWorld();
        world.setWeather(Weathers.CLEAR);
        this.logger.info(player.getName() + " cleared the weather in " + world.getName());
        player.sendMessage(Text.of(TextColors.GREEN, "The weather in ", TextColors.AQUA, world.getName(), TextColors.GREEN, " is clear."));
    }

    /**
     * Sets the time in the world the player is in to the next 7 in the morning (the day starts at 6, 1,000 ticks before it), so the days
     * counted go on rather than back.
     */
    private void morning(final Player player) {
        final World world = player.getWorld();
        final WorldProperties properties = world.getProperties();
        final long now = properties.getWorldTime();
        long time = now - Math.floorMod(now, TICKS_PER_DAY) + SEVEN_AM;
        if (time < now) {
            time += TICKS_PER_DAY;
        }
        properties.setWorldTime(time);
        this.logger.info(player.getName() + " set the time in " + world.getName() + " to 7am");
        player.sendMessage(Text.of(TextColors.GREEN, "It's 7am in ", TextColors.AQUA, world.getName(), TextColors.GREEN, "."));
    }

    private void send(final Player player, final boolean success, final String message) {
        final WhitelistService whitelist = whitelist();
        final List<ClientboundServerControlPacket.Player> players = new ArrayList<>();
        for (final GameProfile profile : whitelist.getWhitelistedProfiles()) {
            final UUID id = profile.getUniqueId();
            players.add(new ClientboundServerControlPacket.Player(id.toString(), profile.getName().orElse(id.toString()),
                Sponge.getServer().getPlayer(id).isPresent()));
        }
        players.sort(Comparator.comparing(entry -> entry.name.toLowerCase()));
        final Optional<Path> login = loginFile();
        final String motd = SECTION_CODE.matcher(((MinecraftServer) Sponge.getServer()).getMOTD()).replaceAll("&$1");
        this.network.sendTo(player, new ClientboundServerControlPacket(Sponge.getServer().hasWhitelist(), players,
            Sponge.getServer().getMaxPlayers(), Sponge.getServer().getOnlinePlayers().size(), motd, login.isPresent(),
            login.map(this::readLoginMessage).orElse(""), success, message));
    }

    private static WhitelistService whitelist() {
        return Sponge.getServiceManager().provideUnchecked(WhitelistService.class);
    }
}
