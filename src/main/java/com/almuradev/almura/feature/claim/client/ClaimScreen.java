/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.client;

import com.almuradev.almura.feature.claim.ClaimFlag;
import com.almuradev.almura.feature.claim.network.ClaimMessages;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAction;
import com.almuradev.almura.feature.menu.AlmuraScreens;
import com.almuradev.almura.feature.menu.InGameScreens;
import com.almuradev.almura.feature.notification.PopupNotification;
import com.almuradev.almura.feature.notification.client.ClientNotifications;
import net.minecraft.client.Minecraft;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.attribute.item.Selection;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.button.CheckBox;
import org.inspirenxe.strata.api.control.button.CheckState;
import org.inspirenxe.strata.api.control.collection.ComboBox;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.field.TextBox;
import org.inspirenxe.strata.api.control.pane.TabBar;
import org.inspirenxe.strata.api.control.window.MessageBox;
import org.inspirenxe.strata.api.control.window.Window;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.layout.HorizontalAlignment;
import org.inspirenxe.strata.api.layout.Orientation;
import org.inspirenxe.strata.api.layout.StackPanel;
import org.inspirenxe.strata.api.layout.VerticalAlignment;
import org.inspirenxe.strata.api.screen.Screen;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.api.theme.Border;
import org.inspirenxe.strata.api.theme.Paint;
import org.jspecify.annotations.Nullable;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The Claim Manager, as 3.5's {@code ClaimManageScreen}: the claim the player stands in (its name, greeting and farewell, which its owner
 * or an administrator can change), its economy, its Flags and the claim's functions (outline, abandon, sale, spawn). In the wilderness it
 * says so, can hide an outline, and opens the Claim Builder.
 */
final class ClaimScreen implements Screen {

    // The tab bar, and the space under it
    private static final float TAB_HEIGHT = 18f, TAB_GAP = 4f;
    private static final float WIDTH = 550f, HEIGHT = 266f + TAB_HEIGHT + TAB_GAP, WILDERNESS_WIDTH = 300f, WILDERNESS_HEIGHT = 125f, MARGIN = 10f;
    private static final float BUTTON_HEIGHT = 16f, FIELD_X = 56f, ROW = 15f, ECON_WIDTH = 252f, ECON_HEIGHT = 125f;
    // Where the Flags tab's second column starts
    private static final float FLAGS_COLUMN = 200f;
    private static final float FLAGS_WIDTH = 170f, FUNCTIONS_WIDTH = 110f, SIDE_HEIGHT = 6 * ROW + 6f + ECON_HEIGHT, FUNCTION_BUTTON_WIDTH = 100f;
    // The space between the panels and around the bottom row
    private static final float GAP = 6f, BOTTOM = 2f;
    private static final int WHITE = 0xFFFFFFFF, GREEN = 0xFF55FF55, GREY = 0xFFAAAAAA;
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);
    private static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    // How long a Flags checkbox the player clicked keeps their choice over older values from the server
    private static final long PENDING_MILLIS = 3000;

    private static final int OVERVIEW = 0, FLAGS = 1, RESIZE = 2, TRUST = 3;

    private final boolean owner, admin;
    private final ResizeTab resizeTab;
    private final TrustTab trustTab = new TrustTab();
    private int tab = OVERVIEW;
    private @Nullable TabBar tabs;
    private @Nullable AnchorPanel flagsPanel, resizePanel, trustPanel;
    private final Map<ClaimFlag, CheckBox> flagBoxes = new EnumMap<>(ClaimFlag.class);
    private final Map<String, Long> pendingFlags = new HashMap<>();
    // Set while the window shows the server's values, so the checkboxes it changes aren't sent back
    private boolean updating;
    private boolean built;

    private @Nullable Window window;
    private @Nullable AnchorPanel claimPanel;
    private @Nullable Label wilderness, forSaleLabel, untaxed;
    // The tax rows' labels, hidden with their fields for claims that aren't taxed
    private final java.util.List<Label> taxLabels = new java.util.ArrayList<>();
    private @Nullable TextBox name, ownerName, greeting, farewell, created, type, size, value, taxRate, taxes, taxBalance, salePrice;
    private @Nullable CheckBox denyMessages, killMonsters;
    private @Nullable Button visuals, hideVisuals, stake, forSale, save;
    // Administrators only: the claim's type, which they can change
    private @Nullable ComboBox<String> typeCycle;
    private static final List<String> TYPES = List.of("basic", "town", "admin");

    ClaimScreen(final boolean owner, final boolean trusted, final boolean admin) {
        this.owner = owner;
        this.admin = admin;
        this.resizeTab = new ResizeTab(owner || admin);
    }

    @Override
    public Text title() {
        return Text.of("Claim Manager");
    }

    private boolean canChange() {
        return this.owner || this.admin;
    }

    @Override
    public Component<?> build(final ComponentFactory factory) {
        final boolean canChange = this.canChange();
        // The details' fields end where the Economy Functions box does
        final float detailWidth = ECON_WIDTH - FIELD_X;
        this.name = field(factory, detailWidth, canChange, 64);
        this.ownerName = field(factory, detailWidth, false, 64);
        this.greeting = field(factory, detailWidth, canChange, 256);
        this.farewell = field(factory, detailWidth, canChange, 256);
        this.created = field(factory, detailWidth, false, 64);
        this.type = field(factory, detailWidth, false, 64);

        final AnchorPanel details = factory.anchorPanel();
        final String[] labels = {"Name:", "Owner:", "Greeting:", "Farewell:", "Created:", "Type:"};
        final TextBox[] fields = {this.name, this.ownerName, this.greeting, this.farewell, this.created, this.type};
        for (int i = 0; i < labels.length; i++) {
            details.add(label(factory, labels[i]).setAnchor(Anchor.TOP_LEFT).setMargin(4f, 4f + i * ROW, 0f, 0f));
            details.add(fields[i].setAnchor(Anchor.TOP_LEFT).setMargin(FIELD_X, 2f + i * ROW, 0f, 0f));
        }

        // Economy
        this.size = field(factory, 95f, false, 32);
        this.size.setTooltip(Text.of("Total blocks included in claim"));
        this.value = field(factory, 95f, false, 32);
        this.taxRate = field(factory, 95f, false, 32);
        this.taxRate.setTooltip(Text.of("Tax Rate per block"));
        this.taxes = field(factory, 95f, false, 32);
        this.taxBalance = field(factory, 95f, false, 32);
        this.salePrice = field(factory, 95f, canChange, 16);
        this.salePrice.setTooltip(Text.of("Sale Price of this Claim"));
        final AnchorPanel economy = pane(factory)
            .add(label(factory, "Economy Functions").setAnchor(Anchor.TOP_CENTER).setMargin(0f, 1f, 0f, 0f))
            .add(factory.separator().setAnchor(Anchor.TOP_LEFT).setMargin(4f, 13f, 4f, 0f).setAlignment(HorizontalAlignment.STRETCH,
                VerticalAlignment.TOP));
        final String[] economyLabels = {"Claim Size: (Blocks)", "Estimated Value:", "Tax Rate per Block:", "Estimated Taxes:",
            "Claim Tax Balance:", "For Sale Price:"};
        final TextBox[] economyFields = {this.size, this.value, this.taxRate, this.taxes, this.taxBalance, this.salePrice};
        for (int i = 0; i < economyLabels.length; i++) {
            // The sale price a little apart, as 3.5's
            final float y = 19f + i * ROW + (i == economyLabels.length - 1 ? 5f : 0f);
            final Label economyLabel = label(factory, economyLabels[i]);
            economy.add(economyLabel.setAnchor(Anchor.TOP_LEFT).setMargin(8f, y + 2f, 0f, 0f));
            economy.add(economyFields[i].setAnchor(Anchor.TOP_LEFT).setMargin(118f, y, 0f, 0f));
            if (economyFields[i] == this.taxRate || economyFields[i] == this.taxes || economyFields[i] == this.taxBalance) {
                this.taxLabels.add(economyLabel);
            }
        }
        // In place of the tax rows for admin claims and subdivisions: GriefDefender doesn't tax them
        this.untaxed = factory.label(Text.of("").color(GREY));
        this.untaxed.setVisible(false);
        economy.add(this.untaxed.setAnchor(Anchor.TOP_LEFT).setMargin(8f, 19f + 2 * ROW + 2f, 0f, 0f));

        // Flags
        final AnchorPanel flags = pane(factory)
            .add(label(factory, "Flags").setAnchor(Anchor.TOP_CENTER).setMargin(0f, 1f, 0f, 0f))
            .add(factory.separator().setAnchor(Anchor.TOP_LEFT).setMargin(4f, 13f, 4f, 0f).setAlignment(HorizontalAlignment.STRETCH,
                VerticalAlignment.TOP));
        float flagY = 19f, flagX = 4f;
        for (final ClaimFlag flag : ClaimFlag.values()) {
            // The original five in the first column; Visitors and Environment, under headings, in the second
            if (flag == ClaimFlag.FIRST_VISITOR || flag == ClaimFlag.FIRST_ENVIRONMENT) {
                flagX = FLAGS_COLUMN;
                flagY = flag == ClaimFlag.FIRST_VISITOR ? 19f : flagY + 6f;
                flags.add(factory.label(Text.of(flag == ClaimFlag.FIRST_VISITOR ? "Visitors" : "Environment").color(GREEN))
                    .setAnchor(Anchor.TOP_LEFT).setMargin(flagX, flagY + 1f, 0f, 0f));
                flagY += 13f;
            }
            final CheckBox box = checkBox(factory, flag.label);
            box.setTooltip(Text.of(flag.tooltip));
            box.onEvent(CheckBox.CHANGED, event -> this.sendFlag(flag.name(), event.value() == CheckState.CHECKED));
            this.flagBoxes.put(flag, box);
            flags.add(box.setAnchor(Anchor.TOP_LEFT).setMargin(flagX, flagY, 0f, 0f));
            flagY += 14f;
            if (flag == ClaimFlag.PREVENT_MONSTERS) {
                // A sub-option of Prevent Monsters, indented under it and only usable while it's on
                this.killMonsters = checkBox(factory, "Kill monsters in claim");
                this.killMonsters.setTooltip(Text.of("Removes monsters that wander into this claim"));
                this.killMonsters.onEvent(CheckBox.CHANGED, event -> this.sendFlag(ClaimFlag.KILL_MONSTERS,
                    event.value() == CheckState.CHECKED));
                flags.add(this.killMonsters.setAnchor(Anchor.TOP_LEFT).setMargin(16f, flagY, 0f, 0f));
                flagY += 14f;
            }
        }

        // Claim functions
        this.visuals = button(factory, "Toggle Visuals", FUNCTION_BUTTON_WIDTH, this::toggleVisuals);
        final Button abandon = button(factory, "Abandon Claim", FUNCTION_BUTTON_WIDTH, () -> this.abandon(factory)).setEnabled(canChange);
        this.forSale = button(factory, "List For Sale", FUNCTION_BUTTON_WIDTH, () -> this.toggleForSale(factory)).setEnabled(canChange);
        final Button spawn = button(factory, "Set Spawn", FUNCTION_BUTTON_WIDTH,
            () -> ClientClaims.send(ServerboundAction.of(ServerboundAction.SET_SPAWN, true))).setEnabled(canChange);
        this.forSaleLabel = factory.label(Text.of("Claim For Sale").color(GREEN)).setTextScale(1.2f);
        final AnchorPanel functions = pane(factory)
            .add(label(factory, "Claim Functions").setAnchor(Anchor.TOP_CENTER).setMargin(0f, 1f, 0f, 0f))
            .add(factory.separator().setAnchor(Anchor.TOP_LEFT).setMargin(4f, 13f, 4f, 0f).setAlignment(HorizontalAlignment.STRETCH,
                VerticalAlignment.TOP))
            .add(this.visuals.setAnchor(Anchor.TOP_CENTER).setMargin(0f, 19f, 0f, 0f))
            .add(abandon.setAnchor(Anchor.TOP_CENTER).setMargin(0f, 39f, 0f, 0f))
            .add(this.forSale.setAnchor(Anchor.TOP_CENTER).setMargin(0f, 59f, 0f, 0f))
            .add(spawn.setAnchor(Anchor.TOP_CENTER).setMargin(0f, 79f, 0f, 0f))
            .add(this.typeCycle(factory).setAnchor(Anchor.TOP_CENTER).setMargin(0f, 101f, 0f, 0f))
            .add(this.forSaleLabel.setAnchor(Anchor.BOTTOM_CENTER).setMargin(0f, 0f, 0f, 2f));

        this.denyMessages = checkBox(factory, "Show Permission Denied Messages");
        this.denyMessages.setEnabled(canChange);
        this.denyMessages.onEvent(CheckBox.CHANGED, event -> {
            if (!this.updating) {
                ClientClaims.send(ServerboundAction.of(ServerboundAction.DENY_MESSAGES, event.value() == CheckState.CHECKED));
            }
        });

        this.claimPanel = factory.anchorPanel()
            .add(details.setAnchor(Anchor.TOP_LEFT).setSize(ECON_WIDTH, 6 * ROW + 6f))
            .add(economy.setAnchor(Anchor.TOP_LEFT).setMargin(0f, 6 * ROW + 6f, 0f, 0f).setSize(ECON_WIDTH, ECON_HEIGHT))
            // Claim Functions from the top of the details to the bottom of the Economy Functions box, out to the window's edge (where the
            // Flags box was before it got its own tab)
            .add(functions.setAnchor(Anchor.TOP_LEFT).setMargin(ECON_WIDTH + GAP, 0f, 0f, 0f)
                .setSize(FLAGS_WIDTH + GAP + FUNCTIONS_WIDTH, SIDE_HEIGHT));
        this.flagsPanel = flags;

        this.wilderness = factory.label(Text.of("Wilderness").color(GREEN)).setTextScale(2.5f);
        this.hideVisuals = button(factory, "Hide Visuals", 80f, () -> ClientClaims.send(ServerboundAction.of(ServerboundAction.VISUALS, false)));
        this.stake = button(factory, "Stake a Claim", 80f, () -> ClientClaims.send(ServerboundAction.of(ServerboundAction.BUILDER, true)));
        this.stake.setTooltip(Text.of("Shape and buy a new claim here"));
        this.save = button(factory, "Save", 40f, this::save).setEnabled(canChange);
        final Button close = button(factory, "Close", 40f, this::close);

        this.tabs = factory.tabBar();
        this.tabs.addTab("Overview").addTab("Flags").addTab("Resize").addTab("Trust");
        this.tabs.select(OVERVIEW);
        this.tabs.onEvent(Selection.SELECTED, event -> this.showTab(this.tabs.selectedIndex()));
        this.resizePanel = this.resizeTab.build(factory);
        this.trustPanel = this.trustTab.build(factory);
        final float pagesTop = TAB_HEIGHT + TAB_GAP;

        final AnchorPanel content = factory.anchorPanel()
            .add(this.tabs.setAnchor(Anchor.TOP_LEFT).setSize(WIDTH - 6f, TAB_HEIGHT))
            // The window's height leaves the panels as far above the bottom row as it is from the window's edge. Keep it even: a window
            // centred on a half pixel draws its text fields' text half a pixel up and clips it
            .add(this.claimPanel.setAnchor(Anchor.FILL).setMargin(0f, pagesTop, 0f, BUTTON_HEIGHT + BOTTOM))
            .add(this.flagsPanel.setAnchor(Anchor.FILL).setMargin(0f, pagesTop, 0f, BUTTON_HEIGHT + BOTTOM + GAP))
            .add(this.resizePanel.setAnchor(Anchor.FILL).setMargin(0f, pagesTop, 0f, BUTTON_HEIGHT + BOTTOM + GAP))
            .add(this.trustPanel.setAnchor(Anchor.FILL).setMargin(0f, pagesTop, 0f, BUTTON_HEIGHT + BOTTOM + GAP))
            .add(this.wilderness.setAnchor(Anchor.TOP_CENTER).setMargin(0f, 20f, 0f, 0f))
            // Show Permission Denied Messages on the bottom row, level with Save and Close
            .add(this.denyMessages.setAnchor(Anchor.BOTTOM_LEFT).setMargin(3f, 0f, 0f, BOTTOM + (BUTTON_HEIGHT - 9f) / 2f))
            .add(this.hideVisuals.setAnchor(Anchor.BOTTOM_LEFT).setMargin(0f, 0f, 0f, BOTTOM))
            .add(this.stake.setAnchor(Anchor.BOTTOM_LEFT).setMargin(84f, 0f, 0f, BOTTOM))
            .add(this.save.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 44f, BOTTOM))
            .add(close.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 0f, BOTTOM));

        this.window = factory.window(this.title())
            .setMovable(true)
            .setResizable(false)
            .setCollapsible(false)
            .setMaximizable(false)
            .add(content.setAnchor(Anchor.FILL))
            .setAnchor(Anchor.CENTER);
        InGameScreens.closesScreen(this.window, this::close);
        this.built = true;
        this.update();
        return factory.anchorPanel().add(this.window).setAnchor(Anchor.FILL);
    }

    /**
     * Shows the claim as the server last sent it.
     */
    void update() {
        if (!this.built) {
            return;
        }
        final ClientboundData data = ClientClaims.data();
        final boolean wild = data.wilderness() || data.kind() == ClientboundData.NONE;
        final Minecraft minecraft = Minecraft.getInstance();
        this.window.setSize(Math.min(wild ? WILDERNESS_WIDTH : WIDTH, minecraft.getWindow().getGuiScaledWidth() - MARGIN),
            Math.min(wild ? WILDERNESS_HEIGHT : HEIGHT, minecraft.getWindow().getGuiScaledHeight() - MARGIN));
        this.tabs.setVisible(!wild);
        this.claimPanel.setVisible(!wild && this.tab == OVERVIEW);
        this.flagsPanel.setVisible(!wild && this.tab == FLAGS);
        this.resizePanel.setVisible(!wild && this.tab == RESIZE);
        this.trustPanel.setVisible(!wild && this.tab == TRUST);
        this.wilderness.setVisible(wild);
        this.save.setVisible(!wild && this.tab == OVERVIEW);
        this.denyMessages.setVisible(!wild && this.tab == OVERVIEW);
        this.hideVisuals.setVisible(wild);
        this.stake.setVisible(data.wilderness());
        if (wild) {
            return;
        }
        this.updating = true;
        try {
            setIfIdle(this.name, data.name());
            show(this.ownerName, data.owner());
            setIfIdle(this.greeting, data.greeting());
            setIfIdle(this.farewell, data.farewell());
            show(this.created, data.created());
            show(this.type, typeName(data.claimType()));
            show(this.size, NumberFormat.getNumberInstance(Locale.US).format(data.size()));
            show(this.value, "$ " + MONEY.format(data.blockCost() * data.size()));
            show(this.taxRate, "$ " + MONEY.format(data.taxRate()));
            show(this.taxes, "$ " + MONEY.format(data.taxes()));
            show(this.taxBalance, "$ " + MONEY.format(data.taxBalance()));
            final boolean untaxed = data.kind() == ClientboundData.ADMIN || data.kind() == ClientboundData.SUBDIVISION;
            for (final TextBox field : new TextBox[] {this.taxRate, this.taxes, this.taxBalance}) {
                field.setVisible(!untaxed);
            }
            this.taxLabels.forEach(label -> label.setVisible(!untaxed));
            this.untaxed.setText(Text.of(data.kind() == ClientboundData.ADMIN ? "Admin claims aren't taxed."
                : "Subdivisions aren't taxed: their claim is.").color(GREY));
            this.untaxed.setVisible(untaxed);
            setIfIdle(this.salePrice, MONEY.format(data.salePrice()));
            this.forSaleLabel.setVisible(data.forSale());
            this.forSale.setText(Text.of(data.forSale() ? "Delist For Sale" : "List For Sale"));
            this.visuals.setEnabled(true);
            this.denyMessages.setState(data.denyMessages() ? CheckState.CHECKED : CheckState.UNCHECKED);
            this.flagBoxes.forEach((flag, box) -> {
                this.showFlag(flag.name(), box, flag.in(data.flags()));
                box.setEnabled(this.canChange());
            });
            this.showFlag(ClaimFlag.KILL_MONSTERS, this.killMonsters, data.killMonsters());
            this.showType();
            this.killMonsters.setEnabled(this.canChange() && this.flagBoxes.get(ClaimFlag.PREVENT_MONSTERS).state() == CheckState.CHECKED);
        } finally {
            this.updating = false;
        }
    }

    private Component<?> typeCycle(final ComponentFactory factory) {
        this.typeCycle = factory.comboBox(ClaimScreen::typeName);
        this.typeCycle.setItems(TYPES);
        this.typeCycle.setSize(FUNCTION_BUTTON_WIDTH - 30f, BUTTON_HEIGHT);
        this.typeCycle.setTooltip(Text.of("Changes the claim's type (administrators only)"));
        this.typeCycle.onEvent(Selection.SELECTED, event -> {
            if (this.updating) {
                return;
            }
            final String type = this.typeCycle.selected().orElse(null);
            final String current = ClientClaims.data().claimType().toLowerCase(Locale.ROOT);
            if (type == null || type.equals(current)) {
                return;
            }
            final String note = "admin".equals(type) ? " It will have no owner." : "admin".equals(current) ? " You will become its owner." : "";
            // Shown as it is until the server's update says the type it ends up with
            this.showType();
            ask(factory, "Change Claim Type", "Change this claim to " + typeName(type) + "?" + note,
                () -> ClientClaims.send(new ServerboundAction(ServerboundAction.CHANGE_TYPE, type, true, 0)));
        });
        final StackPanel row = factory.stackPanel(Orientation.HORIZONTAL).setSpacing(4f)
            .add(label(factory, "Type:"))
            .add(this.typeCycle);
        row.setVisible(this.admin);
        return row;
    }

    /**
     * Shows the claim's type in the administrators' selector; a subdivision's can't be changed.
     */
    private void showType() {
        final String type = ClientClaims.data().claimType().toLowerCase(Locale.ROOT);
        final boolean changeable = TYPES.contains(type);
        final boolean before = this.updating;
        this.updating = true;
        try {
            if (changeable) {
                this.typeCycle.selectItem(type);
            }
        } finally {
            this.updating = before;
        }
        this.typeCycle.setEnabled(this.admin && changeable);
    }

    private void showTab(final int tab) {
        if (tab == this.tab) {
            return;
        }
        final int before = this.tab;
        this.tab = tab;
        if (before == RESIZE) {
            this.resizeTab.shown(false);
        }
        if (tab == RESIZE) {
            this.resizeTab.shown(true);
        } else if (tab == TRUST) {
            this.trustTab.shown(true);
        }
        this.update();
    }

    void onResize(final ClaimMessages.ClientboundResize message) {
        this.resizeTab.update(message);
    }

    void onTrust(final ClaimMessages.ClientboundTrust message) {
        this.trustTab.update(message);
    }

    private static String typeName(final String type) {
        return switch (type.toLowerCase(Locale.ROOT)) {
            case "admin" -> "Admin";
            case "town" -> "Town";
            case "basic" -> "Basic";
            case "subdivision" -> "Subdivision";
            default -> type;
        };
    }

    /**
     * A field the player may be typing in keeps what they typed.
     */
    private static void setIfIdle(final TextBox box, final String text) {
        if (!box.isFocused()) {
            show(box, text);
        }
    }

    private static void show(final TextBox box, final String text) {
        if (!box.text().equals(text)) {
            box.setText(text);
        }
    }

    private void sendFlag(final String option, final boolean value) {
        if (this.updating) {
            return;
        }
        this.pendingFlags.put(option, System.currentTimeMillis() + PENDING_MILLIS);
        ClientClaims.send(new ServerboundAction(ServerboundAction.FLAG, option, value, 0));
        if (ClaimFlag.PREVENT_MONSTERS.name().equals(option)) {
            this.killMonsters.setEnabled(this.canChange() && value);
        }
    }

    /**
     * The server's value for a Flags checkbox, except right after the player clicked it: updates sent for other reasons can still carry the
     * old value, so the box keeps the player's choice until the server agrees or {@link #PENDING_MILLIS} passes.
     */
    private void showFlag(final String option, final CheckBox box, final boolean serverValue) {
        final Long pendingUntil = this.pendingFlags.get(option);
        final boolean checked = box.state() == CheckState.CHECKED;
        if (pendingUntil != null) {
            if (serverValue != checked && System.currentTimeMillis() < pendingUntil) {
                return;
            }
            this.pendingFlags.remove(option);
        }
        box.setState(serverValue ? CheckState.CHECKED : CheckState.UNCHECKED);
    }

    private void toggleVisuals() {
        final boolean show = !ClientClaims.showingOutline() && !ClientClaims.data().wilderness();
        ClientClaims.send(ServerboundAction.of(ServerboundAction.VISUALS, show));
    }

    private void toggleForSale(final ComponentFactory factory) {
        final ClientboundData data = ClientClaims.data();
        if (data.forSale()) {
            ask(factory, "Delist Claim For Sale", "Do you wish to delist this claim?",
                () -> ClientClaims.send(new ServerboundAction(ServerboundAction.FOR_SALE, "", false, data.salePrice())));
            return;
        }
        final double price;
        try {
            price = Double.parseDouble(this.salePrice.text().replaceAll("[^0-9.]", ""));
        } catch (final NumberFormatException e) {
            ClientNotifications.show(new PopupNotification("Claim Manager", "Enter a sale price first.", 4));
            return;
        }
        ask(factory, "List Claim For Sale", "Do you wish to list this claim for sale for $" + MONEY.format(price) + "?\nIts estimated value is $"
                + MONEY.format(data.blockCost() * data.size()) + ".",
            () -> ClientClaims.send(new ServerboundAction(ServerboundAction.FOR_SALE, "", true, price)));
    }

    private void abandon(final ComponentFactory factory) {
        final ClientboundData data = ClientClaims.data();
        final String result;
        if (data.kind() == ClientboundData.ADMIN) {
            result = "Admin claims cost nothing, so nothing is returned.";
        } else if (data.abandonRefund() == ClientboundData.NO_ECONOMY) {
            result = "Its claim blocks are returned.";
        } else if (data.abandonRefund() > 0) {
            result = (this.owner ? "You" : "The owner") + " will receive $" + MONEY.format(data.abandonRefund()) + ".";
        } else {
            result = "Warning: " + (this.owner ? "you" : "the owner") + " will receive nothing for it.";
        }
        ask(factory, "Abandon Claim", "Do you wish to abandon this claim?\n" + result, () -> {
            ClientClaims.send(ServerboundAction.of(ServerboundAction.ABANDON, true));
            this.close();
        });
    }

    private void save() {
        ClientClaims.save(this.name.text().strip(), this.greeting.text().strip(), this.farewell.text().strip());
        this.close();
    }

    private void close() {
        ClientClaims.closed(this);
        Minecraft.getInstance().gui.screen().onClose();
    }

    private static void ask(final ComponentFactory factory, final String title, final String message, final Runnable yes) {
        factory.overlays().dialog(factory.messageBox(title, message, MessageBox.Buttons.YES_NO)
            .onEvent(MessageBox.ANSWERED, event -> {
                if (event.value().equals(MessageBox.Result.YES)) {
                    yes.run();
                }
            }));
    }

    private static TextBox field(final ComponentFactory factory, final float width, final boolean editable, final int maxLength) {
        final TextBox box = factory.textBox().setMaxLength(maxLength).setReadOnly(!editable);
        box.setSize(width, 12f);
        return box;
    }

    private static Label label(final ComponentFactory factory, final String text) {
        return factory.label(Text.of(text).color(WHITE));
    }

    private static CheckBox checkBox(final ComponentFactory factory, final String text) {
        return factory.checkBox(Text.of(text).color(WHITE)).setBoxSize(AlmuraScreens.CHECKBOX_SIZE);
    }

    private static AnchorPanel pane(final ComponentFactory factory) {
        return factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(3f);
    }

    private static Button button(final ComponentFactory factory, final String text, final float width, final Runnable press) {
        return factory.button(Text.of(text)).setSize(width, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> press.run());
    }
}
