/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.client;

import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.ClientboundPlayerClaims;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.Entry;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.Limit;
import com.almuradev.almura.feature.claim.network.PlayerClaimsMessages.ServerboundPlayerClaims;
import com.almuradev.almura.feature.menu.InGameScreens;
import net.minecraft.client.Minecraft;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.attribute.item.Activatable;
import org.inspirenxe.strata.api.control.attribute.item.Selection;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.collection.ListView;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.window.MessageBox;
import org.inspirenxe.strata.api.control.window.Window;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.layout.HorizontalAlignment;
import org.inspirenxe.strata.api.layout.VerticalAlignment;
import org.inspirenxe.strata.api.screen.Screen;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.api.text.TextOverflow;
import org.inspirenxe.strata.api.theme.Border;
import org.inspirenxe.strata.api.theme.Paint;
import org.jspecify.annotations.Nullable;

import java.text.DecimalFormat;
import java.util.Optional;

/**
 * The claims the player owns, as 3.5's {@code PlayerClaimsScreen}: where each is, its size, what its blocks are worth, its taxes per day
 * and any taxes it owes, which can be paid here, one claim or all of them. Above the list, how many claims of each type the player has of
 * how many they may have; below it, the totals. The same window lists the server's admin claims for administrators (Admin Claims), without
 * limits, money or taxes, as admin claims have none.
 */
final class PlayerClaimsScreen implements Screen {

    // 3.5's size: the window, and its content inside the window's frame
    private static final float WIDTH = 470f, FRAME_WIDTH = 6f, FRAME_HEIGHT = 28f, CONTENT_WIDTH = WIDTH - FRAME_WIDTH;
    private static final float LIST_Y = 28f, LIST_HEIGHT = 125f, ROW_HEIGHT = 27f, HEADING_Y = 15f, BUTTON_HEIGHT = 16f;
    private static final float TOTALS_Y = LIST_Y + LIST_HEIGHT + 4f, STATUS_Y = TOTALS_Y + 14f;
    // The buttons sit as far below the status line as below them (2, plus the frame's 3)
    private static final float CONTENT_HEIGHT = STATUS_Y + 10f + 5f + BUTTON_HEIGHT + 2f;
    // Where the right-aligned columns end, and how wide the claim's name and its details may be, from the left of a row
    private static final float VALUE_RIGHT = 286f, TAX_RIGHT = 364f, OWED_RIGHT = 440f, NAME_WIDTH = 205f, DETAIL_WIDTH = 360f;
    private static final float COLUMN_WIDTH = 76f;
    // A row starts inside the list's border and padding
    private static final float ROW_X = 3f;
    private static final int WHITE = 0xFFFFFFFF, GRAY = 0xFFAAAAAA, GOLD = 0xFFFFAA00, GREEN = 0xFF55FF55, RED = 0xFFFF5555,
        YELLOW = 0xFFFFFF55, AQUA = 0xFF55FFFF;
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);
    private static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    private static final DecimalFormat COUNT = new DecimalFormat("###,###,###");

    private ClientboundPlayerClaims data;
    private @Nullable ComponentFactory factory;
    private @Nullable ListView<Entry> list;
    private @Nullable Label limits, balance, empty, totalLabel, totalValue, totalTax, totalOwed, status;
    private @Nullable Button teleport, paySelected, payAll;
    // Selecting from code, not the player
    private boolean selecting;

    PlayerClaimsScreen(final ClientboundPlayerClaims data) {
        this.data = data;
    }

    /**
     * Whether this window lists the server's admin claims rather than the player's own.
     */
    boolean isAdmin() {
        return this.data.admin();
    }

    @Override
    public Text title() {
        return Text.of(this.data.admin() ? "Admin Claims" : "Player Claims");
    }

    @Override
    public Component<?> build(final ComponentFactory factory) {
        this.factory = factory;
        final boolean admin = this.data.admin();

        this.limits = factory.label("");
        this.balance = factory.label("");

        final ListView<Entry> list = factory.<Entry>listView(claim -> this.row(factory, claim));
        list.setRowHeight(ROW_HEIGHT);
        list.onEvent(Selection.SELECTED, event -> {
            if (!this.selecting) {
                this.updateButtons();
            }
        });
        // A double click: Claim Management when the player stands in the claim, otherwise an offer to teleport there
        list.onEvent(Activatable.ACTIVATED, event -> list.selected().ifPresent(this::open));
        this.list = list;

        this.empty = factory.label(Text.of(admin ? "There are no admin claims." : "You don't own any claims.").color(GRAY));
        this.empty.setHitTestVisible(false);

        this.totalLabel = factory.label("");
        this.totalValue = column(factory, "");
        this.totalTax = column(factory, "");
        this.totalOwed = column(factory, "");
        this.status = factory.label("").setOverflow(TextOverflow.ELLIPSIS).setWidth(CONTENT_WIDTH - 4f);

        this.payAll = button(factory, "Pay all taxes", 90f, this::payAll);
        this.paySelected = button(factory, "Pay selected", 110f, this::paySelected);
        this.teleport = button(factory, "Teleport", 70f, this::teleport);
        final Button close = button(factory, "Close", 40f, () -> Minecraft.getInstance().gui.screen().onClose());

        final AnchorPanel content = factory.anchorPanel()
            .add(this.limits.setAnchor(Anchor.TOP_LEFT))
            .add(this.balance.setAnchor(Anchor.TOP_RIGHT).setMargin(0f, 0f, 2f, 0f))
            .add(factory.label(Text.of("Claim").color(GRAY)).setAnchor(Anchor.TOP_LEFT).setMargin(ROW_X + 2f, HEADING_Y, 0f, 0f))
            .add(factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(2f)
                .add(list.setAnchor(Anchor.FILL))
                .setAnchor(Anchor.TOP_LEFT).setMargin(0f, LIST_Y, 0f, 0f).setSize(CONTENT_WIDTH, LIST_HEIGHT))
            .add(this.empty.setAnchor(Anchor.TOP_CENTER).setMargin(0f, LIST_Y + LIST_HEIGHT / 2f - 4f, 0f, 0f))
            .add(this.totalLabel.setAnchor(Anchor.TOP_LEFT).setMargin(ROW_X + 2f, TOTALS_Y, 0f, 0f))
            .add(this.status.setAnchor(Anchor.TOP_LEFT).setMargin(ROW_X + 2f, STATUS_Y, 0f, 0f))
            .add(close.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 0f, 2f));
        if (admin) {
            // In place of the pay buttons
            content.add(this.teleport.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 44f, 2f));
        } else {
            content.add(heading(factory, "Est. value", "What the claim's blocks cost at your price per block", VALUE_RIGHT))
                .add(heading(factory, "Taxes/day", "The claim's blocks times your tax rate", TAX_RIGHT))
                .add(heading(factory, "Owed", "Taxes the claim owes that weren't paid when they fell due", OWED_RIGHT))
                .add(atColumn(this.totalValue, VALUE_RIGHT, TOTALS_Y))
                .add(atColumn(this.totalTax, TAX_RIGHT, TOTALS_Y))
                .add(atColumn(this.totalOwed, OWED_RIGHT, TOTALS_Y))
                .add(this.payAll.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 44f, 2f))
                .add(this.paySelected.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 44f + 90f + 4f, 2f))
                .add(this.teleport.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 44f + 90f + 4f + 110f + 4f, 2f));
        }

        final Minecraft minecraft = Minecraft.getInstance();
        // Keep the height even: a window centred on a half pixel draws its text half a pixel up
        final float height = even(Math.min(CONTENT_HEIGHT + FRAME_HEIGHT, minecraft.getWindow().getGuiScaledHeight() - 10f));
        final Window window = factory.window(this.title())
            .setMovable(true)
            .setResizable(false)
            .setCollapsible(false)
            .setMaximizable(false)
            .add(content.setAnchor(Anchor.FILL))
            .setSize(Math.min(WIDTH, minecraft.getWindow().getGuiScaledWidth() - 10f), height)
            .setAnchor(Anchor.CENTER);
        // Its x closes the window, as Close does
        InGameScreens.closesScreen(window);
        this.update(this.data);
        return factory.anchorPanel().add(window).setAnchor(Anchor.FILL);
    }

    // ---- From the server

    void update(final ClientboundPlayerClaims message) {
        this.data = message;
        if (this.list == null || this.limits == null || this.balance == null || this.empty == null || this.totalLabel == null
            || this.totalValue == null || this.totalTax == null || this.totalOwed == null || this.status == null) {
            return;
        }

        if (message.admin()) {
            this.limits.setText(Text.of("Admin claims: ").color(WHITE).append(Text.of(Integer.toString(message.claims().size())).color(RED)));
            this.limits.setTooltip(Text.of("The server's admin claims, in every world"));
        } else {
            Text text = Text.of("");
            boolean first = true;
            for (final Limit limit : message.limits()) {
                if (!first) {
                    text = text.append(Text.of("   "));
                }
                first = false;
                final boolean full = limit.limit() > 0 && limit.count() >= limit.limit();
                text = text.append(Text.of(limit.type() + " claims: ").color(WHITE))
                    .append(Text.of(Integer.toString(limit.count())).color(full ? GOLD : GREEN))
                    .append(Text.of(limit.limit() > 0 ? " of " + limit.limit() : " (no limit)").color(WHITE));
            }
            this.limits.setText(text);
            this.limits.setTooltip(Text.of("How many claims of each type you own, of how many you may own"));
        }
        this.balance.setText(message.economy() && !message.admin()
            ? Text.of("Balance: ").color(WHITE).append(Text.of("$" + MONEY.format(message.balance())).color(GREEN)) : Text.of(""));

        final String selected = this.list.selected().map(Entry::id).orElse(null);
        this.selecting = true;
        try {
            this.list.setItems(message.claims());
            this.list.refresh();
            message.claims().stream().filter(claim -> claim.id().equals(selected)).findFirst().ifPresent(this.list::selectItem);
        } finally {
            this.selecting = false;
        }
        this.empty.setVisible(message.claims().isEmpty());

        double value = 0, tax = 0, owed = 0;
        long blocks = 0;
        for (final Entry claim : message.claims()) {
            value += claim.value();
            tax += claim.taxPerDay();
            owed += claim.taxOwed();
            blocks += claim.blocks();
        }
        final int count = message.claims().size();
        this.totalLabel.setText(Text.of("Totals").color(WHITE).append(Text.of(" (" + count + (message.admin() ? " admin" : "")
            + (count == 1 ? " claim, " : " claims, ") + COUNT.format(blocks) + " blocks)").color(GRAY)));
        this.totalValue.setText(money(message.economy(), value, WHITE));
        this.totalTax.setText(money(message.economy(), tax, WHITE));
        this.totalOwed.setText(money(message.economy(), owed, owed > 0 ? RED : GREEN));
        this.totalOwed.setTooltip(Text.of(owed > 0 ? "Taxes your claims owe altogether" : "None of your claims owe taxes"));

        this.status.setText(message.message().isEmpty() ? Text.of("") : Text.of(message.message()).color(message.success() ? GREEN : RED));
        this.updateButtons();

        if (!message.teleportPrompt().isEmpty()) {
            message.claims().stream().filter(claim -> claim.id().equals(message.teleportPrompt())).findFirst().ifPresent(this::offerTeleport);
        }
    }

    // ---- Actions

    /**
     * A claim double-clicked: the server opens Claim Management when the player stands in it, or answers with an offer to teleport there.
     */
    private void open(final Entry claim) {
        ClientPlayerClaims.send(ServerboundPlayerClaims.OPEN_CLAIM, claim.id(), this.data.admin());
    }

    private void offerTeleport(final Entry claim) {
        if (this.factory == null || this.list == null) {
            return;
        }
        this.selecting = true;
        try {
            this.list.selectItem(claim);
        } finally {
            this.selecting = false;
        }
        this.updateButtons();
        this.factory.overlays().dialog(this.factory.messageBox(Text.of("Teleport"), Text.of("You're not in " + claim.name() + ". Teleport to it?"),
            MessageBox.Buttons.YES_NO).onEvent(MessageBox.ANSWERED, event -> {
                if (event.value().equals(MessageBox.Result.YES)) {
                    this.teleport();
                }
            }));
    }

    private void teleport() {
        final String reason = this.cantTeleport();
        final Entry claim = this.selected().orElse(null);
        if (reason != null || claim == null) {
            this.explain(reason);
            return;
        }
        ClientPlayerClaims.send(ServerboundPlayerClaims.TELEPORT, claim.id(), this.data.admin());
        // How it went is said in chat, and the window would only be in the way of the teleport
        Minecraft.getInstance().gui.setScreen(null);
    }

    private void paySelected() {
        final String reason = this.cantPaySelected();
        final Entry claim = this.selected().orElse(null);
        if (reason != null || claim == null) {
            this.explain(reason);
            return;
        }
        ClientPlayerClaims.send(ServerboundPlayerClaims.PAY, claim.id(), false);
    }

    private void payAll() {
        final String reason = this.cantPayAll();
        if (reason != null) {
            this.explain(reason);
            return;
        }
        ClientPlayerClaims.send(ServerboundPlayerClaims.PAY_ALL, "", false);
    }

    private void explain(final @Nullable String reason) {
        if (this.status != null && reason != null) {
            this.status.setText(Text.of(reason).color(RED));
        }
    }

    // ---- Buttons: one that can't act is disabled, and its tooltip says why

    private Optional<Entry> selected() {
        return this.list == null ? Optional.empty() : this.list.selected();
    }

    private @Nullable String cantTeleport() {
        final Entry claim = this.selected().orElse(null);
        // Only GriefDefender administrators load worlds; the server refuses anyone else
        return claim == null ? "Select a claim to teleport to."
            : !claim.loaded() && !this.data.administrator() ? "Its world isn't loaded." : null;
    }

    private @Nullable String cantPaySelected() {
        final Entry claim = this.selected().orElse(null);
        return !this.data.economy() ? "There's no economy to pay with."
            : claim == null ? "Select a claim that owes taxes."
            : claim.taxOwed() <= 0 ? "That claim owes no taxes."
            : !claim.loaded() ? "Its world isn't loaded; taxes can be paid once it is." : null;
    }

    private @Nullable String cantPayAll() {
        return !this.data.economy() ? "There's no economy to pay with."
            : this.data.claims().stream().noneMatch(entry -> entry.taxOwed() > 0) ? "None of your claims owe taxes."
            : this.data.claims().stream().noneMatch(entry -> entry.loaded() && entry.taxOwed() > 0)
            ? "The claims that owe taxes are in worlds that aren't loaded: teleport there, which loads them, then pay." : null;
    }

    private void updateButtons() {
        if (this.teleport == null || this.paySelected == null || this.payAll == null) {
            return;
        }
        final Entry claim = this.selected().orElse(null);
        final String teleportReason = this.cantTeleport();
        this.teleport.setEnabled(teleportReason == null);
        this.teleport.setTooltip(Text.of(teleportReason != null || claim == null ? teleportReason
            : (claim.loaded() ? "" : "Loads " + claim.world() + ", then: ")
            + (claim.hasSpawn() ? "Teleports you to the claim's spawn point"
            : "Teleports you to a safe spot at the claim's centre, as it has no spawn point")
            + (claim.teleportCost() > 0 ? ", for $" + MONEY.format(claim.teleportCost()) : claim.teleportCost() == 0 ? ", for free" : "")));
        final String payReason = this.cantPaySelected();
        this.paySelected.setEnabled(payReason == null);
        this.paySelected.setText(Text.of(payReason == null && claim != null ? "Pay $" + MONEY.format(claim.taxOwed()) : "Pay selected"));
        this.paySelected.setTooltip(Text.of(payReason != null ? payReason : "Pays the taxes this claim owes"));
        final String allReason = this.cantPayAll();
        this.payAll.setEnabled(allReason == null);
        this.payAll.setTooltip(Text.of(allReason != null ? allReason
            : "Pays each claim's taxes in full, from the top of the list, while your money lasts"
            + (this.data.claims().stream().anyMatch(entry -> !entry.loaded() && entry.taxOwed() > 0)
            ? ". Claims in worlds that aren't loaded are skipped" : "")));
    }

    // ---- Rows

    /**
     * A claim: its name (yellow when for sale), and under it its type in its outline's colour, its world, its centre and its size; for the
     * player's claims, what its blocks are worth, its taxes per day and what it owes at the right, with when that fell due under it.
     */
    private Component<?> row(final ComponentFactory factory, final Entry claim) {
        final boolean economy = this.data.economy();
        final Label name = factory.label(Text.of(claim.name()).color(claim.forSale() ? YELLOW : WHITE)).setOverflow(TextOverflow.ELLIPSIS)
            .setWidth(NAME_WIDTH);
        if (claim.forSale()) {
            name.setTooltip(Text.of("For sale" + (economy ? " at $" + MONEY.format(claim.salePrice()) : "")));
        }
        final Label detail = factory.label(Text.of(claim.type()).color(typeColour(claim.type()))
                .append(Text.of(" in ").color(GRAY))
                .append(Text.of(claim.world()).color(AQUA))
                .append(Text.of((claim.loaded() ? "" : " (not loaded)") + " at " + claim.x() + ", " + claim.y() + ", " + claim.z() + " ("
                    + COUNT.format(claim.blocks()) + " blocks)").color(GRAY)))
            .setOverflow(TextOverflow.ELLIPSIS).setWidth(DETAIL_WIDTH);
        detail.setTooltip(Text.of("The claim's type, its world, its centre (lowest corner's height) and its size in claim blocks"
            + (claim.loaded() ? "" : ". Its world isn't loaded: teleporting there loads it")));

        final AnchorPanel row = factory.anchorPanel()
            .add(name.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 2f, 0f, 0f))
            .add(detail.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 14f, 0f, 0f));
        if (!this.data.admin()) {
            final Label value = column(factory, claim.loaded() ? money(economy, claim.value(), WHITE) : Text.of("-").color(GRAY));
            final Label tax = column(factory, claim.loaded() ? money(economy, claim.taxPerDay(), WHITE) : Text.of("-").color(GRAY));
            if (!claim.loaded()) {
                value.setTooltip(Text.of("Known once its world is loaded"));
                tax.setTooltip(Text.of("Known once its world is loaded"));
            }
            final Label owed = column(factory, money(economy, claim.taxOwed(), claim.taxOwed() > 0 ? RED : GREEN));
            row.add(inRow(value, VALUE_RIGHT, 2f)).add(inRow(tax, TAX_RIGHT, 2f)).add(inRow(owed, OWED_RIGHT, 2f));
            if (claim.taxOwed() > 0 && !claim.taxDue().isEmpty()) {
                final Label due = column(factory, Text.of("due " + claim.taxDue()).color(RED));
                due.setTooltip(Text.of("When these taxes fell due"));
                row.add(inRow(due, OWED_RIGHT, 14f));
            }
        }
        return row.setAnchor(Anchor.FILL).setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.STRETCH);
    }

    // ---- Helpers

    private static Text money(final boolean economy, final double amount, final int colour) {
        return economy ? Text.of("$" + MONEY.format(amount)).color(colour) : Text.of("-").color(GRAY);
    }

    /**
     * The colour Almura draws the type's claim outlines in: gold for basic, green for town, red for admin.
     */
    private static int typeColour(final String type) {
        return switch (type) {
            case "Town" -> GREEN;
            case "Admin" -> RED;
            case "Basic" -> GOLD;
            default -> WHITE;
        };
    }

    /**
     * A label for a right-aligned column: as wide as the column, its text at its right.
     */
    private static Label column(final ComponentFactory factory, final String text) {
        return column(factory, Text.of(text));
    }

    private static Label column(final ComponentFactory factory, final Text text) {
        return factory.label(text).setWidth(COLUMN_WIDTH).setTextAlignment(HorizontalAlignment.RIGHT);
    }

    /**
     * Places a column's label in a row so it ends at the given x.
     */
    private static Label inRow(final Label label, final float right, final float y) {
        label.setAnchor(Anchor.TOP_LEFT).setMargin(right - COLUMN_WIDTH, y, 0f, 0f);
        return label;
    }

    /**
     * Places a column's label in the window so it ends under the column that ends at the given x in a row.
     */
    private static Label atColumn(final Label label, final float right, final float y) {
        label.setAnchor(Anchor.TOP_LEFT).setMargin(ROW_X + right - COLUMN_WIDTH, y, 0f, 0f);
        return label;
    }

    private static Label heading(final ComponentFactory factory, final String text, final String tooltip, final float right) {
        final Label label = column(factory, Text.of(text).color(GRAY));
        label.setTooltip(Text.of(tooltip));
        return atColumn(label, right, HEADING_Y);
    }

    private static Button button(final ComponentFactory factory, final String text, final float width, final Runnable press) {
        return factory.button(Text.of(text)).setSize(width, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> press.run());
    }

    private static float even(final float value) {
        final int rounded = (int) value;
        return rounded % 2 == 0 ? rounded : rounded - 1;
    }
}
