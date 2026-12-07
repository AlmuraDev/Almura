/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.network;

import org.spongepowered.api.network.ChannelBuf;
import org.spongepowered.api.network.Message;

public final class ClientboundClaimDataPacket implements Message {

    public boolean isClaim;
    public String claimName;
    public String claimOwner;
    public boolean isWilderness;
    public boolean isTownClaim;
    public boolean isAdminClaim;
    public boolean isBasicClaim;
    public boolean isSubdivision;
    public double claimEconBalance;
    public String claimGreeting;
    public String claimFarewell;
    public String dateCreated;
    public String claimType;
    public int claimSize;
    public boolean isForSale;
    public boolean showWarnings;
    public double claimTaxRate;
    public double claimTaxes;
    public double claimBlockCost;
    public double claimBlockSell;
    public boolean hasWECUI;
    public double claimTaxBalance;
    public double claimSalePrice;
    // A bitmask of ClaimFlag.bit().
    public int claimFlags;
    public boolean killMonsters;
    // What abandoning the claim returns to its owner; NO_ECONOMY when claims cost claim blocks rather than money
    public double abandonRefund;
    public static final double NO_ECONOMY = -1;

    public ClientboundClaimDataPacket() {
    }

    public ClientboundClaimDataPacket(final boolean isClaim, final String claimName, final String claimOwner, final boolean isWilderness, final boolean isTownClaim, final boolean isAdminClaim, final boolean isBasicClaim, final boolean isSubdivision,
            final double claimEconBalance, final String claimGreeting, final String claimFarewell, final String dateCreated, final String claimType, final int claimSize, final boolean isForSale,
            final boolean showWarnings, final double claimTaxRate, final double claimTaxes, final double claimBlockCost, final double claimBlockSell, final boolean hasWECUI,
            final double claimTaxBalance, final double claimSalePrice, final int claimFlags, final boolean killMonsters,
            final double abandonRefund) {
        this.isClaim = isClaim;
        this.claimName = claimName;
        this.claimOwner = claimOwner;
        this.isWilderness = isWilderness;
        this.isTownClaim = isTownClaim;
        this.isAdminClaim = isAdminClaim;
        this.isBasicClaim = isBasicClaim;
        this.isSubdivision = isSubdivision;
        this.claimEconBalance = claimEconBalance;
        this.claimGreeting = claimGreeting;
        this.claimFarewell = claimFarewell;
        this.dateCreated = dateCreated;
        this.claimType = claimType;
        this.claimSize = claimSize;
        this.isForSale = isForSale;
        this.showWarnings = showWarnings;
        this.claimTaxRate = claimTaxRate;
        this.claimTaxes = claimTaxes;
        this.claimBlockCost = claimBlockCost;
        this.claimBlockSell = claimBlockSell;
        this.hasWECUI = hasWECUI;
        this.claimTaxBalance = claimTaxBalance;
        this.claimSalePrice = claimSalePrice;
        this.claimFlags = claimFlags;
        this.killMonsters = killMonsters;
        this.abandonRefund = abandonRefund;
    }

    @Override
    public void readFrom(final ChannelBuf buf) {
        this.isClaim = buf.readBoolean();
        this.claimName = buf.readString();
        this.claimOwner = buf.readString();
        this.isWilderness = buf.readBoolean();
        this.isTownClaim = buf.readBoolean();
        this.isAdminClaim = buf.readBoolean();
        this.isBasicClaim = buf.readBoolean();
        this.isSubdivision = buf.readBoolean();
        this.claimEconBalance = buf.readDouble();
        this.claimGreeting = buf.readString();
        this.claimFarewell = buf.readString();
        this.dateCreated = buf.readString();
        this.claimType = buf.readString();
        this.claimSize = buf.readInteger();
        this.isForSale = buf.readBoolean();
        this.showWarnings = buf.readBoolean();
        this.claimTaxRate = buf.readDouble();
        this.claimTaxes = buf.readDouble();
        this.claimBlockCost = buf.readDouble();
        this.claimBlockSell = buf.readDouble();
        this.hasWECUI = buf.readBoolean();
        this.claimTaxBalance = buf.readDouble();
        this.claimSalePrice = buf.readDouble();
        this.claimFlags = buf.readInteger();
        this.killMonsters = buf.readBoolean();
        this.abandonRefund = buf.readDouble();
    }

    @Override
    public void writeTo(final ChannelBuf buf) {
        buf.writeBoolean(this.isClaim);
        buf.writeString(this.claimName);
        buf.writeString(this.claimOwner);
        buf.writeBoolean(this.isWilderness);
        buf.writeBoolean(this.isTownClaim);
        buf.writeBoolean(this.isAdminClaim);
        buf.writeBoolean(this.isBasicClaim);
        buf.writeBoolean(this.isSubdivision);
        buf.writeDouble(this.claimEconBalance);
        buf.writeString(this.claimGreeting);
        buf.writeString(this.claimFarewell);
        buf.writeString(this.dateCreated);
        buf.writeString(this.claimType);
        buf.writeInteger(this.claimSize);
        buf.writeBoolean(this.isForSale);
        buf.writeBoolean(this.showWarnings);
        buf.writeDouble(this.claimTaxRate);
        buf.writeDouble(this.claimTaxes);
        buf.writeDouble(this.claimBlockCost);
        buf.writeDouble(this.claimBlockSell);
        buf.writeBoolean(this.hasWECUI);
        buf.writeDouble(this.claimTaxBalance);
        buf.writeDouble(this.claimSalePrice);
        buf.writeInteger(this.claimFlags);
        buf.writeBoolean(this.killMonsters);
        buf.writeDouble(this.abandonRefund);
    }
}
