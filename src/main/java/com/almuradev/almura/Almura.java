/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura;

import com.almuradev.almura.content.AlmuraContent;
import com.almuradev.almura.core.database.AlmuraServerConfig;
import com.almuradev.almura.feature.accessory.server.ServerAccessories;
import com.almuradev.almura.feature.animal.ReplaceDropModifier;
import com.almuradev.almura.feature.animal.ServerAnimals;
import com.almuradev.almura.feature.bank.server.ServerBank;
import com.almuradev.almura.feature.cache.Caches;
import com.almuradev.almura.feature.death.server.ServerDeath;
import com.almuradev.almura.feature.economy.Economy;
import com.almuradev.almura.feature.exchange.server.ServerExchange;
import com.almuradev.almura.feature.guide.server.ServerGuide;
import com.almuradev.almura.feature.hud.server.ServerBiomeNames;
import com.almuradev.almura.feature.hud.server.ServerHud;
import com.almuradev.almura.feature.machine.Machines;
import com.almuradev.almura.feature.membership.server.ServerMemberships;
import com.almuradev.almura.feature.menu.ingame.server.ServerFeatures;
import com.almuradev.almura.feature.moc.MocDrops;
import com.almuradev.almura.feature.moc.MocFishing;
import com.almuradev.almura.feature.claim.server.ServerClaims;
import com.almuradev.almura.feature.nick.server.ServerNicks;
import com.almuradev.almura.feature.worldalias.server.WorldAlias;
import com.almuradev.almura.feature.notification.server.ServerNotifications;
import com.almuradev.almura.feature.permission.server.SingleplayerOperator;
import com.almuradev.almura.feature.skills.server.ServerSkills;
import com.almuradev.almura.feature.store.server.ServerStore;
import com.almuradev.almura.feature.title.server.ServerTitles;
import com.almuradev.almura.feature.treefeller.SaplingOwners;
import com.almuradev.almura.feature.refill.ServerHotbarRefill;
import com.almuradev.almura.feature.treefeller.ServerTreeFeller;
import com.almuradev.almura.feature.worldedit.server.WorldEditPermissions;
import com.almuradev.almura.feature.worldload.server.ServerWorldLoad;
import com.almuradev.almura.network.AlmuraNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Almura's NeoForge entry point, on both sides. The 1.12.2 features in legacy/ come back here as they are ported.
 */
@Mod(Almura.ID)
public final class Almura {

    public static final String ID = "almura";
    public static final Logger LOGGER = LoggerFactory.getLogger("Almura");

    public Almura(final IEventBus modBus, final ModContainer container) {
        LOGGER.info("Almura {} starting", container.getModInfo().getVersion());
        // Blocks, items and creative tabs from the content folders, as on 1.12
        AlmuraContent.register(modBus);
        AlmuraNetwork.register(modBus);
        // Hoppers and pipes reach the caches
        modBus.addListener(Caches::onRegisterCapabilities);
        modBus.addListener(Machines::onRegisterCapabilities);
        // What the server does for Almura's players: the HUD's data, notifications
        NeoForge.EVENT_BUS.register(new ServerHud());
        // Cutting a fruit tree's log fells the whole tree, as on 3.5
        NeoForge.EVENT_BUS.register(new ServerTreeFeller());
        // Almura's farm animals: breeding names and litters, feeding the young, grazing, and harvests that tire, as on 3.5
        NeoForge.EVENT_BUS.register(new ServerAnimals());
        // The loot modifier swapping drops (clams in the catch, sunflower seeds)
        ReplaceDropModifier.register(modBus);
        // TerrainControl's biome names for the HUD, when it is installed
        NeoForge.EVENT_BUS.register(new ServerBiomeNames());
        // Tells players when the server loads a world after it is up
        NeoForge.EVENT_BUS.register(new ServerWorldLoad());
        // The owner of a singleplayer world gets every permission
        NeoForge.EVENT_BUS.register(new SingleplayerOperator());
        // Mo' Creatures' drops made Almura's, and its fish caught with a rod, when it's installed
        if (ModList.get().isLoaded("mocreatures")) {
            NeoForge.EVENT_BUS.register(new MocDrops());
            NeoForge.EVENT_BUS.register(new MocFishing());
        }
        // WorldEdit asks LuckPerms for its permissions, as it asked Sponge on 3.5
        if (WorldEditPermissions.wanted()) {
            NeoForge.EVENT_BUS.register(new WorldEditPermissions());
        }
        // The server's economy (Sponge's, such as EconomyLite's) for the HUD's money, when there is one
        Economy.install();
        NeoForge.EVENT_BUS.register(new ServerNotifications());
        // Who may open the Features menu (F12) and see its administrator buttons
        NeoForge.EVENT_BUS.register(new ServerFeatures());
        NeoForge.EVENT_BUS.register(new ServerGuide());
        // The bank, on Almura's database (config/almura/server.toml) and the server's economy
        container.registerConfig(ModConfig.Type.LOCAL, AlmuraServerConfig.SPEC, AlmuraServerConfig.FILE);
        NeoForge.EVENT_BUS.register(new ServerBank());
        // The server's Skills plugin, for the HUD and the Features menu's Skills, when it has one
        ServerSkills.install();
        // Titles and nicknames (Nucleus), above players' names
        NeoForge.EVENT_BUS.register(new ServerTitles());
        ServerNicks.install();
        ServerClaims.install();
        WorldAlias.install();
        // Trees grown from saplings lose the planter as their owner, so Skills gates their logs like wild ones
        SaplingOwners.install();
        // Memberships: ranks bought with money or skills (LuckPerms' members track)
        NeoForge.EVENT_BUS.register(new ServerMemberships());
        // Accessories players wear, seen by everyone
        NeoForge.EVENT_BUS.register(new ServerAccessories());
        // Exchanges and stores, on the same database and economy
        NeoForge.EVENT_BUS.register(new ServerExchange());
        NeoForge.EVENT_BUS.register(new ServerStore());
        // The death penalty: part of the wallet dropped as coins, the death screen and Revive
        NeoForge.EVENT_BUS.register(new ServerDeath());
        // A used-up stack in the hand is refilled from the inventory, as Inventory Tweaks did on 3.5 (/almura refill off to opt out)
        ServerHotbarRefill.register(modBus);
        NeoForge.EVENT_BUS.register(new ServerHotbarRefill());
    }
}
