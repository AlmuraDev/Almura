/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.network.ClientboundClaimVisualPacket;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.decoration.UISeparator;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.UICheckBox;
import net.malisis.core.client.gui.component.interaction.button.builder.UIButtonBuilder;
import net.malisis.core.renderer.font.FontOptions;
import net.malisis.core.util.FontColors;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Locale;

import javax.annotation.Nullable;

/**
 * What the Claim Manager's tabs, the Claim Builder and Admin Control share: their boxes, labels and buttons, and how they say a check passed
 * or failed.
 */
@SideOnly(Side.CLIENT)
final class ClaimGui {

    static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    static final NumberFormat COUNT = NumberFormat.getIntegerInstance(Locale.US);
    // The colours (RGB) a shaped claim is outlined in, in the world and on the map
    static final int OUTLINE_GREEN = 0x30E030, OUTLINE_RED = 0xFF3030, OUTLINE_AMBER = 0xFFB000, OUTLINE_SAME = 0xFFD700;
    static final int ROW = 18, SMALL_WIDTH = 16;
    private static int nextId;

    private ClaimGui() {
    }

    /**
     * A box with a white border, as the Claim Manager's Economy and Claim Functions boxes, with a title and a line under it.
     */
    static BasicForm pane(final int width, final int height, @Nullable final String title) {
        final BasicForm pane = new BasicForm(width, height, "");
        // A form centres itself unless told otherwise; these are placed from the top left like any other component
        pane.setAnchor(Anchor.LEFT | Anchor.TOP);
        pane.setMovable(false);
        pane.setClosable(false);
        pane.setBorder(FontColors.WHITE, 1, 185);
        pane.setBackgroundAlpha(215);
        pane.setPadding(3, 3, 3, 3);
        if (title != null) {
            final UILabel titleLabel = label(title);
            titleLabel.setPosition(0, 2, Anchor.CENTER | Anchor.TOP);
            final UISeparator separator = new UISeparator(false);
            separator.setSize(width - 15, 1);
            separator.setPosition(0, 15, Anchor.CENTER | Anchor.TOP);
            pane.add(titleLabel, separator);
        }
        return pane;
    }

    /**
     * A container that only holds other components: a tab's page, or a column of one.
     */
    static BasicContainer<?> group(final int width, final int height) {
        final BasicContainer<?> group = new BasicContainer<>(width, height);
        group.setBackgroundAlpha(0);
        group.setPadding(0, 0);
        return group;
    }

    static UILabel label(final String text) {
        final UILabel label = new UILabel(text);
        label.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).build());
        return label;
    }

    static UILabel label(final String text, final int x, final int y) {
        final UILabel label = label(text);
        label.setPosition(x, y, Anchor.LEFT | Anchor.TOP);
        return label;
    }

    static UILabel grey(final String text, final int x, final int y) {
        final UILabel label = new UILabel(text);
        label.setFontOptions(FontOptions.builder().color(0xA0A0A0).shadow(true).build());
        label.setPosition(x, y, Anchor.LEFT | Anchor.TOP);
        return label;
    }

    static UICheckBox checkBox(final String text) {
        final UICheckBox box = new UICheckBox();
        box.setText(TextFormatting.WHITE + text);
        return box;
    }

    static UIButton button(final String text, final int width, final Runnable onClick) {
        return new UIButtonBuilder()
            .text(text)
            .width(width)
            .onClick(onClick)
            .build("button.claim." + nextId++);
    }

    static UIButton small(final String text, final String tooltip, final Runnable onClick) {
        final UIButton button = button(text, SMALL_WIDTH, onClick);
        button.setTooltip(tooltip);
        return button;
    }

    static boolean shift() {
        return GuiScreen.isShiftKeyDown();
    }

    static String tick(final String text) {
        return TextFormatting.GREEN + "\u2714 " + text;
    }

    static String cross(final String text) {
        return TextFormatting.RED + "\u2718 " + text;
    }

    static String typeName(final byte kind) {
        switch (kind) {
            case ClientboundClaimVisualPacket.TOWN:
                return "Town";
            case ClientboundClaimVisualPacket.ADMIN:
                return "Admin";
            default:
                return "Basic";
        }
    }
}
