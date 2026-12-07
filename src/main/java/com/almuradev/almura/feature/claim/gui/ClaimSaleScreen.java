/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.BasicTextBox;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.util.FontColors;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;

import java.util.function.DoubleConsumer;

/**
 * Asks for the price a claim is listed for sale at, starting from its estimated value, and lists it once it's a price above nothing.
 */
@SideOnly(Side.CLIENT)
final class ClaimSaleScreen extends BasicScreen {

    private static final int WIDTH = 260;

    private final double value;
    private final DoubleConsumer list;
    private BasicTextBox price;
    private UILabel error;

    ClaimSaleScreen(final GuiScreen parent, final double value, final DoubleConsumer list) {
        super(parent);
        this.value = value;
        this.list = list;
    }

    @Override
    public void construct() {
        this.guiscreenBackground = false;
        Keyboard.enableRepeatEvents(true);

        final BasicForm form = new BasicForm(WIDTH, 112, "List Claim For Sale");
        form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        form.setMovable(true);
        form.setClosable(true);
        form.setBorder(FontColors.WHITE, 1, 185);
        form.setBackgroundAlpha(235);
        form.setPadding(4, 20, 4, 4);

        final UILabel question = ClaimGui.label("Do you wish to list this claim for sale?", 0, 0);
        final UILabel estimate = ClaimGui.grey("Its estimated value is $" + ClaimGui.MONEY.format(this.value) + ".", 0, 13);

        final UILabel priceLabel = ClaimGui.label("Sale price: $", 0, 33);
        this.price = new BasicTextBox(ClaimGui.MONEY.format(this.value));
        this.price.setSize(100, 0);
        this.price.setAcceptsReturn(false);
        this.price.setAcceptsTab(false);
        this.price.setTooltip("What a buyer pays for this claim");
        this.price.setOnEnter(box -> this.confirm());
        this.price.setPosition(66, 31);
        this.price.setFocused(true);

        this.error = ClaimGui.label("", 0, 50);

        final UIButton yes = ClaimGui.button("Yes", 60, this::confirm);
        yes.setPosition(-64, 0, Anchor.RIGHT | Anchor.BOTTOM);
        final UIButton no = ClaimGui.button("No", 60, this::close);
        no.setPosition(0, 0, Anchor.RIGHT | Anchor.BOTTOM);

        form.add(question, estimate, priceLabel, this.price, this.error, yes, no);
        addToScreen(form);
    }

    private void confirm() {
        final double price;
        try {
            price = Double.parseDouble(this.price.getText().replace(",", "").replace("$", "").trim());
        } catch (final NumberFormatException e) {
            this.error.setText(TextFormatting.RED + "Enter a price, such as 1500.00.");
            return;
        }
        if (!(price > 0) || Double.isInfinite(price)) {
            this.error.setText(TextFormatting.RED + "The price must be more than $0.00.");
            return;
        }
        this.close();
        this.list.accept(Math.round(price * 100) / 100.0);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
