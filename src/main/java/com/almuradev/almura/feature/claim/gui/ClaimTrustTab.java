/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.network.ClientboundClaimTrustPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimActionPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimTrustPacket;
import com.google.common.eventbus.Subscribe;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.MalisisGui;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.component.container.BasicList;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.BasicTextBox;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.UISelect;
import net.malisis.core.renderer.font.FontOptions;
import net.malisis.core.util.FontColors;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.network.ChannelBinding;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nullable;

/**
 * The Claim Manager's Trust tab: who the claim the player stands in trusts (players, everyone, or LuckPerms groups) and how far, with Add
 * and Remove for those who may change it.
 */
@SideOnly(Side.CLIENT)
final class ClaimTrustTab {

    private static final int LIST_WIDTH = 300, GAP = 10, BUTTON_HEIGHT = 15;
    private static final String PLAYER = "Player", GROUP = "Group";
    private static final TextFormatting[] LEVEL_COLORS = {TextFormatting.AQUA, TextFormatting.YELLOW, TextFormatting.GREEN, TextFormatting.GOLD};
    private static final String[] LEVELS = {"Accessor", "Container", "Builder", "Manager"};
    private static final String[] LEVEL_HELP = {
        "Accessor: doors, buttons, levers, beds",
        "Container: also chests, furnaces, machines",
        "Builder: also builds and breaks",
        "Manager: also changes the claim and its trusts"};

    private final ChannelBinding.IndexedMessageChannel network;
    @Nullable private ClientboundClaimTrustPacket data;
    @Nullable private BasicList<ClientboundClaimTrustPacket.Entry> list;
    @Nullable private UISelect<String> who, groups;
    @Nullable private UISelect<Integer> level;
    @Nullable private BasicTextBox name;
    @Nullable private UIButton add, remove;
    @Nullable private UILabel status;

    ClaimTrustTab(final ChannelBinding.IndexedMessageChannel network) {
        this.network = network;
    }

    BasicContainer<?> build(final int width, final int height) {
        this.list = new BasicList<>(LIST_WIDTH, height - 14 - BUTTON_HEIGHT - 4);
        this.list.setBorder(FontColors.WHITE, 1, 185);
        this.list.setPadding(2, 2);
        this.list.setItemComponentSpacing(1);
        this.list.setItemComponentFactory(EntryComponent::new);
        this.list.setPosition(0, 12);
        this.list.setSelectConsumer(entry -> this.updateButtons());

        this.remove = ClaimGui.button(TextFormatting.RED + "Remove", 60, () -> {
            final ClientboundClaimTrustPacket.Entry entry = this.list.getSelectedItem();
            if (entry != null) {
                this.network.sendToServer(new ServerboundClaimTrustPacket(false, entry.group, entry.id, entry.level));
            }
        });
        this.remove.setPosition(0, 0, Anchor.LEFT | Anchor.BOTTOM);

        final int rightX = LIST_WIDTH + GAP;
        this.who = new UISelect<>(100, Arrays.asList(PLAYER, GROUP));
        this.who.setLabelFunction(value -> "Add: " + value);
        this.who.setSelectedOption(PLAYER);
        this.who.setTooltip("A player (or \"everyone\"), or a LuckPerms group");
        this.who.setPosition(rightX, 12);
        this.who.register(this);

        this.name = new BasicTextBox("");
        this.name.setSize(180, 0);
        this.name.setAcceptsReturn(false);
        this.name.setAcceptsTab(false);
        this.name.setTooltip("Player name, or everyone");
        this.name.setOnEnter(box -> this.addTrust());
        this.name.setPosition(rightX, 32);

        this.groups = new UISelect<>(180, Collections.<String>emptyList());
        this.groups.setPosition(rightX, 32);
        this.groups.maxDisplayedOptions(8);

        this.level = new UISelect<>(130, Arrays.asList(0, 1, 2, 3));
        this.level.setLabelFunction(value -> "Level: " + LEVELS[value]);
        this.level.setSelectedOption(ServerboundClaimTrustPacket.BUILDER);
        this.level.setPosition(rightX, 52);
        this.level.register(this);

        this.add = ClaimGui.button("Add", 50, this::addTrust);
        this.add.setPosition(rightX + 136, 50);

        this.status = new UILabel(TextFormatting.GRAY + "Loading...");
        this.status.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).build());
        this.status.setPosition(rightX, 74);

        final BasicContainer<?> page = ClaimGui.group(width, height);
        page.add(ClaimGui.label("Trusted", 2, 0), this.list, this.remove, this.status);
        for (int i = 0; i < LEVEL_HELP.length; i++) {
            page.add(ClaimGui.label(LEVEL_COLORS[i] + LEVEL_HELP[i], rightX, 96 + i * 12));
        }
        // Added last so their option lists open over what is under them
        page.add(this.add, this.name, this.level, this.groups, this.who);
        this.updateButtons();
        return page;
    }

    void shown(final boolean shown) {
        if (shown) {
            this.network.sendToServer(new ServerboundClaimActionPacket(ServerboundClaimActionPacket.TRUST_INFO));
        }
    }

    void update(final ClientboundClaimTrustPacket message) {
        this.data = message;
        if (this.list == null) {
            return;
        }
        final ClientboundClaimTrustPacket.Entry selected = this.list.getSelectedItem();
        this.list.setItems(message.entries);
        this.list.setSelectedItem(message.entries.stream()
            .filter(entry -> selected != null && entry.id.equals(selected.id) && entry.level == selected.level)
            .findFirst()
            .orElse(null));
        final String group = this.groups.getSelectedValue();
        this.groups.setOptions(message.groups);
        if (group != null && message.groups.contains(group)) {
            this.groups.setSelectedOption(group);
        } else if (!message.groups.isEmpty()) {
            this.groups.setSelectedOption(message.groups.get(0));
        }
        this.status.setText(message.canChange ? (message.entries.isEmpty() ? TextFormatting.GRAY + "Nobody else is trusted here." : "")
            : TextFormatting.GRAY + "Only the owner or a manager can change trust.");
        this.updateButtons();
    }

    @Subscribe
    public void onSelect(final UISelect.SelectEvent<?> event) {
        // Sent before the select changes: the buttons follow once it has
        if (event.getComponent() == this.who) {
            this.updateButtons(GROUP.equals(event.getNewValue()), this.level.getSelectedValue());
        } else if (event.getComponent() == this.level) {
            this.updateButtons(this.group(), (Integer) event.getNewValue());
        }
    }

    private boolean group() {
        return GROUP.equals(this.who.getSelectedValue());
    }

    private void addTrust() {
        if (this.data == null || !this.data.canChange) {
            return;
        }
        final Integer selectedLevel = this.level.getSelectedValue();
        final int level = selectedLevel == null ? ServerboundClaimTrustPacket.BUILDER : selectedLevel;
        if (this.group()) {
            final String group = this.groups.getSelectedValue();
            if (group != null) {
                this.network.sendToServer(new ServerboundClaimTrustPacket(true, true, group, level));
            }
        } else if (!this.name.getText().trim().isEmpty()) {
            this.network.sendToServer(new ServerboundClaimTrustPacket(true, false, this.name.getText().trim(), level));
            this.name.setText("");
        }
    }

    private void updateButtons() {
        this.updateButtons(this.group(), this.level.getSelectedValue());
    }

    private void updateButtons(final boolean group, @Nullable final Integer selectedLevel) {
        if (this.list == null) {
            return;
        }
        final boolean canChange = this.data != null && this.data.canChange;
        final boolean managers = this.data != null && this.data.canChangeManagers;
        this.name.setVisible(!group);
        this.name.setEditable(canChange);
        this.groups.setVisible(group);
        this.groups.setEnabled(canChange && this.data != null && !this.data.groups.isEmpty());
        this.who.setEnabled(canChange);
        this.level.setEnabled(canChange);
        final int level = selectedLevel == null ? ServerboundClaimTrustPacket.BUILDER : selectedLevel;
        this.add.setEnabled(canChange && (level != ServerboundClaimTrustPacket.MANAGER || managers));
        final ClientboundClaimTrustPacket.Entry selected = this.list.getSelectedItem();
        this.remove.setEnabled(canChange && selected != null && (selected.level != ServerboundClaimTrustPacket.MANAGER || managers));
    }

    private static final class EntryComponent extends BasicList.ItemComponent<ClientboundClaimTrustPacket.Entry> {

        EntryComponent(final MalisisGui gui, final BasicList<ClientboundClaimTrustPacket.Entry> parent,
            final ClientboundClaimTrustPacket.Entry item) {
            super(gui, parent, item);
        }

        @Override
        protected void construct(final MalisisGui gui) {
            super.construct(gui);
            this.setSize(0, 16);

            final UILabel nameLabel = new UILabel((this.item.group ? TextFormatting.GRAY + "[group] " : "") + TextFormatting.WHITE
                + this.item.name);
            nameLabel.setFontOptions(FontColors.WHITE_FO);
            nameLabel.setPosition(2, 0, Anchor.MIDDLE | Anchor.LEFT);

            final int level = Math.max(0, Math.min(LEVELS.length - 1, this.item.level));
            final UILabel levelLabel = new UILabel(LEVEL_COLORS[level] + LEVELS[level]);
            levelLabel.setFontOptions(FontColors.WHITE_FO);
            levelLabel.setPosition(-2, 0, Anchor.MIDDLE | Anchor.RIGHT);

            this.add(nameLabel, levelLabel);
        }
    }
}
