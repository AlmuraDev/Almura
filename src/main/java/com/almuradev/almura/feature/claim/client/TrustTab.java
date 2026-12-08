/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.client;

import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundTrust;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAction;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundTrust;
import com.almuradev.almura.feature.claim.network.ClaimMessages.TrustEntry;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.attribute.item.Selection;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.collection.ComboBox;
import org.inspirenxe.strata.api.control.collection.ListView;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.field.TextBox;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.layout.HorizontalAlignment;
import org.inspirenxe.strata.api.layout.VerticalAlignment;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.api.theme.Border;
import org.inspirenxe.strata.api.theme.Paint;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The Claim Manager's Trust tab: who the claim the player stands in trusts (players, everyone, or LuckPerms groups) and how far, with Add
 * and Remove for those who may change it.
 */
final class TrustTab {

    private static final float BUTTON_HEIGHT = 16f, LIST_WIDTH = 300f, GAP = 6f;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, RED = 0xFFFF5555;
    private static final int[] LEVEL_COLORS = {0xFFA0E0FF, 0xFFFFE080, 0xFF80FF80, 0xFFFF9050};
    private static final String[] LEVELS = {"Accessor", "Container", "Builder", "Manager"};
    private static final String[] LEVEL_HELP = {
        "Accessor: doors, buttons, levers, beds",
        "Container: also chests, furnaces, machines",
        "Builder: also builds and breaks",
        "Manager: also changes the claim and its trusts"};
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);

    private @Nullable ClientboundTrust data;
    private @Nullable ListView<TrustEntry> list;
    private @Nullable ComboBox<String> who, groups;
    private @Nullable ComboBox<Integer> level;
    private @Nullable TextBox name;
    private @Nullable Button add, remove;
    private @Nullable Label status;

    AnchorPanel build(final ComponentFactory factory) {
        this.list = factory.<TrustEntry>listView(entry -> row(factory, entry));
        this.list.setRowHeight(16f);
        this.list.onEvent(Selection.SELECTED, event -> this.updateButtons());
        this.remove = factory.button(Text.of("Remove").color(RED)).setSize(60f, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> this.list.selected().ifPresent(entry ->
                ClientClaims.trust(new ServerboundTrust(false, entry.group(), entry.id(), entry.level()))));

        this.who = factory.comboBox((String value) -> value);
        this.who.setItems(List.of("Player", "Group"));
        this.who.select(0);
        this.who.setTooltip(Text.of("A player (or \"everyone\"), or a LuckPerms group"));
        this.who.onEvent(Selection.SELECTED, event -> this.updateButtons());
        this.name = factory.textBox().setMaxLength(32).setPlaceholder(Text.of("Player name or everyone"));
        this.name.setSize(180f, 12f);
        this.name.onEvent(TextBox.SUBMITTED, event -> this.addTrust());
        this.groups = factory.comboBox((String value) -> value);
        this.groups.setPlaceholder("Choose a group");
        this.groups.setSize(180f, BUTTON_HEIGHT);
        this.level = factory.comboBox((Integer value) -> LEVELS[value]);
        this.level.setItems(List.of(0, 1, 2, 3));
        this.level.select(2);
        this.level.onEvent(Selection.SELECTED, event -> this.updateButtons());
        this.add = factory.button(Text.of("Add")).setSize(50f, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> this.addTrust());
        this.status = factory.label(Text.of("Loading...").color(GREY));

        final AnchorPanel listPane = factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(2f)
            .add(this.list.setAnchor(Anchor.FILL));
        final AnchorPanel right = factory.anchorPanel()
            .add(factory.label(Text.of("Add:")).setAnchor(Anchor.TOP_LEFT).setMargin(0f, (BUTTON_HEIGHT - 9f) / 2f, 0f, 0f))
            .add(this.who.setAnchor(Anchor.TOP_LEFT).setMargin(24f, 0f, 0f, 0f).setSize(76f, BUTTON_HEIGHT))
            .add(this.name.setAnchor(Anchor.TOP_LEFT).setMargin(0f, 22f, 0f, 0f))
            .add(this.groups.setAnchor(Anchor.TOP_LEFT).setMargin(0f, 20f, 0f, 0f))
            .add(factory.label(Text.of("Level:")).setAnchor(Anchor.TOP_LEFT).setMargin(0f, 40f + (BUTTON_HEIGHT - 9f) / 2f, 0f, 0f))
            .add(this.level.setAnchor(Anchor.TOP_LEFT).setMargin(32f, 40f, 0f, 0f).setSize(98f, BUTTON_HEIGHT))
            .add(this.add.setAnchor(Anchor.TOP_LEFT).setMargin(136f, 40f, 0f, 0f))
            .add(this.status.setAnchor(Anchor.TOP_LEFT).setMargin(0f, 64f, 0f, 0f));
        for (int i = 0; i < LEVEL_HELP.length; i++) {
            right.add(factory.label(Text.of(LEVEL_HELP[i]).color(LEVEL_COLORS[i])).setAnchor(Anchor.TOP_LEFT).setMargin(0f, 88f + i * 12f, 0f, 0f));
        }
        final AnchorPanel panel = factory.anchorPanel()
            .add(factory.label(Text.of("Trusted").color(WHITE)).setAnchor(Anchor.TOP_LEFT).setMargin(2f, 0f, 0f, 0f))
            .add(listPane.setAnchor(Anchor.FILL).setMargin(0f, 12f, 0f, BUTTON_HEIGHT + 4f).setAlignment(HorizontalAlignment.LEFT,
                VerticalAlignment.STRETCH).setWidth(LIST_WIDTH))
            .add(this.remove.setAnchor(Anchor.BOTTOM_LEFT))
            .add(right.setAnchor(Anchor.FILL).setMargin(LIST_WIDTH + GAP + 4f, 12f, 0f, 0f));
        this.updateButtons();
        return panel;
    }

    void shown(final boolean shown) {
        if (shown) {
            ClientClaims.send(ServerboundAction.of(ServerboundAction.TRUST_INFO, true));
        }
    }

    void update(final ClientboundTrust message) {
        this.data = message;
        if (this.list == null) {
            return;
        }
        final TrustEntry selected = this.list.selected().orElse(null);
        this.list.setItems(message.entries());
        this.list.refresh();
        if (selected != null) {
            message.entries().stream().filter(entry -> entry.id().equals(selected.id()) && entry.level() == selected.level()).findFirst()
                .ifPresent(this.list::selectItem);
        }
        final String group = this.groups.selected().orElse(null);
        this.groups.setItems(message.groups());
        if (group != null && message.groups().contains(group)) {
            this.groups.selectItem(group);
        } else if (!message.groups().isEmpty()) {
            this.groups.select(0);
        }
        this.status.setText(message.canChange() ? (message.entries().isEmpty() ? Text.of("Nobody else is trusted here.").color(GREY) : Text.empty())
            : Text.of("Only the owner or a manager can change trust.").color(GREY));
        this.updateButtons();
    }

    private boolean group() {
        return "Group".equals(this.who.selected().orElse("Player"));
    }

    private void addTrust() {
        if (this.data == null || !this.data.canChange()) {
            return;
        }
        final int level = this.level.selected().orElse(2);
        if (this.group()) {
            this.groups.selected().ifPresent(group -> ClientClaims.trust(new ServerboundTrust(true, true, group, level)));
        } else if (!this.name.text().isBlank()) {
            ClientClaims.trust(new ServerboundTrust(true, false, this.name.text().strip(), level));
            this.name.setText("");
        }
    }

    private void updateButtons() {
        if (this.list == null) {
            return;
        }
        final boolean canChange = this.data != null && this.data.canChange();
        final boolean managers = this.data != null && this.data.canChangeManagers();
        final boolean group = this.group();
        this.name.setVisible(!group);
        this.groups.setVisible(group);
        this.groups.setEnabled(canChange && this.data != null && !this.data.groups().isEmpty());
        this.who.setEnabled(canChange);
        this.name.setReadOnly(!canChange);
        this.level.setEnabled(canChange);
        final int level = this.level.selected().orElse(2);
        this.add.setEnabled(canChange && (level != 3 || managers));
        final TrustEntry selected = this.list.selected().orElse(null);
        this.remove.setEnabled(canChange && selected != null && (selected.level() != 3 || managers));
    }

    private static Component<?> row(final ComponentFactory factory, final TrustEntry entry) {
        final Text name = entry.group() ? Text.of("[group] ").color(GREY).append(Text.of(entry.name()).color(WHITE))
            : Text.of(entry.name()).color(WHITE);
        final AnchorPanel row = factory.anchorPanel()
            .add(factory.label(name).setAnchor(Anchor.MIDDLE_LEFT).setMargin(2f, 0f, 0f, 0f))
            .add(factory.label(Text.of(LEVELS[entry.level()]).color(LEVEL_COLORS[entry.level()])).setAnchor(Anchor.MIDDLE_RIGHT)
                .setMargin(0f, 0f, 2f, 0f));
        row.setHitTestVisible(false);
        return row.setAnchor(Anchor.FILL).setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.STRETCH);
    }
}
