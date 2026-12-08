/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.server;

import com.almuradev.almura.Almura;
import com.almuradev.almura.core.permission.RuntimePermissions;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ClientboundServerControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ServerboundServerControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.WhitelistEntry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.UserWhiteList;
import net.minecraft.server.players.UserWhiteListEntry;
import net.minecraft.util.Util;
import net.minecraft.world.clock.ServerClockManager;
import net.minecraft.world.clock.WorldClock;
import net.neoforged.neoforge.network.PacketDistributor;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.regex.Pattern;

/**
 * Server Control, as 3.5's: turns the whitelist on and off, adds players to it and takes them off, sets the MOTD and how many players may
 * be online at once, and edits Nucleus's login message ({@code config/nucleus/motd.txt}), as an administrator ({@code almura.server.admin})
 * asks from the menu. The server saves each change as it does its own: the whitelist to {@code whitelist.json}, whether it's on, the MOTD
 * and the player limit to {@code server.properties}. Also the F12 menu's clear weather and 7am buttons.
 */
public final class ServerControl {

    public static final String PERMISSION = Almura.ID + ".server.admin";
    // The MOTD is shown in two lines in the server list; more are cut off
    private static final int MOTD_LINES = 2, MOTD_LINE_LENGTH = 120, MOST_PLAYERS = 1000, LOGIN_LINES = 10, LOGIN_LINE_LENGTH = 256;
    // A day is 24,000 ticks from 6am; 7am is 1,000 ticks in
    private static final long TICKS_PER_DAY = 24000L, SEVEN_AM = 1000L;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern AMPERSAND_CODE = Pattern.compile("&([0-9a-fk-orA-FK-OR])");
    private static final Pattern SECTION_CODE = Pattern.compile("\u00a7([0-9a-fk-orA-FK-OR])");

    private ServerControl() {
    }

    public static void handle(final ServerPlayer player, final ServerboundServerControl message) {
        if (!RuntimePermissions.has(player, PERMISSION)) {
            denied(player);
            return;
        }
        switch (message.action()) {
            case ServerboundServerControl.OPEN -> send(player, true, "");
            case ServerboundServerControl.WHITELIST -> setWhitelist(player, Boolean.parseBoolean(message.value()));
            case ServerboundServerControl.ADD -> add(player, message.value().strip());
            case ServerboundServerControl.REMOVE -> remove(player, message.value());
            case ServerboundServerControl.MOTD -> setMotd(player, message.value());
            case ServerboundServerControl.MAX_PLAYERS -> setMaxPlayers(player, message.value().strip());
            case ServerboundServerControl.LOGIN_MESSAGE -> setLoginMessage(player, message.value());
            case ServerboundServerControl.CLEAR_WEATHER -> clearWeather(player);
            case ServerboundServerControl.MORNING -> morning(player);
            default -> {
            }
        }
    }

    static void denied(final ServerPlayer player) {
        player.sendSystemMessage(Component.literal("Access denied, missing permission: ")
            .append(Component.literal(PERMISSION).withStyle(ChatFormatting.AQUA))
            .append(Component.literal(".")));
    }

    private static MinecraftServer server(final ServerPlayer player) {
        return player.level().getServer();
    }

    private static void setWhitelist(final ServerPlayer player, final boolean on) {
        // The dedicated server saves 'white-list' to server.properties as it's changed. Players already online stay, as in 3.5
        server(player).setUsingWhitelist(on);
        Almura.LOGGER.info("{} turned the whitelist {}", player.getScoreboardName(), on ? "on" : "off");
        send(player, true, on ? "Whitelist on: only the players listed (and operators) may join." : "Whitelist off: anyone may join.");
    }

    private static void add(final ServerPlayer player, final String name) {
        if (!NAME.matcher(name).matches()) {
            send(player, false, "\"" + name + "\" isn't a player name.");
            return;
        }
        final MinecraftServer server = server(player);
        final ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) {
            addProfile(player, online.nameAndId());
            return;
        }
        // Players who have never joined are looked up with Mojang, away from the server thread
        CompletableFuture.supplyAsync(() -> server.services().nameToIdCache().get(name), Util.backgroundExecutor())
            .whenComplete((found, thrown) -> server.execute(() -> {
                if (player.hasDisconnected()) {
                    return;
                }
                if (thrown != null || found == null || found.isEmpty()) {
                    send(player, false, "No player named \"" + name + "\" was found.");
                } else {
                    addProfile(player, found.get());
                }
            }));
    }

    private static void addProfile(final ServerPlayer player, final NameAndId profile) {
        final UserWhiteList whitelist = server(player).getPlayerList().getWhiteList();
        if (whitelist.isWhiteListed(profile)) {
            send(player, false, profile.name() + " is already on the whitelist.");
            return;
        }
        whitelist.add(new UserWhiteListEntry(profile));
        Almura.LOGGER.info("{} added {} to the whitelist", player.getScoreboardName(), profile.name());
        send(player, true, "Added " + profile.name() + " to the whitelist.");
    }

    private static void remove(final ServerPlayer player, final String id) {
        final UserWhiteList whitelist = server(player).getPlayerList().getWhiteList();
        final Optional<NameAndId> profile = whitelist.getEntries().stream()
            .map(UserWhiteListEntry::getUser)
            .filter(user -> user != null && user.id().toString().equals(id))
            .findFirst();
        if (profile.isEmpty()) {
            send(player, false, "That player is no longer on the whitelist.");
            return;
        }
        whitelist.remove(profile.get());
        Almura.LOGGER.info("{} removed {} from the whitelist", player.getScoreboardName(), profile.get().name());
        send(player, true, "Removed " + profile.get().name() + " from the whitelist.");
    }

    private static void setMotd(final ServerPlayer player, final String text) {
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
        final MinecraftServer server = server(player);
        // A dedicated server also saves it to server.properties
        server.setMotd(value);
        // The server list's status is built again from it straight away, rather than when it next expires
        server.invalidateStatus();
        Almura.LOGGER.info("{} set the MOTD to \"{}\"", player.getScoreboardName(), value.replace("\n", "\\n"));
        send(player, true, "MOTD saved.");
    }

    private static void setMaxPlayers(final ServerPlayer player, final String text) {
        final int maxPlayers;
        try {
            maxPlayers = Integer.parseInt(text);
        } catch (final NumberFormatException e) {
            send(player, false, "\"" + text + "\" isn't a number.");
            return;
        }
        if (maxPlayers < 1 || maxPlayers > MOST_PLAYERS) {
            send(player, false, "Max players must be from 1 to " + MOST_PLAYERS + ".");
            return;
        }
        if (!(server(player) instanceof final DedicatedServer dedicated)) {
            send(player, false, "Only a dedicated server's player limit can be changed.");
            return;
        }
        // Saved to server.properties; the player list and the server list read it from there
        dedicated.setMaxPlayers(maxPlayers);
        dedicated.invalidateStatus();
        Almura.LOGGER.info("{} set max players to {}", player.getScoreboardName(), maxPlayers);
        send(player, true, "Max players set to " + maxPlayers + ".");
    }

    private static void setLoginMessage(final ServerPlayer player, final String text) {
        final Optional<Path> file = NucleusLogin.file();
        if (file.isEmpty()) {
            send(player, false, "Nucleus isn't installed, so there's no login message.");
            return;
        }
        final List<String> lines = new ArrayList<>();
        for (final String line : text.split("\n", -1)) {
            if (lines.size() < LOGIN_LINES) {
                lines.add(line.length() > LOGIN_LINE_LENGTH ? line.substring(0, LOGIN_LINE_LENGTH) : line);
            }
        }
        // Blank lines at the end would show as empty chat lines
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isBlank()) {
            lines.remove(lines.size() - 1);
        }
        try {
            Files.createDirectories(file.get().getParent());
            Files.writeString(file.get(), String.join(System.lineSeparator(), lines), StandardCharsets.UTF_8);
        } catch (final IOException e) {
            Almura.LOGGER.error("Couldn't save Nucleus's login message to {}", file.get(), e);
            send(player, false, "The login message couldn't be saved.");
            return;
        }
        // Nucleus reads motd.txt again when it reloads
        NucleusLogin.reload();
        Almura.LOGGER.info("{} changed Nucleus's login message", player.getScoreboardName());
        send(player, true, "Login message saved.");
    }

    private static String readLoginMessage(final Path file) {
        if (!Files.exists(file)) {
            return "";
        }
        try {
            return String.join("\n", Files.readAllLines(file, StandardCharsets.UTF_8));
        } catch (final IOException e) {
            Almura.LOGGER.error("Couldn't read Nucleus's login message from {}", file, e);
            return "";
        }
    }

    /**
     * Clears the weather for as long as the game's own {@code /weather clear} would. On 26.3 the weather is the server's, not each world's.
     * Said in chat, as it comes from the F12 menu rather than the Server Control window.
     */
    private static void clearWeather(final ServerPlayer player) {
        final ServerLevel level = player.level();
        server(player).setWeatherParameters(ServerLevel.RAIN_DELAY.sample(level.getRandom()), 0, false, false);
        Almura.LOGGER.info("{} cleared the weather", player.getScoreboardName());
        player.sendSystemMessage(Component.literal("The weather is clear.").withStyle(ChatFormatting.GREEN));
    }

    /**
     * Sets the clock of the world the player is in to the next 7 in the morning (the day starts at 6, 1,000 ticks before it), so the days
     * counted go on rather than back. On 26.3 a world's time is its dimension type's clock, which worlds of the same type share.
     */
    private static void morning(final ServerPlayer player) {
        final ServerLevel level = player.level();
        final String world = worldName(level);
        final Optional<Holder<WorldClock>> clock = level.dimensionTypeRegistration().value().defaultClock();
        if (clock.isEmpty()) {
            player.sendSystemMessage(Component.literal("There's no day and night in ").withStyle(ChatFormatting.RED)
                .append(Component.literal(world).withStyle(ChatFormatting.AQUA))
                .append(Component.literal(".").withStyle(ChatFormatting.RED)));
            return;
        }
        final ServerClockManager clocks = server(player).clockManager();
        final long now = clocks.getInstance(clock.get()).totalTicks();
        long time = now - Math.floorMod(now, TICKS_PER_DAY) + SEVEN_AM;
        if (time < now) {
            time += TICKS_PER_DAY;
        }
        clocks.setTotalTicks(clock.get(), time);
        Almura.LOGGER.info("{} set the time in {} to 7am", player.getScoreboardName(), world);
        player.sendSystemMessage(Component.literal("It's 7am in ").withStyle(ChatFormatting.GREEN)
            .append(Component.literal(world).withStyle(ChatFormatting.AQUA))
            .append(Component.literal(".").withStyle(ChatFormatting.GREEN)));
    }

    /**
     * A world's name as players know it: the save's name for the main world, otherwise its key.
     */
    static String worldName(final ServerLevel level) {
        if (level.dimension() == net.minecraft.world.level.Level.OVERWORLD) {
            return level.getServer().getWorldData().getLevelName();
        }
        return level.dimension().identifier().toString();
    }

    private static void send(final ServerPlayer player, final boolean success, final String message) {
        final MinecraftServer server = server(player);
        final List<WhitelistEntry> players = new ArrayList<>();
        for (final UserWhiteListEntry entry : server.getPlayerList().getWhiteList().getEntries()) {
            final NameAndId user = entry.getUser();
            if (user == null) {
                continue;
            }
            final UUID id = user.id();
            players.add(new WhitelistEntry(id.toString(), user.name(), server.getPlayerList().getPlayer(id) != null));
        }
        players.sort(Comparator.comparing(entry -> entry.name().toLowerCase(Locale.ROOT)));
        final Optional<Path> login = NucleusLogin.file();
        final String motd = SECTION_CODE.matcher(server.getMotd() == null ? "" : server.getMotd()).replaceAll("&$1");
        PacketDistributor.sendToPlayer(player, new ClientboundServerControl(server.isUsingWhitelist(), players, server.getMaxPlayers(),
            server.getPlayerCount(), motd, login.isPresent(), login.map(ServerControl::readLoginMessage).orElse(""), success, message));
    }
}
