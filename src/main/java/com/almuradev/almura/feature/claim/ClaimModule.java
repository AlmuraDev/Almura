/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import com.almuradev.almura.feature.claim.gui.AdminControlScreen;
import com.almuradev.almura.feature.claim.gui.ClaimBuilderScreen;
import com.almuradev.almura.feature.claim.gui.ClaimManageScreen;
import com.almuradev.almura.feature.claim.gui.PlayerClaimsScreen;
import com.almuradev.almura.feature.claim.network.ClientboundClaimAdminPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimBuilderPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimBuilderResultPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimDataPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimGuiResponsePacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimResizePacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimTrustPacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimVisualPacket;
import com.almuradev.almura.feature.claim.network.ClientboundPlayerClaimsPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimActionPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimAdminPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiAbandonRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiFlagsRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiForSaleRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiSaveRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiSetSpawnRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiToggleDenyMessagesRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiToggleVisualsRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimResizePacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimStakePacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimTrustPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimTypePacket;
import com.almuradev.almura.feature.claim.network.ServerboundPlayerClaimsPacket;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimAdminPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimBuilderPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimBuilderResultPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimDataPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimGuiResponsePacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimResizePacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimTrustPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundClaimVisualPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ClientboundPlayerClaimsPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimActionPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimAdminPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiAbandonRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiFlagsRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiForSaleRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiSaveRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiSetSpawnRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiToggleDenyMessagesRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimGuiToggleVisualsRequestPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimResizePacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimStakePacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimTrustPacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundClaimTypePacketHandler;
import com.almuradev.almura.feature.claim.network.handler.ServerboundPlayerClaimsPacketHandler;
import com.almuradev.almura.shared.inject.ClientBinder;
import com.almuradev.almura.shared.inject.CommonBinder;
import com.almuradev.almura.shared.plugin.Plugin;
import net.kyori.violet.AbstractModule;
import org.spongepowered.api.Platform;
import org.spongepowered.api.Sponge;
import org.spongepowered.common.SpongeImplHooks;

public final class ClaimModule extends AbstractModule implements CommonBinder {

    @Override
    protected void configure() {
        // Safe to register both during Common
        // Note: the order in which the packets are registered will affect everything, register client/server packets in the same order.
        this.packet().bind(ClientboundClaimDataPacket.class, binder -> binder.handler(ClientboundClaimDataPacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundClaimGuiResponsePacket.class, binder -> binder.handler(ClientboundClaimGuiResponsePacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundClaimVisualPacket.class, binder -> binder.handler(ClientboundClaimVisualPacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundClaimBuilderPacket.class, binder -> binder.handler(ClientboundClaimBuilderPacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundClaimBuilderResultPacket.class, binder -> binder.handler(ClientboundClaimBuilderResultPacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundClaimResizePacket.class, binder -> binder.handler(ClientboundClaimResizePacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundClaimTrustPacket.class, binder -> binder.handler(ClientboundClaimTrustPacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundClaimAdminPacket.class, binder -> binder.handler(ClientboundClaimAdminPacketHandler.class, Platform.Type.CLIENT));
        this.packet().bind(ClientboundPlayerClaimsPacket.class, binder -> binder.handler(ClientboundPlayerClaimsPacketHandler.class, Platform.Type.CLIENT));

        if (SpongeImplHooks.isDeobfuscatedEnvironment()) {
            loadServerModules();
        } else {
            if (Sponge.getPluginManager().isLoaded("griefdefender")) {
                loadServerModules();
            }
        }
        this.on(Platform.Type.CLIENT, () -> {
            final class ClientModule extends AbstractModule implements ClientBinder {
                @Override
                protected void configure() {

                    this.facet().add(ClientClaimManager.class);
                    this.facet().add(ClientClaimVisuals.class);

                    if (!SpongeImplHooks.isDeobfuscatedEnvironment()) { //Only register these packets this way IF running production mode
                        System.out.println("Registering Client Packets!!!");
                        this.packet().bind(ServerboundClaimGuiRequestPacket.class);
                        this.packet().bind(ServerboundClaimGuiSaveRequestPacket.class);
                        this.packet().bind(ServerboundClaimGuiAbandonRequestPacket.class);
                        this.packet().bind(ServerboundClaimGuiToggleVisualsRequestPacket.class);
                        this.packet().bind(ServerboundClaimGuiToggleDenyMessagesRequestPacket.class);
                        this.packet().bind(ServerboundClaimGuiForSaleRequestPacket.class);
                        this.packet().bind(ServerboundClaimGuiSetSpawnRequestPacket.class);
                        this.packet().bind(ServerboundClaimGuiFlagsRequestPacket.class);
                        this.packet().bind(ServerboundClaimActionPacket.class);
                        this.packet().bind(ServerboundClaimStakePacket.class);
                        this.packet().bind(ServerboundClaimResizePacket.class);
                        this.packet().bind(ServerboundClaimTrustPacket.class);
                        this.packet().bind(ServerboundClaimAdminPacket.class);
                        this.packet().bind(ServerboundClaimTypePacket.class);
                        this.packet().bind(ServerboundPlayerClaimsPacket.class);
                    }

                    this.requestStaticInjection(ClaimManageScreen.class);
                    this.requestStaticInjection(ClaimBuilderScreen.class);
                    this.requestStaticInjection(AdminControlScreen.class);
                    this.requestStaticInjection(PlayerClaimsScreen.class);
                }
            }
            this.install(new ClientModule());
        });
    }

    private void loadServerModules() {
        // Note:  Can't register these during a normal load because the packet handler registration causes the class load of serverClaimManager.
        System.out.println("Registering Server Packets");
        this.packet().bind(ServerboundClaimGuiRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimGuiSaveRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiSaveRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimGuiAbandonRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiAbandonRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimGuiToggleVisualsRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiToggleVisualsRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimGuiToggleDenyMessagesRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiToggleDenyMessagesRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimGuiForSaleRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiForSaleRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimGuiSetSpawnRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiSetSpawnRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimGuiFlagsRequestPacket.class, binder -> binder.handler(ServerboundClaimGuiFlagsRequestPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimActionPacket.class, binder -> binder.handler(ServerboundClaimActionPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimStakePacket.class, binder -> binder.handler(ServerboundClaimStakePacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimResizePacket.class, binder -> binder.handler(ServerboundClaimResizePacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimTrustPacket.class, binder -> binder.handler(ServerboundClaimTrustPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimAdminPacket.class, binder -> binder.handler(ServerboundClaimAdminPacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundClaimTypePacket.class, binder -> binder.handler(ServerboundClaimTypePacketHandler.class, Platform.Type.SERVER));
        this.packet().bind(ServerboundPlayerClaimsPacket.class, binder -> binder.handler(ServerboundPlayerClaimsPacketHandler.class, Platform.Type.SERVER));
        this.facet().add(ServerClaimManager.class);
    }
}
