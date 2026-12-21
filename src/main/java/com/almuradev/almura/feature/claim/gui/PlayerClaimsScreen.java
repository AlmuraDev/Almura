/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.network.ClientboundPlayerClaimsPacket;
import com.almuradev.almura.feature.claim.network.ServerboundPlayerClaimsPacket;
import com.almuradev.almura.shared.client.ui.BottomRow;
import com.almuradev.almura.shared.network.NetworkConfig;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.MalisisGui;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.container.BasicList;
import net.malisis.core.client.gui.component.container.dialog.BasicMessageBox;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxButtons;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxResult;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.button.builder.UIButtonBuilder;
import net.malisis.core.renderer.font.FontOptions;
import net.malisis.core.util.FontColors;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;

import javax.annotation.Nullable;
import javax.inject.Inject;

/**
 * The claims the player owns: where each is, its size, what its blocks are worth, its taxes per day and any taxes it owes, which can be
 * paid here, one claim or all of them. Above the list, how many claims of each type the player has of how many they may have; below it,
 * the totals.
 */
@SideOnly(Side.CLIENT)
public final class PlayerClaimsScreen extends BasicScreen {

    @Inject @ChannelId(NetworkConfig.CHANNEL) private static ChannelBinding.IndexedMessageChannel network;

    private static final int WIDTH = 470, LIST_WIDTH = WIDTH - 6 - 6, LIST_HEIGHT = 125, ROW_HEIGHT = 27, LIST_Y = 28;
    // Where the right-aligned columns end, and how wide the claim's name may be, from the left of a row
    private static final int VALUE_RIGHT = 286, TAX_RIGHT = 364, OWED_RIGHT = 440, NAME_WIDTH = 205, DETAIL_WIDTH = 360;
    private static final int TOTALS_Y = LIST_Y + LIST_HEIGHT + 4;

    private ClientboundPlayerClaimsPacket data;
    private BasicForm form;
    private BasicList<ClientboundPlayerClaimsPacket.Entry> list;
    private UILabel limits, balance, empty, totalLabel, totalValue, totalTax, totalOwed, status;
    private UIButton teleport, paySelected, payAll;

    public PlayerClaimsScreen(@Nullable final GuiScreen parent, final ClientboundPlayerClaimsPacket data) {
        super(parent);
        this.data = data;
    }

    @Override
    public void construct() {
        this.guiscreenBackground = false;
        Keyboard.enableRepeatEvents(true);

        // The same window lists the server's admin claims for administrators: no limits, money or taxes, as admin claims have none
        final boolean admin = this.data.admin;
        this.form = new BasicForm(WIDTH, 200, admin ? "Admin Claims" : "Player Claims");
        this.form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        this.form.setMovable(true);
        this.form.setClosable(true);
        this.form.setBorder(FontColors.WHITE, 1, 185);
        this.form.setBackgroundAlpha(215);
        this.form.setPadding(6, 20, 6, 6);

        this.limits = ClaimGui.label("", 0, 0);
        this.limits.setTooltip("How many claims of each type you own, of how many you may own");
        this.balance = ClaimGui.label("", 0, 0);
        this.balance.setPosition(-2, 0, Anchor.RIGHT | Anchor.TOP);

        final UILabel nameHeading = ClaimGui.grey("Claim", 2, 15);
        final UILabel valueHeading = toRight(ClaimGui.grey("Est. value", 0, 0), VALUE_RIGHT, 15);
        valueHeading.setTooltip("What the claim's blocks cost at your price per block");
        final UILabel taxHeading = toRight(ClaimGui.grey("Taxes/day", 0, 0), TAX_RIGHT, 15);
        taxHeading.setTooltip("The claim's blocks times your tax rate");
        final UILabel owedHeading = toRight(ClaimGui.grey("Owed", 0, 0), OWED_RIGHT, 15);
        owedHeading.setTooltip("Taxes the claim owes that weren't paid when they fell due");

        this.list = new BasicList<>(LIST_WIDTH, LIST_HEIGHT);
        this.list.setBorder(FontColors.WHITE, 1, 185);
        this.list.setPadding(2, 2);
        this.list.setItemComponentSpacing(1);
        this.list.setItemComponentFactory(ClaimRow::new);
        this.list.setPosition(0, LIST_Y);
        this.list.setSelectConsumer(claim -> this.updateButtons());

        this.empty = ClaimGui.grey(admin ? "There are no admin claims." : "You don't own any claims.", 0, 0);
        this.empty.setPosition(0, LIST_Y + LIST_HEIGHT / 2 - 4, Anchor.CENTER | Anchor.TOP);

        this.totalLabel = ClaimGui.label("", 2, TOTALS_Y);
        this.totalValue = toRight(ClaimGui.label("", 0, 0), VALUE_RIGHT, TOTALS_Y);
        this.totalTax = toRight(ClaimGui.label("", 0, 0), TAX_RIGHT, TOTALS_Y);
        this.totalOwed = toRight(ClaimGui.label("", 0, 0), OWED_RIGHT, TOTALS_Y);

        this.status = ClaimGui.label("", 2, TOTALS_Y + 14);

        this.payAll = new UIButtonBuilder()
            .width(90)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .position(-44, 0)
            .text("Pay all taxes")
            .onClick(this::payAll)
            .build("button.playerclaims.payall");
        this.paySelected = new UIButtonBuilder()
            .width(110)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .position(-44 - 90 - 4, 0)
            .text("Pay selected")
            .onClick(this::paySelected)
            .build("button.playerclaims.pay");
        this.teleport = new UIButtonBuilder()
            .width(70)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .position(-44 - 90 - 4 - 110 - 4, 0)
            .text("Teleport")
            .onClick(this::teleport)
            .build("button.playerclaims.teleport");
        final UIButton close = new UIButtonBuilder()
            .width(40)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("Close")
            .onClick(this::close)
            .build("button.playerclaims.close");

        this.form.add(this.limits, this.balance, nameHeading, this.list, this.empty, this.totalLabel, this.status, this.teleport, close);
        if (!admin) {
            this.form.add(valueHeading, taxHeading, owedHeading, this.totalValue, this.totalTax, this.totalOwed, this.paySelected, this.payAll);
        } else {
            // In place of the pay buttons
            this.teleport.setPosition(-44, 0);
        }
        // Tall enough for the status line, with the buttons below it
        BottomRow.fitHeight(this.form, this.status, close);
        addToScreen(this.form);

        this.update(this.data);
    }

    public void update(final ClientboundPlayerClaimsPacket message) {
        this.data = message;

        final StringBuilder text = new StringBuilder();
        for (final ClientboundPlayerClaimsPacket.Limit limit : message.limits) {
            if (text.length() > 0) {
                text.append(TextFormatting.GRAY).append("   ");
            }
            final boolean full = limit.limit > 0 && limit.count >= limit.limit;
            text.append(TextFormatting.WHITE).append(limit.type).append(" claims: ")
                .append(full ? TextFormatting.GOLD : TextFormatting.GREEN).append(limit.count)
                .append(TextFormatting.WHITE).append(limit.limit > 0 ? " of " + limit.limit : " (no limit)");
        }
        this.limits.setText(message.admin ? TextFormatting.WHITE + "Admin claims: " + TextFormatting.RED + message.claims.size() : text.toString());
        this.limits.setTooltip(message.admin ? "The server's admin claims, in every world" : "How many claims of each type you own, of how many you may own");
        this.balance.setText(message.economy && !message.admin ? TextFormatting.WHITE + "Balance: " + TextFormatting.GREEN + "$" + ClaimGui.MONEY.format(message.balance) : "");
        
        final ClientboundPlayerClaimsPacket.Entry selected = this.list.getSelectedItem();
        this.list.setItems(message.claims);
        this.list.setSelectedItem(message.claims.stream()
            .filter(claim -> selected != null && claim.id.equals(selected.id))
            .findFirst()
            .orElse(null));
        this.empty.setVisible(message.claims.isEmpty());

        double value = 0, tax = 0, owed = 0;
        long blocks = 0;
        for (final ClientboundPlayerClaimsPacket.Entry claim : message.claims) {
            value += claim.value;
            tax += claim.taxPerDay;
            owed += claim.taxOwed;
            blocks += claim.blocks;
        }
        final int count = message.claims.size();
        this.totalLabel.setText(TextFormatting.WHITE + "Totals" + TextFormatting.GRAY + " (" + count + (message.admin ? " admin" : "")
            + (count == 1 ? " claim, " : " claims, ")
            + ClaimGui.COUNT.format(blocks) + " blocks)");
        this.totalValue.setText(money(message.economy, value, TextFormatting.WHITE));
        this.totalTax.setText(money(message.economy, tax, TextFormatting.WHITE));
        this.totalOwed.setText(money(message.economy, owed, owed > 0 ? TextFormatting.RED : TextFormatting.GREEN));
        this.totalOwed.setTooltip(owed > 0 ? "Taxes your claims owe altogether" : "None of your claims owe taxes");

        if (!message.teleportPrompt.isEmpty()) {
            message.claims.stream().filter(claim -> claim.id.equals(message.teleportPrompt)).findFirst().ifPresent(this::offerTeleport);
        }

        this.status.setText(message.message.isEmpty() ? "" : (message.success ? TextFormatting.GREEN : TextFormatting.RED) + escape(message.message));
        this.updateButtons();
    }

    /**
     * Whether this window lists the server's admin claims rather than the player's own.
     */
    public boolean isAdmin() {
        return this.data.admin;
    }

    // A button that can't act is disabled, and its tooltip says why

    /**
     * A claim double-clicked: the server opens Claim Management when the player stands in it, or answers with an offer to teleport there.
     */
    private void open(final ClientboundPlayerClaimsPacket.Entry claim) {
        network.sendToServer(new ServerboundPlayerClaimsPacket(ServerboundPlayerClaimsPacket.OPEN_CLAIM, claim.id, this.data.admin));
    }

    private void offerTeleport(final ClientboundPlayerClaimsPacket.Entry claim) {
        this.list.setSelectedItem(claim);
        this.updateButtons();
        BasicMessageBox.showDialog(this, "Teleport", "You're not in " + escape(claim.name) + ". Teleport to it?", MessageBoxButtons.YES_NO,
            result -> {
                if (result == MessageBoxResult.YES) {
                    this.teleport();
                }
            });
    }

    private void teleport() {
        final String reason = this.cantTeleport();
        if (reason != null) {
            this.explain(reason);
            return;
        }
        network.sendToServer(new ServerboundPlayerClaimsPacket(ServerboundPlayerClaimsPacket.TELEPORT, this.list.getSelectedItem().id,
            this.data.admin));
        // How it went is said in chat, and the window would only be in the way of the teleport
        this.close();
    }

    private void paySelected() {
        final String reason = this.cantPaySelected();
        if (reason != null) {
            this.explain(reason);
            return;
        }
        network.sendToServer(new ServerboundPlayerClaimsPacket(ServerboundPlayerClaimsPacket.PAY, this.list.getSelectedItem().id));
    }

    private void payAll() {
        final String reason = this.cantPayAll();
        if (reason != null) {
            this.explain(reason);
            return;
        }
        network.sendToServer(new ServerboundPlayerClaimsPacket(ServerboundPlayerClaimsPacket.PAY_ALL, ""));
    }

    private void explain(final String reason) {
        this.status.setText(TextFormatting.RED + escape(reason));
    }

    @Nullable
    private String cantTeleport() {
        final ClientboundPlayerClaimsPacket.Entry claim = this.list.getSelectedItem();
        return claim == null ? "Select a claim to teleport to."
            : !claim.loaded && !this.data.canLoadWorlds ? "Its world isn't loaded, and only server administrators can load worlds." : null;
    }

    @Nullable
    private String cantPaySelected() {
        final ClientboundPlayerClaimsPacket.Entry claim = this.list.getSelectedItem();
        return !this.data.economy ? "There's no economy to pay with."
            : claim == null ? "Select a claim that owes taxes."
            : claim.taxOwed <= 0 ? "That claim owes no taxes."
            : !claim.loaded ? (this.data.canLoadWorlds ? "Its world isn't loaded: teleport there, which loads it, then pay."
            : "Its world isn't loaded, so its taxes can't be paid until it is.") : null;
    }

    @Nullable
    private String cantPayAll() {
        return !this.data.economy ? "There's no economy to pay with."
            : this.data.claims.stream().noneMatch(entry -> entry.taxOwed > 0) ? "None of your claims owe taxes."
            : this.data.claims.stream().noneMatch(entry -> entry.loaded && entry.taxOwed > 0)
            ? "The claims that owe taxes are in worlds that aren't loaded" + (this.data.canLoadWorlds
            ? ": teleport there, which loads them, then pay." : ", so they can't be paid until they are.") : null;
    }

    private void updateButtons() {
        final ClientboundPlayerClaimsPacket.Entry claim = this.list.getSelectedItem();
        final String teleportReason = this.cantTeleport();
        this.teleport.setEnabled(teleportReason == null);
        this.teleport.setTooltip(teleportReason != null ? teleportReason
            : (claim.loaded ? "" : "Loads " + claim.world + ", then: ")
            + (claim.hasSpawn ? "Teleports you to the claim's spawn point" : "Teleports you to a safe spot at the claim's centre, as it has no spawn point")
            + (claim.teleportCost > 0 ? ", for $" + ClaimGui.MONEY.format(claim.teleportCost)
            : claim.teleportCost == 0 ? ", for free" : ""));
        final String payReason = this.cantPaySelected();
        this.paySelected.setEnabled(payReason == null);
        this.paySelected.setText(payReason == null ? "Pay $" + ClaimGui.MONEY.format(claim.taxOwed) : "Pay selected");
        this.paySelected.setTooltip(payReason != null ? payReason : "Pays the taxes this claim owes");
        final String allReason = this.cantPayAll();
        this.payAll.setEnabled(allReason == null);
        this.payAll.setTooltip(allReason != null ? allReason : "Pays each claim's taxes in full, from the top of the list, while your money lasts"
            + (this.data.claims.stream().anyMatch(entry -> !entry.loaded && entry.taxOwed > 0)
            ? ". Claims in worlds that aren't loaded are skipped" : ""));
    }

    private static String money(final boolean economy, final double amount, final TextFormatting colour) {
        return economy ? colour + "$" + ClaimGui.MONEY.format(amount) : TextFormatting.GRAY + "-";
    }

    /**
     * The colour GriefDefender's claim outlines use for the type, as Almura draws them: gold for basic, green for town, red for admin.
     */
    private static TextFormatting typeColour(final String type) {
        switch (type) {
            case "Town":
                return TextFormatting.GREEN;
            case "Admin":
                return TextFormatting.RED;
            case "Basic":
                return TextFormatting.GOLD;
            default:
                return TextFormatting.WHITE;
        }
    }

    /**
     * Anchors a label of the window to the right, so whatever its text it ends under the column that ends at the given x in a row.
     */
    private static UILabel toRight(final UILabel label, final int edge, final int y) {
        // A row starts inside the list's border and padding
        label.setPosition(-(LIST_WIDTH - 3 - edge), y, Anchor.RIGHT | Anchor.TOP);
        return label;
    }

    /**
     * Places the label so it ends at the given x. Only for a label made with its text: its width isn't updated when the text changes.
     */
    private static UILabel right(final UILabel label, final int edge) {
        label.setPosition(edge - label.getWidth(), label.getY(), Anchor.LEFT | Anchor.TOP);
        return label;
    }

    /**
     * Label text is formatted before it is drawn, where a lone % is a placeholder: doubled, it shows as itself.
     */
    private static String escape(final String text) {
        return text.replace("%", "%%");
    }

    /**
     * Shortens the label's text, ending it with "...", until it's no wider than the given width.
     */
    private static UILabel fit(final String prefix, final String text, final int width, final int x, final int y) {
        UILabel label = ClaimRow.row(prefix + escape(text), x, y);
        String shorter = text;
        while (label.getWidth() > width && shorter.length() > 1) {
            shorter = shorter.substring(0, shorter.length() - 1);
            // Not leaving half a colour code at the end
            if (shorter.endsWith("\u00a7")) {
                shorter = shorter.substring(0, shorter.length() - 1);
            }
            label = ClaimRow.row(prefix + escape(shorter.trim()) + "...", x, y);
        }
        return label;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static final class ClaimRow extends BasicList.ItemComponent<ClientboundPlayerClaimsPacket.Entry> {

        ClaimRow(final MalisisGui gui, final BasicList<ClientboundPlayerClaimsPacket.Entry> parent,
            final ClientboundPlayerClaimsPacket.Entry item) {
            super(gui, parent, item);
        }

        @Override
        protected void construct(final MalisisGui gui) {
            super.construct(gui);
            this.setSize(0, ROW_HEIGHT);
            final PlayerClaimsScreen screen = (PlayerClaimsScreen) gui;
            this.setOnDoubleClickConsumer(screen::open);
            final boolean economy = screen.data.economy;
            final ClientboundPlayerClaimsPacket.Entry claim = this.item;

            final UILabel name = fit((claim.forSale ? TextFormatting.YELLOW : TextFormatting.WHITE).toString(), claim.name, NAME_WIDTH, 2, 1);
            if (claim.forSale) {
                name.setTooltip("For sale" + (economy ? " at $" + ClaimGui.MONEY.format(claim.salePrice) : ""));
            }

            final UILabel detail = fit(typeColour(claim.type).toString(), claim.type + TextFormatting.GRAY + " in " + TextFormatting.AQUA + claim.world
                + (claim.loaded ? "" : TextFormatting.GRAY + " (not loaded)") + TextFormatting.GRAY + " at " + claim.x + ", " + claim.y + ", "
                + claim.z + " (" + ClaimGui.COUNT.format(claim.blocks) + " blocks)", DETAIL_WIDTH, 2, 13);
            detail.setTooltip("The claim's type, its world, its centre (lowest corner's height) and its size in claim blocks"
                + (claim.loaded ? "" : screen.data.canLoadWorlds ? ". Its world isn't loaded: teleporting there loads it"
                : ". Its world isn't loaded"));

            if (screen.data.admin) {
                this.add(name, detail);
                return;
            }
            final UILabel value = right(row(claim.loaded ? money(economy, claim.value, TextFormatting.WHITE) : TextFormatting.GRAY + "-", 0, 1),
                VALUE_RIGHT);
            final UILabel tax = right(row(claim.loaded ? money(economy, claim.taxPerDay, TextFormatting.WHITE) : TextFormatting.GRAY + "-", 0, 1),
                TAX_RIGHT);
            if (!claim.loaded) {
                value.setTooltip("Known once its world is loaded");
                tax.setTooltip("Known once its world is loaded");
            }
            final UILabel owed = right(row(money(economy, claim.taxOwed, claim.taxOwed > 0 ? TextFormatting.RED : TextFormatting.GREEN), 0, 1),
                OWED_RIGHT);
            this.add(name, detail, value, tax, owed);

            if (claim.taxOwed > 0 && !claim.taxDue.isEmpty()) {
                final UILabel due = right(row(TextFormatting.RED + "due " + claim.taxDue, 0, 13), OWED_RIGHT);
                due.setTooltip("When these taxes fell due");
                this.add(due);
            }
        }

        static UILabel row(final String text, final int x, final int y) {
            final UILabel label = new UILabel(text);
            label.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).build());
            label.setPosition(x, y, Anchor.LEFT | Anchor.TOP);
            return label;
        }
    }
}
