/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.client;

import com.almuradev.almura.feature.menu.InGameScreens;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ClientboundServerControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ClientboundWorldControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ServerboundServerControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ServerboundWorldControl;
import net.minecraft.client.Minecraft;
import net.neoforged.neoforge.client.network.ClientPacketDistributor;
import org.jspecify.annotations.Nullable;

/**
 * Server Control and World Control on the client: asking the server for them (they open once it answers) and the F12 menu's clear
 * weather and 7am buttons, which the server answers in chat.
 */
public final class ClientServerControl {

    private static @Nullable ServerControlScreen serverScreen;
    private static @Nullable WorldControlScreen worldScreen;

    private ClientServerControl() {
    }

    /**
     * Asks the server for what Server Control shows; it opens once that arrives.
     */
    public static void requestServerControl() {
        sendServer(ServerboundServerControl.OPEN, "");
    }

    /**
     * Asks the server for its worlds; World Control opens once they arrive.
     */
    public static void requestWorldControl() {
        sendWorld(ServerboundWorldControl.OPEN, "");
    }

    /**
     * Clears the weather (the F12 menu's sun button).
     */
    public static void clearWeather() {
        sendServer(ServerboundServerControl.CLEAR_WEATHER, "");
    }

    /**
     * Sets the time in the player's world to 7am (the F12 menu's clock button).
     */
    public static void morning() {
        sendServer(ServerboundServerControl.MORNING, "");
    }

    static void sendServer(final int action, final String value) {
        ClientPacketDistributor.sendToServer(new ServerboundServerControl(action, value));
    }

    static void sendWorld(final int action, final String world) {
        ClientPacketDistributor.sendToServer(new ServerboundWorldControl(action, world));
    }

    // ---- From the server

    public static void onServerControl(final ClientboundServerControl message) {
        // Sent again after each change: the open window shows it
        if (serverScreen != null && InGameScreens.isShowing(serverScreen)) {
            serverScreen.update(message);
            return;
        }
        final ServerControlScreen opened = new ServerControlScreen(message);
        serverScreen = opened;
        InGameScreens.open(opened, Minecraft.getInstance().gui.screen());
    }

    public static void onWorldControl(final ClientboundWorldControl message) {
        if (worldScreen != null && InGameScreens.isShowing(worldScreen)) {
            worldScreen.update(message);
            return;
        }
        final WorldControlScreen opened = new WorldControlScreen(message);
        worldScreen = opened;
        InGameScreens.open(opened, Minecraft.getInstance().gui.screen());
    }
}
