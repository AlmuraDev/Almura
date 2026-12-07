/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.network.ClientboundClaimDataPacket;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.util.FontColors;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Asks before a claim is abandoned, saying what its owner gets back (GriefDefender's abandon-return-ratio of what its blocks cost), and
 * warning in red when that's nothing.
 */
@SideOnly(Side.CLIENT)
final class ClaimAbandonScreen extends BasicScreen {

    private static final int WIDTH = 280;

    private final double refund;
    private final boolean owner, adminClaim;
    private final Runnable abandon;

    /**
     * @param refund what the owner gets back, or {@link ClientboundClaimDataPacket#NO_ECONOMY} when claims cost claim blocks
     * @param owner whether the player abandoning the claim owns it
     */
    ClaimAbandonScreen(final GuiScreen parent, final double refund, final boolean owner, final boolean adminClaim, final Runnable abandon) {
        super(parent);
        this.refund = refund;
        this.owner = owner;
        this.adminClaim = adminClaim;
        this.abandon = abandon;
    }

    @Override
    public void construct() {
        this.guiscreenBackground = false;

        final BasicForm form = new BasicForm(WIDTH, 92, "Abandon Claim");
        form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        form.setMovable(true);
        form.setClosable(true);
        form.setBorder(FontColors.WHITE, 1, 185);
        form.setBackgroundAlpha(235);
        form.setPadding(4, 20, 4, 4);

        final String who = this.owner ? "You" : "The owner";
        final String result;
        if (this.adminClaim) {
            result = TextFormatting.GRAY + "Admin claims cost nothing, so nothing is returned.";
        } else if (this.refund == ClientboundClaimDataPacket.NO_ECONOMY) {
            result = TextFormatting.GRAY + "Its claim blocks are returned.";
        } else if (this.refund > 0) {
            result = who + " will receive " + TextFormatting.GREEN + "$" + ClaimGui.MONEY.format(this.refund) + TextFormatting.WHITE + ".";
        } else {
            result = TextFormatting.RED + "Warning: " + (this.owner ? "you" : "the owner") + " will receive nothing for it.";
        }

        final UILabel question = ClaimGui.label("Do you wish to abandon this claim?", 0, 0);
        final UILabel outcome = ClaimGui.label(result, 0, 14);

        final UIButton yes = ClaimGui.button("Yes", 60, () -> {
            this.close();
            this.abandon.run();
        });
        yes.setPosition(-64, 0, Anchor.RIGHT | Anchor.BOTTOM);
        final UIButton no = ClaimGui.button("No", 60, this::close);
        no.setPosition(0, 0, Anchor.RIGHT | Anchor.BOTTOM);

        form.add(question, outcome, yes, no);
        addToScreen(form);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
