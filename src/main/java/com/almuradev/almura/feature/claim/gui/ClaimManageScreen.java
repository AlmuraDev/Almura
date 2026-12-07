/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.ClaimFlag;
import com.almuradev.almura.feature.claim.ClientClaimManager;
import com.almuradev.almura.feature.claim.ClientClaimVisuals;
import com.almuradev.almura.feature.claim.network.*;
import com.almuradev.almura.feature.hud.HeadUpDisplay;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.google.common.eventbus.Subscribe;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.component.UIComponent;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.container.dialog.BasicMessageBox;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxButtons;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxResult;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.decoration.UISeparator;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.UICheckBox;
import net.malisis.core.client.gui.component.interaction.UISelect;
import net.malisis.core.client.gui.component.interaction.UITextField;
import net.malisis.core.client.gui.component.interaction.button.builder.UIButtonBuilder;
import net.malisis.core.client.gui.event.ComponentEvent;
import net.malisis.core.renderer.font.FontOptions;
import net.malisis.core.util.FontColors;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;

import javax.inject.Inject;
import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

@SideOnly(Side.CLIENT)
public final class ClaimManageScreen extends BasicScreen {

    @Inject @ChannelId(NetworkConfig.CHANNEL) private static ChannelBinding.IndexedMessageChannel network;
    @Inject private static ClientClaimManager clientClaimManager;
    @Inject private static ClientClaimVisuals clientClaimVisuals;
    @Inject private static HeadUpDisplay hudData;

    private int lastUpdate = 0;
    private boolean unlockMouse = true;
    private boolean update = true;

    private BasicForm form, functionsArea, flagsArea, econArea;
    private UITextField claimNameField, claimOwnerField, claimGreetingField, claimFarewellField, claimSizeField, claimValueField, claimTaxField, claimTaxBalanceField;
    private UITextField forSalePriceField, claimTaxRateField, dateCreatedField, claimTypeField;
    private UILabel claimNameLabel, claimForSaleLabel, claimOwnerLabel, claimGreetingLabel, claimFarewellLabel, claimSizeLabel, claimTaxLabel, claimTaxBalanceLabel;
    private UILabel econTitleLabel, claimValueLabel, claimFunctionsLabel, forSaleLabel, taxRateLabel, dateCreatedLabel, claimTypeLabel, wildernessLabel, notTaxedLabel;
    private UICheckBox showWarningsCheckbox, killMonstersCheckbox;
    private final Map<ClaimFlag, UICheckBox> flagCheckboxes = new EnumMap<>(ClaimFlag.class);
    // Flags checkboxes the player just clicked, by option name, until when their new state is kept over older values from the server.
    private final Map<String, Long> pendingFlags = new HashMap<>();
    private UIButton buttonVisuals, buttonHideVisuals, buttonAbandon, buttonSetForSale, buttonSetSpawnLocation, buttonStake, buttonSave;
    // Administrators only: the claim's type, which they can change
    private UISelect<String> typeSelect;
    private static final String[] TYPES = {"basic", "town", "admin"};

    // Wide enough for the claim details and Economy Functions beside Claim Functions, and for the Resize tab's map.
    private static final int FORM_WIDTH = 580, WILDERNESS_WIDTH = 300, WILDERNESS_HEIGHT = 125;
    // The tabs, and the pages under them, as wide as the form inside its padding
    private static final int TAB_WIDTH = 70, PAGE_TOP = 24, PAGE_WIDTH = FORM_WIDTH - 6, PAGE_HEIGHT = 225;
    // Where the Flags tab's second column starts
    private static final int FLAGS_COLUMN = 200;
    // The gap above the bottom row of buttons, and the buttons
    private static final int BOTTOM_ROW = 4 + 15;
    private static final int OVERVIEW = 0, FLAGS = 1, RESIZE = 2, TRUST = 3;
    private static final String[] TAB_NAMES = {"Overview", "Flags", "Resize", "Trust"};
    private static final String FLAG_CHECKBOX = "checkbox.flag.";
    private static final long PENDING_MILLIS = 3000;

    private boolean isOwner, isTrusted, isAdmin, toggleVisuals, closeOnAbandon;
    private final UIButton[] tabButtons = new UIButton[TAB_NAMES.length];
    private BasicContainer<?> overviewPage, flagsPage, resizePage, trustPage;
    private ClaimResizeTab resizeTab;
    private ClaimTrustTab trustTab;
    private int tab = OVERVIEW;
    private int fullHeight = 260;

    public ClaimManageScreen(boolean isOwner, boolean isTrusted, boolean isAdmin) {
        this.isOwner = isOwner;
        this.isTrusted = isTrusted;
        this.isAdmin = isAdmin;
    }

    @SuppressWarnings("unchecked")
    @Override
    public void construct() {
        this.guiscreenBackground = false;
        Keyboard.enableRepeatEvents(true);

        final DecimalFormat dFormat = new DecimalFormat("###,###,##0.00");

        this.form = new BasicForm(FORM_WIDTH, 260, "");
        this.form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        this.form.setMovable(true);
        this.form.setClosable(true);
        this.form.setBorder(FontColors.WHITE, 1, 185);
        this.form.setBackgroundAlpha(215);
        this.form.setBottomPadding(3);
        this.form.setRightPadding(3);
        this.form.setTopPadding(20);
        this.form.setLeftPadding(3);

        final UILabel titleLabel = new UILabel("Claim Manager");
        titleLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        titleLabel.setPosition(0, -15, Anchor.CENTER | Anchor.TOP);

        final UISeparator separator = new UISeparator(this);
        separator.setSize(form.getWidth() - 15, 1);
        separator.setPosition(0, 0, Anchor.TOP | Anchor.CENTER);

        this.wildernessLabel = new UILabel("Wilderness");
        this.wildernessLabel.setFontOptions(FontOptions.builder().from(FontColors.GREEN_FO).shadow(true).scale(2.5F).build());
        this.wildernessLabel.setPosition(0, 30, Anchor.CENTER | Anchor.TOP);
        this.wildernessLabel.setVisible(false);

        this.claimNameLabel = new UILabel("Name:");
        this.claimNameLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimNameLabel.setPosition(7, 8, Anchor.LEFT | Anchor.TOP);

        this.claimNameField = new UITextField("");
        this.claimNameField.setSize(150, 0);
        this.claimNameField.setText(clientClaimManager.claimName);
        this.claimNameField.setEditable(this.isOwner || this.isAdmin);
        this.claimNameField.setPosition(60, claimNameLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.claimNameField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.claimOwnerLabel = new UILabel("Owner:");
        this.claimOwnerLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimOwnerLabel.setPosition(7, claimNameLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimOwnerField = new UITextField("");
        this.claimOwnerField.setSize(150, 0);
        this.claimOwnerField.setText(clientClaimManager.claimOwner);
        this.claimOwnerField.setEditable(false);
        this.claimOwnerField.setPosition(60, claimOwnerLabel.getY() - 2 , Anchor.LEFT | Anchor.TOP);
        this.claimOwnerField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.claimGreetingLabel = new UILabel("Greeting:");
        this.claimGreetingLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimGreetingLabel.setPosition(7, claimOwnerLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimGreetingField = new UITextField("");
        this.claimGreetingField.setSize(200, 0);
        this.claimGreetingField.setText(clientClaimManager.claimGreeting);
        this.claimGreetingField.setEditable(this.isOwner || this.isAdmin);
        this.claimGreetingField.setPosition(60, claimGreetingLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.claimGreetingField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.claimFarewellLabel = new UILabel("Farewell:");
        this.claimFarewellLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimFarewellLabel.setPosition(7, claimGreetingLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimFarewellField = new UITextField("");
        this.claimFarewellField.setSize(200, 0);
        this.claimFarewellField.setText(clientClaimManager.claimFarewell);
        this.claimFarewellField.setEditable(this.isOwner || this.isAdmin);
        this.claimFarewellField.setPosition(60, claimFarewellLabel.getY() -2, Anchor.LEFT | Anchor.TOP);
        this.claimFarewellField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.dateCreatedLabel = new UILabel("Created:");
        this.dateCreatedLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.dateCreatedLabel.setPosition(7, claimFarewellLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.dateCreatedField = new UITextField("");
        this.dateCreatedField.setSize(150, 0);
        this.dateCreatedField.setText(clientClaimManager.dateCreated);
        this.dateCreatedField.setEditable(false);
        this.dateCreatedField.setPosition(60, dateCreatedLabel.getY() -2, Anchor.LEFT | Anchor.TOP);
        this.dateCreatedField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.claimTypeLabel = new UILabel("Type:");
        this.claimTypeLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimTypeLabel.setPosition(7, dateCreatedLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimTypeField = new UITextField("");
        this.claimTypeField.setSize(150, 0);
        this.claimTypeField.setText(clientClaimManager.claimType);
        this.claimTypeField.setEditable(false);
        this.claimTypeField.setPosition(60, claimTypeLabel.getY() -2, Anchor.LEFT | Anchor.TOP);
        this.claimTypeField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        // Economy Container
        this.econArea = new BasicForm(252, 125, "");
        this.econArea.setPosition(7, claimTypeLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);
        this.econArea.setMovable(false);
        this.econArea.setClosable(false);
        this.econArea.setBorder(FontColors.WHITE, 1, 185);
        this.econArea.setBackgroundAlpha(215);
        this.econArea.setBottomPadding(3);
        this.econArea.setRightPadding(3);
        this.econArea.setTopPadding(3);
        this.econArea.setLeftPadding(3);

        this.econTitleLabel = new UILabel("Economy Functions");
        this.econTitleLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.econTitleLabel.setPosition(0, 2, Anchor.CENTER | Anchor.TOP);

        final UISeparator econSeparator = new UISeparator(this);
        econSeparator.setSize(econArea.getWidth() - 15, 1);
        econSeparator.setPosition(0, econTitleLabel.getY() + 13, Anchor.TOP | Anchor.CENTER);

        this.claimSizeLabel = new UILabel("Claim Size: (Blocks)");
        this.claimSizeLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimSizeLabel.setPosition(15, econSeparator.getY() + 10, Anchor.LEFT | Anchor.TOP);

        this.claimSizeField = new UITextField("");
        this.claimSizeField.setSize(95, 0);
        this.claimSizeField.setText("" + NumberFormat.getNumberInstance(Locale.US).format(clientClaimManager.claimSize));
        this.claimSizeField.setEditable(false);
        this.claimSizeField.setTooltip("Total blocks included in claim");
        this.claimSizeField.setPosition(125, this.claimSizeLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.claimSizeField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.claimValueLabel = new UILabel("Estimated Value:");
        this.claimValueLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimValueLabel.setPosition(15, claimSizeLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimValueField = new UITextField("");
        this.claimValueField.setSize(95, 0);
        this.claimValueField.setText("$ 1,456,434.00");
        this.claimValueField.setEditable(false);
        this.claimValueField.setPosition(125, claimValueLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.claimValueField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.taxRateLabel = new UILabel("Tax Rate per Block:");
        this.taxRateLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.taxRateLabel.setPosition(15, claimValueLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimTaxRateField = new UITextField("");
        this.claimTaxRateField.setSize(95, 0);
        this.claimTaxRateField.setText("" + NumberFormat.getNumberInstance(Locale.US).format(clientClaimManager.claimTaxRate));
        this.claimTaxRateField.setEditable(false);
        this.claimTaxRateField.setTooltip("Tax Rate per block");
        this.claimTaxRateField.setPosition(125, this.taxRateLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.claimTaxRateField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.claimTaxLabel = new UILabel("Taxes per day:");
        this.claimTaxLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimTaxLabel.setPosition(15, taxRateLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimTaxField = new UITextField("");
        this.claimTaxField.setSize(95, 0);
        this.claimTaxField.setText("$ 56,434.00");
        this.claimTaxField.setEditable(false);
        this.claimTaxField.setPosition(125, this.claimTaxLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.claimTaxField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.claimTaxBalanceLabel = new UILabel("Claim Tax Balance:");
        this.claimTaxBalanceLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimTaxBalanceLabel.setPosition(15, claimTaxLabel.getY() + 15, Anchor.LEFT | Anchor.TOP);

        this.claimTaxBalanceField = new UITextField("");
        this.claimTaxBalanceField.setSize(95, 0);
        this.claimTaxBalanceField.setText("$ 56,434.00");
        this.claimTaxBalanceField.setEditable(false);
        this.claimTaxBalanceField.setPosition(125, this.claimTaxBalanceLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.claimTaxBalanceField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        // Shown in place of the tax lines for a claim that isn't taxed
        this.notTaxedLabel = new UILabel("");
        this.notTaxedLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.notTaxedLabel.setPosition(15, this.taxRateLabel.getY(), Anchor.LEFT | Anchor.TOP);
        this.notTaxedLabel.setVisible(false);

        this.forSaleLabel = new UILabel("For Sale Price:");
        this.forSaleLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.forSaleLabel.setPosition(15, claimTaxBalanceLabel.getY() + 20, Anchor.LEFT | Anchor.TOP);

        this.forSalePriceField = new UITextField("");
        this.forSalePriceField.setSize(95, 0);
        this.forSalePriceField.setText("" + NumberFormat.getNumberInstance(Locale.US).format(clientClaimManager.claimSalePrice));
        this.forSalePriceField.setTooltip("Sale Price of this Claim");
        this.forSalePriceField.setPosition(125, this.forSaleLabel.getY() - 2, Anchor.LEFT | Anchor.TOP);
        this.forSalePriceField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());

        this.econArea.add(econSeparator, econSeparator, econTitleLabel, claimValueLabel, this.claimValueField, this.claimTaxLabel,
            this.claimTaxField, this.claimTaxBalanceLabel, this.claimTaxBalanceField, this.claimSizeLabel,
            this.claimSizeField, this.forSaleLabel, this.forSalePriceField, this.taxRateLabel, this.claimTaxRateField, this.notTaxedLabel);

        // Functions Container: from the top of the details to the bottom of Economy Functions, out to the edge (where Flags was before it
        // got its own tab)
        final int functionsX = this.econArea.getX() + this.econArea.getWidth() + 6;
        this.functionsArea = new BasicForm(PAGE_WIDTH - functionsX - 7, this.econArea.getY() + this.econArea.getHeight() - 5, "");
        this.functionsArea.setPosition(functionsX, 5, Anchor.LEFT | Anchor.TOP);
        this.functionsArea.setMovable(false);
        this.functionsArea.setClosable(false);
        this.functionsArea.setBorder(FontColors.WHITE, 1, 185);
        this.functionsArea.setBackgroundAlpha(215);
        this.functionsArea.setBottomPadding(3);
        this.functionsArea.setRightPadding(3);
        this.functionsArea.setTopPadding(3);
        this.functionsArea.setLeftPadding(3);

        this.claimFunctionsLabel = new UILabel("Claim Functions");
        this.claimFunctionsLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimFunctionsLabel.setPosition(0, 4, Anchor.CENTER | Anchor.TOP);

        final UISeparator functionsSeparator = new UISeparator(this);
        functionsSeparator.setSize(this.functionsArea.getWidth() - 15, 1);
        functionsSeparator.setPosition(0, 15, Anchor.TOP | Anchor.CENTER);

        this.buttonVisuals = new UIButton();
        this.buttonVisuals.setText(TextFormatting.WHITE + "Toggle Visuals");
        this.buttonVisuals.setPosition(0, 20, Anchor.CENTER | Anchor.TOP);
        this.buttonVisuals.setEnabled(this.isOwner || this.isAdmin);
        this.buttonVisuals.setName("button.visuals");
        // this.buttonVisuals.setVisible(this.clientClaimManager.hasWECUI);
        this.buttonVisuals.register(this);

        buttonAbandon = new UIButtonBuilder()
            .width(40)
            .y(buttonVisuals.getY() + 20)
            .anchor(Anchor.CENTER | Anchor.TOP)
            .text("Abandon Claim")
            .listener(this)
            .enabled(this.isOwner || this.isAdmin)
            .build("button.abandon");

        buttonSetForSale = new UIButtonBuilder()
            .width(40)
            .y(buttonAbandon.getY() + 20)
            .anchor(Anchor.CENTER | Anchor.TOP)
            .text("For Sale")
            .listener(this)
            .enabled(this.isOwner || this.isAdmin)
            .visible(true)
            .build("button.toggleforsale");

        buttonSetSpawnLocation = new UIButtonBuilder()
            .width(40)
            .y(buttonSetForSale.getY() + 20)
            .anchor(Anchor.CENTER | Anchor.TOP)
            .text("Set Spawn")
            .listener(this)
            .enabled(this.isOwner || this.isAdmin)
            .visible(true)
            .build("button.setspawnlocation");

        this.claimForSaleLabel = new UILabel("Claim For Sale");
        this.claimForSaleLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        this.claimForSaleLabel.setPosition(0, 0, Anchor.CENTER | Anchor.BOTTOM);
        this.claimForSaleLabel.setVisible(true);
        this.claimForSaleLabel.setFontOptions(FontOptions.builder()
                .from(FontColors.GREEN_FO)
                .shadow(false)
                .scale(1.2F)
                .build());

        this.typeSelect = new UISelect<>(110, Arrays.asList(TYPES));
        this.typeSelect.setLabelFunction(type -> "Type: " + typeName(type));
        this.typeSelect.setTooltip("Changes the claim's type (administrators only)");
        this.typeSelect.setPosition(0, buttonSetSpawnLocation.getY() + 22, Anchor.CENTER | Anchor.TOP);
        this.typeSelect.setVisible(this.isAdmin);
        this.typeSelect.register(this);

        // The type select last, so its options open over the rest
        this.functionsArea.add(claimFunctionsLabel, functionsSeparator, buttonAbandon, buttonSetForSale, buttonSetSpawnLocation, buttonVisuals, claimForSaleLabel,
            this.typeSelect);

        // The Overview tab: the claim's details, Economy Functions and Claim Functions
        this.overviewPage = ClaimGui.group(PAGE_WIDTH, PAGE_HEIGHT);
        this.overviewPage.setPosition(0, PAGE_TOP, Anchor.LEFT | Anchor.TOP);
        this.overviewPage.add(claimNameLabel, this.claimNameField, this.claimOwnerLabel, this.claimOwnerField, this.claimGreetingLabel,
            this.claimGreetingField, this.claimFarewellLabel, this.claimFarewellField, this.dateCreatedLabel, this.dateCreatedField,
            this.claimTypeLabel, this.claimTypeField, this.econArea, this.functionsArea);

        // The Flags tab: the original five in the first column; Visitors and Environment, under headings, in the second
        this.flagsArea = new BasicForm(PAGE_WIDTH - 14, PAGE_HEIGHT - 7, "");
        this.flagsArea.setPosition(7, 5, Anchor.LEFT | Anchor.TOP);
        this.flagsArea.setMovable(false);
        this.flagsArea.setClosable(false);
        this.flagsArea.setBorder(FontColors.WHITE, 1, 185);
        this.flagsArea.setBackgroundAlpha(215);
        this.flagsArea.setBottomPadding(3);
        this.flagsArea.setRightPadding(3);
        this.flagsArea.setTopPadding(3);
        this.flagsArea.setLeftPadding(3);

        final UILabel flagsLabel = new UILabel("Flags");
        flagsLabel.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
        flagsLabel.setPosition(0, 4, Anchor.CENTER | Anchor.TOP);

        final UISeparator flagsSeparator = new UISeparator(this);
        flagsSeparator.setSize(this.flagsArea.getWidth() - 15, 1);
        flagsSeparator.setPosition(0, 15, Anchor.TOP | Anchor.CENTER);

        this.flagsArea.add(flagsLabel, flagsSeparator);
        int flagY = 22, flagX = 4;
        for (final ClaimFlag flag : ClaimFlag.values()) {
            if (flag == ClaimFlag.FIRST_VISITOR || flag == ClaimFlag.FIRST_ENVIRONMENT) {
                flagX = FLAGS_COLUMN;
                flagY = flag == ClaimFlag.FIRST_VISITOR ? 22 : flagY + 6;
                final UILabel heading = new UILabel(flag == ClaimFlag.FIRST_VISITOR ? "Visitors" : "Environment");
                heading.setFontOptions(FontOptions.builder().from(FontColors.GREEN_FO).shadow(true).build());
                heading.setPosition(flagX, flagY + 1, Anchor.LEFT | Anchor.TOP);
                this.flagsArea.add(heading);
                flagY += 13;
            }
            final UICheckBox checkbox = new UICheckBox();
            checkbox.setText(TextFormatting.WHITE + flag.label);
            checkbox.setTooltip(flag.tooltip);
            checkbox.setPosition(flagX, flagY, Anchor.LEFT | Anchor.TOP);
            checkbox.setName(FLAG_CHECKBOX + flag.name());
            checkbox.register(this);
            this.flagCheckboxes.put(flag, checkbox);
            this.flagsArea.add(checkbox);
            flagY += 14;

            if (flag == ClaimFlag.PREVENT_MONSTERS) {
                // A sub-option of Prevent Monsters, indented under it and only usable while it is on.
                this.killMonstersCheckbox = new UICheckBox();
                this.killMonstersCheckbox.setText(TextFormatting.WHITE + "Kill monsters in claim");
                this.killMonstersCheckbox.setTooltip("Removes monsters that wander into this claim");
                this.killMonstersCheckbox.setPosition(16, flagY, Anchor.LEFT | Anchor.TOP);
                this.killMonstersCheckbox.setName("checkbox.killmonsters");
                this.killMonstersCheckbox.register(this);
                this.flagsArea.add(this.killMonstersCheckbox);
                flagY += 14;
            }
        }
        this.flagsPage = ClaimGui.group(PAGE_WIDTH, PAGE_HEIGHT);
        this.flagsPage.setPosition(0, PAGE_TOP, Anchor.LEFT | Anchor.TOP);
        this.flagsPage.add(this.flagsArea);

        // The Resize and Trust tabs
        this.resizeTab = new ClaimResizeTab(this, network, clientClaimVisuals, this.isOwner || this.isAdmin);
        this.resizePage = this.resizeTab.build(PAGE_WIDTH - 14, PAGE_HEIGHT - 7);
        this.resizePage.setPosition(7, PAGE_TOP + 5, Anchor.LEFT | Anchor.TOP);
        this.trustTab = new ClaimTrustTab(network);
        this.trustPage = this.trustTab.build(PAGE_WIDTH - 14, PAGE_HEIGHT - 7);
        this.trustPage.setPosition(7, PAGE_TOP + 5, Anchor.LEFT | Anchor.TOP);

        for (int i = 0; i < TAB_NAMES.length; i++) {
            final int which = i;
            this.tabButtons[i] = new UIButtonBuilder()
                .width(TAB_WIDTH)
                .position(7 + i * (TAB_WIDTH + 2), 4)
                .text(TAB_NAMES[i])
                .onClick(() -> this.showTab(which))
                .build("button.tab." + i);
        }

        this.showWarningsCheckbox = new UICheckBox();
        this.showWarningsCheckbox.setText(TextFormatting.WHITE + "Show Permission Denied Messages");
        this.showWarningsCheckbox.setPosition(7, -1, Anchor.LEFT | Anchor.BOTTOM);
        this.showWarningsCheckbox.setChecked(clientClaimManager.showWarnings);
        this.showWarningsCheckbox.setEnabled(this.isOwner || this.isAdmin);
        this.showWarningsCheckbox.setName("checkbox.showwarnings");
        this.showWarningsCheckbox.register(this);

        this.buttonHideVisuals = new UIButton();
        this.buttonHideVisuals.setText(TextFormatting.WHITE + "Hide Visuals");
        this.buttonHideVisuals.setPosition(0, 0, Anchor.LEFT | Anchor.BOTTOM);
        this.buttonHideVisuals.setEnabled(true);
        this.buttonHideVisuals.setName("button.visuals");
        this.buttonHideVisuals.register(this);

        // In the wilderness: opens the Claim Builder
        this.buttonStake = new UIButtonBuilder()
            .anchor(Anchor.LEFT | Anchor.BOTTOM)
            .text("Stake a Claim")
            .tooltip("Shape and buy a new claim here")
            .onClick(() -> network.sendToServer(new ServerboundClaimActionPacket(ServerboundClaimActionPacket.BUILDER)))
            .build("button.stake");
        this.buttonStake.setPosition(BasicScreen.getPaddedX(this.buttonHideVisuals, 4), 0, Anchor.LEFT | Anchor.BOTTOM);

        this.buttonSave = new UIButtonBuilder()
            .width(40)
            .x(-45)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("Save")
            .listener(this)
            .enabled(this.isOwner || this.isAdmin)
            .build("button.save");

        final UIButton buttonClose = new UIButtonBuilder()
            .width(40)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("almura.button.close")
            .listener(this)
            .build("button.close");

        // Tall enough for the tabs' pages, with the same gap above the bottom buttons as below them
        // The pages, then a gap and the bottom row (a button reports no height until it is on screen, so it isn't measured)
        this.form.setSize(FORM_WIDTH, 20 + PAGE_TOP + PAGE_HEIGHT + BOTTOM_ROW + 3);
        this.fullHeight = this.form.getHeight();

        this.form.add(titleLabel, separator, wildernessLabel);
        this.form.add(this.tabButtons);
        this.form.add(this.overviewPage, this.flagsPage, this.resizePage, this.trustPage, this.showWarningsCheckbox, this.buttonHideVisuals,
            this.buttonStake, this.buttonSave, buttonClose);

        updateValues();

        addToScreen(this.form);
    }

    @Subscribe
    public void onValueChange(ComponentEvent.ValueChange event) {
        switch (event.getComponent().getName()) {
            case "checkbox.showwarnings":
                network.sendToServer(new ServerboundClaimGuiToggleDenyMessagesRequestPacket(this.mc.player.posX, this.mc.player.posY, this.mc
                    .player.posZ, hudData.worldName, !this.showWarningsCheckbox.isChecked()));
                break;
            // Like the checkbox above, the event comes before the box changes, so the new value is the opposite of isChecked().
            case "checkbox.killmonsters":
                this.sendFlag(ServerboundClaimGuiFlagsRequestPacket.KILL_MONSTERS, !this.killMonstersCheckbox.isChecked());
                break;
            default:
                if (event.getComponent().getName().startsWith(FLAG_CHECKBOX)) {
                    final String flag = event.getComponent().getName().substring(FLAG_CHECKBOX.length());
                    this.sendFlag(flag, !((UICheckBox) event.getComponent()).isChecked());
                }
        }
    }

    private void sendFlag(final String option, final boolean value) {
        this.pendingFlags.put(option, System.currentTimeMillis() + PENDING_MILLIS);
        network.sendToServer(new ServerboundClaimGuiFlagsRequestPacket(this.mc.player.posX, this.mc.player.posY, this.mc.player.posZ, hudData.worldName,
            option, value));
    }

    /**
     * Shows the server's value for a Flags checkbox, except right after the player clicked it: claim updates sent for other reasons can still
     * carry the old value, so the box keeps what the player chose until the server agrees or {@link #PENDING_MILLIS} passes.
     */
    private void showFlag(final String option, final UICheckBox checkbox, final boolean serverValue) {
        final Long pendingUntil = this.pendingFlags.get(option);
        if (pendingUntil != null) {
            if (serverValue != checkbox.isChecked() && System.currentTimeMillis() < pendingUntil) {
                return;
            }
            this.pendingFlags.remove(option);
        }
        checkbox.setChecked(serverValue);
    }

    @Subscribe
    public void onSelect(final UISelect.SelectEvent<?> event) {
        // Sent before the select changes; a refused change puts it back, and the server's update shows the type it ends up with
        if (event.getComponent() != this.typeSelect || !(event.getNewValue() instanceof String)) {
            return;
        }
        final String type = (String) event.getNewValue();
        final String current = clientClaimManager.claimType.toLowerCase(Locale.ROOT);
        if (type.equals(current)) {
            return;
        }
        final String note = "admin".equals(type) ? " It will have no owner." : "admin".equals(current) ? " You will become its owner." : "";
        BasicMessageBox.showDialog(this, "Change Claim Type", "Change this claim to " + typeName(type) + "?" + note,
            MessageBoxButtons.YES_NO, result -> {
                if (result != MessageBoxResult.YES) {
                    this.showType();
                    return;
                }
                network.sendToServer(new ServerboundClaimTypePacket(this.mc.player.posX, this.mc.player.posY, this.mc.player.posZ,
                    hudData.worldName, type));
            });
    }

    private static String typeName(final String type) {
        switch (type) {
            case "admin":
                return "Admin";
            case "town":
                return "Town";
            case "subdivision":
                return "Subdivision";
            default:
                return "Basic";
        }
    }

    /**
     * Shows the claim's type in the administrators' select; a subdivision's can't be changed.
     */
    private void showType() {
        final String type = clientClaimManager.claimType.toLowerCase(Locale.ROOT);
        final boolean changeable = Arrays.asList(TYPES).contains(type);
        if (changeable) {
            this.typeSelect.setSelectedOption(type);
        }
        this.typeSelect.setEnabled(this.isAdmin && changeable);
        this.typeSelect.setVisible(this.isAdmin && changeable);
    }

    @Subscribe
    public void onUIButtonClickEvent(UIButton.ClickEvent event) {
        switch (event.getComponent().getName().toLowerCase()) {
            case "button.visuals":
                this.toggleVisuals = !clientClaimVisuals.isShowing();
                if (clientClaimManager.isWilderness) {
                    this.toggleVisuals = false;  // Forces disable.
                }
                network.sendToServer(new ServerboundClaimGuiToggleVisualsRequestPacket(this.mc.player.posX, this.mc.player.posY, this.mc.player.posZ, hudData.worldName, this.toggleVisuals));
                break;

            case "button.toggleforsale":
                final double value = clientClaimManager.claimSalePrice;
                if (!clientClaimManager.isWilderness) {
                    if (!clientClaimManager.isForSale) {
                        // Asks for the price, starting from the claim's estimated value
                        new ClaimSaleScreen(this, clientClaimManager.claimBlockCost * clientClaimManager.claimSize, price ->
                            network.sendToServer(new ServerboundClaimGuiForSaleRequestPacket(this.mc.player.posX, this.mc.player.posY,
                                this.mc.player.posZ, hudData.worldName, true, price))).display();
                    } else {
                        BasicMessageBox.showDialog(this, "Delist Claim For Sale",
                            "Do you wish to delist this claim?",
                            MessageBoxButtons.YES_NO, (result) -> {
                                if (result != MessageBoxResult.YES) return;
                                network.sendToServer(new ServerboundClaimGuiForSaleRequestPacket(this.mc.player.posX, this.mc.player.posY, this.mc.player.posZ, hudData.worldName, false, value));
                            });
                    }
                }

                break;

            case "button.setspawnlocation":
                network.sendToServer(new ServerboundClaimGuiSetSpawnRequestPacket(this.mc.player.posX, this.mc.player.posY, this.mc.player.posZ, hudData.worldName));
                break;

            case "button.save":
                network.sendToServer(new ServerboundClaimGuiSaveRequestPacket(this.claimNameField.getText().trim(), this.claimGreetingField.getText().trim(), this.claimFarewellField.getText().trim(), this.mc.player.posX, this.mc.player.posY,
                    this.mc.player.posZ, hudData.worldName));
                this.close();
                break;

            case "button.abandon":
                // Says what the owner gets back, and warns when it's nothing
                new ClaimAbandonScreen(this, clientClaimManager.abandonRefund, this.isOwner, clientClaimManager.isAdminClaim, () -> {
                    network.sendToServer(new ServerboundClaimGuiAbandonRequestPacket(this.mc.player.posX, this.mc.player.posY, this.mc.player.posZ, hudData.worldName));
                    this.closeOnAbandon = true;
                }).display();
                break;

            case "button.close":
                this.close();
                break;
        }
    }

    @Override
    public void update() {
        super.update();

        // Closed here rather than from the Abandon dialog, which brings this window back as it closes; the claim is gone, so the window goes
        if (this.closeOnAbandon && this.mc.currentScreen == this) {
            this.close();
            return;
        }

        if (this.unlockMouse && this.lastUpdate == 25) {
            Mouse.setGrabbed(false); // Force the mouse to be visible even though Mouse.isGrabbed() is false.  //#BugsUnited.
            this.unlockMouse = false; // Only unlock once per session.
        }

        if (++this.lastUpdate > 100) {

        }
    }

    public void updateValues() {
        // Abandoned: nothing left to show, and the window closes on its next tick
        if (closeOnAbandon) {
            return;
        }

        final boolean wild = clientClaimManager.isWilderness;
        final DecimalFormat dFormat = new DecimalFormat("###,###,##0.00");
        this.claimForSaleLabel.setVisible(clientClaimManager.isForSale);
        this.showWarningsCheckbox.setChecked(clientClaimManager.showWarnings);
        this.dateCreatedField.setText(clientClaimManager.dateCreated);
        this.claimValueField.setText("$ " + TextFormatting.GREEN + dFormat.format(clientClaimManager.claimBlockCost * clientClaimManager.claimSize));
        this.claimTaxField.setText("$ " + TextFormatting.YELLOW + dFormat.format(clientClaimManager.claimTaxes));
        this.claimTaxBalanceField.setText("$ " + TextFormatting.RED + dFormat.format(clientClaimManager.claimTaxBalance));
        this.forSalePriceField.setText("$ " + TextFormatting.AQUA + dFormat.format(clientClaimManager.claimSalePrice));
        // The sale price only means something while the claim is for sale
        this.forSaleLabel.setVisible(clientClaimManager.isForSale);
        this.forSalePriceField.setVisible(clientClaimManager.isForSale);
        this.claimTaxRateField.setText("$ " + TextFormatting.GOLD + dFormat.format(clientClaimManager.claimTaxRate));
        // GriefDefender doesn't tax admin claims (only the claims inside them) or subdivisions (their claim is taxed)
        final boolean taxed = !clientClaimManager.isAdminClaim && !clientClaimManager.isSubdivision;
        this.taxRateLabel.setVisible(taxed);
        this.claimTaxRateField.setVisible(taxed);
        this.claimTaxLabel.setVisible(taxed);
        this.claimTaxField.setVisible(taxed);
        this.claimTaxBalanceLabel.setVisible(taxed);
        this.claimTaxBalanceField.setVisible(taxed);
        this.notTaxedLabel.setText(TextFormatting.GRAY + (clientClaimManager.isAdminClaim ? "Admin claims aren't taxed."
            : "Subdivisions aren't taxed: their claim is."));
        this.notTaxedLabel.setVisible(!taxed && !wild);
        this.flagCheckboxes.forEach((flag, checkbox) -> {
            this.showFlag(flag.name(), checkbox, flag.in(clientClaimManager.claimFlags));
            checkbox.setEnabled(this.isOwner || this.isAdmin);
        });
        this.showFlag(ServerboundClaimGuiFlagsRequestPacket.KILL_MONSTERS, this.killMonstersCheckbox, clientClaimManager.killMonsters);
        this.killMonstersCheckbox.setEnabled((this.isOwner || this.isAdmin) && this.flagCheckboxes.get(ClaimFlag.PREVENT_MONSTERS).isChecked());

        if (clientClaimManager.claimType.equalsIgnoreCase("admin")) {
            this.claimTypeField.setText(TextFormatting.RED + "Admin");
        } else if (clientClaimManager.claimType.equalsIgnoreCase("town")) {
            this.claimTypeField.setText(TextFormatting.YELLOW + "Town");
        } else if (clientClaimManager.claimType.equalsIgnoreCase("basic")) {
            this.claimTypeField.setText(TextFormatting.GREEN + "Basic");
        } else if (clientClaimManager.claimType.equalsIgnoreCase("subdivision")) {
            this.claimTypeField.setText(TextFormatting.AQUA + "Subdivision");
        }
        this.showType();

        if (!wild) {
            this.buttonVisuals.setEnabled(true);
        }

        if (clientClaimManager.isForSale) {
            this.buttonSetForSale.setText(("Delist For Sale"));
        } else {
            this.buttonSetForSale.setText(("List For Sale"));
        }

        this.buttonAbandon.setSize(buttonVisuals.getWidth(), buttonVisuals.getHeight());
        this.buttonSetForSale.setSize(buttonVisuals.getWidth(), buttonVisuals.getHeight());
        this.buttonSetSpawnLocation.setSize(buttonVisuals.getWidth(), buttonVisuals.getHeight());

        if (wild) {
            this.form.setSize(WILDERNESS_WIDTH, WILDERNESS_HEIGHT);
        } else {
            this.form.setSize(FORM_WIDTH, this.fullHeight);
            this.claimSizeField.setText("" + NumberFormat.getNumberInstance(Locale.US).format(clientClaimManager.claimSize));
        }
        this.showPages();
    }

    /**
     * Shows the tab the player chose (nothing but the wilderness and its buttons outside of a claim).
     */
    private void showPages() {
        final boolean wild = clientClaimManager.isWilderness;
        for (int i = 0; i < this.tabButtons.length; i++) {
            this.tabButtons[i].setVisible(!wild);
            this.tabButtons[i].setText((i == this.tab ? TextFormatting.YELLOW : TextFormatting.WHITE) + TAB_NAMES[i]);
        }
        this.overviewPage.setVisible(!wild && this.tab == OVERVIEW);
        this.flagsPage.setVisible(!wild && this.tab == FLAGS);
        this.resizePage.setVisible(!wild && this.tab == RESIZE);
        this.trustPage.setVisible(!wild && this.tab == TRUST);
        this.showWarningsCheckbox.setVisible(!wild && this.tab == OVERVIEW);
        this.buttonSave.setVisible(!wild && this.tab == OVERVIEW);
        this.wildernessLabel.setVisible(wild);
        this.buttonHideVisuals.setVisible(wild);
        this.buttonStake.setVisible(wild);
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
        this.showPages();
    }

    public void onResize(final ClientboundClaimResizePacket message) {
        this.resizeTab.update(message);
    }

    public void onTrust(final ClientboundClaimTrustPacket message) {
        this.trustTab.update(message);
    }

    @Override
    protected void onClose() {
        // The Resize tab's outline goes with the window
        clientClaimVisuals.preview(null, 0);
    }

    @Override
    protected void keyTyped(char keyChar, int keyCode) {
        if (keyCode == Keyboard.KEY_TAB) {
            if (this.claimNameField.isFocused()) {
                this.claimNameField.setFocused(false);
                this.claimGreetingField.setFocused(true);
                this.claimGreetingField.getCursorPosition().jumpToEnd();
                return;
            }

            if (this.claimGreetingField.isFocused()) {
                this.claimGreetingField.setFocused(false);
                this.claimFarewellField.setFocused(true);
                this.claimFarewellField.getCursorPosition().jumpToEnd();
                return;
            }
        }
        super.keyTyped(keyChar, keyCode);
        this.lastUpdate = 0; // Reset the timer when key is typed.
    }

    @Override
    protected void mousePressed(final UIComponent component, final int button) {
        super.mousePressed(component, button);
        this.lastUpdate = 0; // Reset the timer when mouse is pressed.
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false; // Can't stop the game otherwise the Sponge Scheduler also stops.
    }
}
