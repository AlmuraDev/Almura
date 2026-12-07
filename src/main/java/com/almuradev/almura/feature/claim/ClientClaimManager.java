/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim;

import com.almuradev.almura.feature.claim.network.ServerboundClaimAdminPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimGuiRequestPacket;
import com.almuradev.almura.feature.claim.network.ServerboundPlayerClaimsPacket;
import com.almuradev.almura.feature.notification.ClientNotificationManager;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.almuradev.core.event.Witness;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;

import java.util.Collections;

import javax.inject.Inject;
import javax.inject.Singleton;

@SideOnly(Side.CLIENT)
@Singleton
public final class ClientClaimManager implements Witness {

    //Note:  these values are set since the client won't receive the update packet inDev, so we set these to make the GUI function.
    private final ChannelBinding.IndexedMessageChannel network;
    public double claimEconBalance = 0.0;
    public double claimTaxes = 0.0;
    public double claimBlockSell = 0.0;
    public double claimBlockCost = 0.0;
    public int claimSize = 0;
    public boolean isClaim = false;
    public boolean isWilderness = true;
    public boolean isTownClaim = false;
    public boolean isAdminClaim = false;
    public boolean isBasicClaim = false;
    public boolean isSubdivision = false;
    public boolean isForSale = false;
    public boolean showWarnings = true;
    public boolean hasWECUI = false;
    public String claimName = "";
    public String claimOwner = "";
    public String claimGreeting = "";
    public String claimFarewell = "";
    public String dateCreated = "";
    public String claimType = "";
    public double claimTaxRate;
    public double claimTaxBalance;
    public double claimSalePrice;
    // A bitmask of ClaimFlag.bit().
    public int claimFlags;
    public boolean killMonsters;
    // What abandoning the claim returns to its owner (ClientboundClaimDataPacket.NO_ECONOMY without an economy)
    public double abandonRefund;

    @Inject
    public ClientClaimManager(@ChannelId(NetworkConfig.CHANNEL) final ChannelBinding.IndexedMessageChannel network) {
        this.network = network;
    }

    public void requestClaimGUI() {
        this.network.sendToServer(new ServerboundClaimGuiRequestPacket());
    }

    /**
     * Asks to open Player Claims, the claims the player owns; it opens once the server's answer arrives.
     */
    public void requestPlayerClaims() {
        this.network.sendToServer(new ServerboundPlayerClaimsPacket(ServerboundPlayerClaimsPacket.OPEN, ""));
    }

    /**
     * Asks to open Admin Claims, the server's admin claims, for GriefDefender administrators.
     */
    public void requestAdminClaims() {
        this.network.sendToServer(new ServerboundPlayerClaimsPacket(ServerboundPlayerClaimsPacket.OPEN, "", true));
    }

    /**
     * Asks to open Admin Control, at the default group's options for all claim types.
     */
    public void requestAdminControl() {
        this.network.sendToServer(new ServerboundClaimAdminPacket("", ClaimAdminOption.ALL, Collections.emptyMap()));
    }
}
