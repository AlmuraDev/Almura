/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.shared;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import org.jspecify.annotations.Nullable;

import java.util.function.Consumer;

/**
 * Opens a menu with data for the client's copy of it. NeoForge 26.4 takes that data from the menu provider
 * ({@code writeClientSideData}) instead of from {@code openMenu}, so the provider is wrapped to write it.
 */
public final class Menus {

    private Menus() {
    }

    public static void open(final Player player, final MenuProvider provider, final Consumer<RegistryFriendlyByteBuf> clientData) {
        player.openMenu(new WithClientData(provider, clientData));
    }

    private record WithClientData(MenuProvider provider, Consumer<RegistryFriendlyByteBuf> clientData) implements MenuProvider {

        @Override
        public Component getDisplayName() {
            return this.provider.getDisplayName();
        }

        @Override
        public @Nullable AbstractContainerMenu createMenu(final int containerId, final Inventory inventory, final Player player) {
            return this.provider.createMenu(containerId, inventory, player);
        }

        @Override
        public boolean shouldTriggerClientSideContainerClosingOnOpen() {
            return this.provider.shouldTriggerClientSideContainerClosingOnOpen();
        }

        @Override
        public void writeClientSideData(final ServerPlayer player, final AbstractContainerMenu menu, final RegistryFriendlyByteBuf buffer) {
            this.clientData.accept(buffer);
        }
    }
}
