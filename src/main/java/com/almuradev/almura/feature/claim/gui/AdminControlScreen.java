/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.ClaimAdminOption;
import com.almuradev.almura.feature.claim.network.ClientboundClaimAdminPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimAdminPacket;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.google.common.eventbus.Subscribe;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.container.dialog.BasicMessageBox;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxButtons;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxResult;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.BasicTextBox;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.UISelect;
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

import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nullable;
import javax.inject.Inject;

/**
 * Admin Control: GriefDefender's claim options (prices, sizes, claim limits, claim blocks) for a LuckPerms group, for all claims or one
 * claim type. Values are edited here and saved together with Apply; an empty field takes the group's own value away, so it inherits again.
 */
@SideOnly(Side.CLIENT)
public final class AdminControlScreen extends BasicScreen {

    @Inject @ChannelId(NetworkConfig.CHANNEL) private static ChannelBinding.IndexedMessageChannel network;

    private static final String TITLE = "Admin Control";
    private static final int WIDTH = 440, SELECT_WIDTH = 170, TAB_WIDTH = 70, BODY_TOP = 42;
    // Tall enough for the tab with the most options: the heading, a row each, and the pane's padding
    private static final int BODY_HEIGHT = 16 + mostRows() * ClaimGui.ROW + 10;
    private static final int FIELD_X = 150, FIELD_WIDTH = 60, RESET_X = FIELD_X + FIELD_WIDTH + 6, RESET_WIDTH = 40,
        DEFAULT_X = RESET_X + RESET_WIDTH + 8;

    private ClientboundClaimAdminPacket data;
    private final Map<ClaimAdminOption, BasicTextBox> fields = new EnumMap<>(ClaimAdminOption.class);
    private final Map<ClaimAdminOption, UIButton> resets = new EnumMap<>(ClaimAdminOption.class);
    private final Map<ClaimAdminOption, UILabel> defaults = new EnumMap<>(ClaimAdminOption.class);
    private final Map<ClaimAdminOption, Boolean> editable = new EnumMap<>(ClaimAdminOption.class);
    private final Map<ClaimAdminOption.Tab, BasicContainer<?>> pages = new EnumMap<>(ClaimAdminOption.Tab.class);
    private final UIButton[] tabButtons = new UIButton[ClaimAdminOption.Tab.values().length];
    // The values last sent by the server, by option id, to tell what was changed
    private final Map<String, ClientboundClaimAdminPacket.Value> shown = new LinkedHashMap<>();
    private int tab;
    private boolean built;

    private UISelect<String> group, scope;
    private UILabel status;

    public AdminControlScreen(@Nullable final GuiScreen parent, final ClientboundClaimAdminPacket data) {
        super(parent);
        this.data = data;
    }

    @Override
    public void construct() {
        this.guiscreenBackground = false;
        Keyboard.enableRepeatEvents(true);

        final BasicForm form = new BasicForm(WIDTH, 260, TITLE);
        form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        form.setMovable(true);
        form.setClosable(true);
        form.setBorder(FontColors.WHITE, 1, 185);
        form.setBackgroundAlpha(215);
        form.setPadding(3, 20, 3, 3);

        this.group = new UISelect<>(SELECT_WIDTH, this.data.groups);
        this.group.setLabelFunction(value -> "Group: " + value);
        this.group.setTooltip("The LuckPerms group these options are set for; \"default\" is every player");
        this.group.maxDisplayedOptions(10);
        this.group.setPosition(0, 0);
        this.group.register(this);

        this.scope = new UISelect<>(SELECT_WIDTH, Arrays.asList(ClaimAdminOption.SCOPES));
        this.scope.setLabelFunction(value -> "For: " + ClaimAdminOption.scopeLabel(value));
        this.scope.setTooltip("All claim types, or only one (which then wins over the value for all)");
        this.scope.setPosition(SELECT_WIDTH + 6, 0);
        this.scope.register(this);

        final ClaimAdminOption.Tab[] tabs = ClaimAdminOption.Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            final int which = i;
            this.tabButtons[i] = new UIButtonBuilder()
                .width(TAB_WIDTH)
                .position(i * (TAB_WIDTH + 2), 22)
                .text(tabs[i].label)
                .onClick(() -> this.showTab(which))
                .build("button.tab." + i);
        }

        final BasicForm body = ClaimGui.pane(WIDTH - 6, BODY_HEIGHT, null);
        body.setPosition(0, BODY_TOP, Anchor.LEFT | Anchor.TOP);
        for (final ClaimAdminOption.Tab tab : tabs) {
            final BasicContainer<?> page = ClaimGui.group(WIDTH - 12, BODY_HEIGHT - 6);
            page.add(heading("Option", 4), heading("Group's value", FIELD_X), heading("In effect", DEFAULT_X));
            int y = 16;
            for (final ClaimAdminOption option : ClaimAdminOption.values()) {
                if (option.tab != tab) {
                    continue;
                }
                final UILabel label = ClaimGui.label(option.label, 4, y + 3);
                label.setTooltip(option.tooltip);
                final BasicTextBox field = new BasicTextBox("");
                field.setSize(FIELD_WIDTH, 0);
                field.setAcceptsReturn(false);
                field.setAcceptsTab(false);
                field.setTooltip(option.tooltip);
                field.setOnEnter(box -> this.apply());
                field.setPosition(FIELD_X, y);
                final UIButton reset = ClaimGui.button("Clear", RESET_WIDTH, () -> field.setText(""));
                reset.setTooltip("Takes the group's own value away on Apply, so it inherits again");
                reset.setPosition(RESET_X, y - 1);
                final UILabel fallback = ClaimGui.label("", DEFAULT_X, y + 3);
                page.add(label, field, reset, fallback);
                this.fields.put(option, field);
                this.resets.put(option, reset);
                this.defaults.put(option, fallback);
                y += ClaimGui.ROW;
            }
            this.pages.put(tab, page);
            body.add(page);
        }

        this.status = ClaimGui.label("");
        this.status.setPosition(2, -4, Anchor.LEFT | Anchor.BOTTOM);

        final UIButton apply = new UIButtonBuilder()
            .width(50)
            .x(-44)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("Apply")
            .tooltip("Saves the changed values for this group and claim type")
            .onClick(this::apply)
            .build("button.apply");
        final UIButton close = new UIButtonBuilder()
            .width(40)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("almura.button.close")
            .onClick(this::close)
            .build("button.close");

        // The body, then a gap and the bottom row (a button reports no height until it is on screen, so it isn't measured)
        form.setSize(WIDTH, 20 + BODY_TOP + BODY_HEIGHT + 4 + 15 + 3);
        form.add(this.tabButtons);
        // The selects last, so their option lists open over the rest
        form.add(body, this.status, apply, close, this.scope, this.group);
        this.addToScreen(form);

        this.built = true;
        this.update(this.data);
        this.showTab(0);
    }

    private static int mostRows() {
        final int[] counts = new int[ClaimAdminOption.Tab.values().length];
        for (final ClaimAdminOption option : ClaimAdminOption.values()) {
            counts[option.tab.ordinal()]++;
        }
        return Arrays.stream(counts).max().orElse(0);
    }

    private static UILabel heading(final String text, final int x) {
        final UILabel label = new UILabel(text);
        label.setFontOptions(FontOptions.builder().from(FontColors.GREEN_FO).shadow(true).build());
        label.setPosition(x, 2);
        return label;
    }

    /**
     * Shows a group's options as the server sent them, after a change or for another group or claim type.
     */
    public void update(final ClientboundClaimAdminPacket message) {
        this.data = message;
        if (!this.built) {
            return;
        }
        this.group.setOptions(message.groups);
        if (message.groups.contains(message.group)) {
            this.group.setSelectedOption(message.group);
        }
        this.scope.setSelectedOption(message.scope);
        final boolean all = ClaimAdminOption.ALL.equals(message.scope);
        this.shown.clear();
        for (final ClientboundClaimAdminPacket.Value value : message.values) {
            this.shown.put(value.id, value);
        }
        this.fields.forEach((option, field) -> {
            final ClientboundClaimAdminPacket.Value value = this.shown.get(option.id);
            final boolean known = value != null;
            // Options about the player rather than a claim are only set for all claim types
            final boolean canEdit = known && (all || !value.allTypesOnly);
            this.editable.put(option, canEdit);
            field.setText(known ? option.show(value.value) : "");
            field.setEditable(canEdit);
            // A value that can only be set under All claim types has no field here, so it doesn't look editable
            field.setVisible(canEdit);
            this.resets.get(option).setVisible(canEdit);
            this.resets.get(option).setEnabled(canEdit);
            final UILabel fallback = this.defaults.get(option);
            if (!known) {
                fallback.setText(TextFormatting.GRAY + "not in this GriefDefender");
                fallback.setTooltip("This GriefDefender version has no such option");
            } else if (!canEdit) {
                // About the player, not a claim: the value for all claim types is the one used, and only changed there
                fallback.setText(value.effective.isEmpty()
                    ? TextFormatting.GOLD + "all types only"
                    : TextFormatting.WHITE + escape(option.show(value.effective)) + "  " + TextFormatting.GOLD + "all types only");
                fallback.setTooltip("About the player rather than a claim: the value for All claim types is used, and is changed there");
            } else {
                final boolean own = !value.value.isEmpty();
                final String text = value.effective.isEmpty() ? value.source : option.show(value.effective) + "  " + value.source;
                // Values set for single claim types (only sent for all claim types): the first one shown, all in the tooltip
                final String[] byType = value.byType.isEmpty() ? new String[0] : value.byType.split(", ");
                final String extra = byType.length == 0 ? "" : TextFormatting.GOLD + "; " + byType[0] + (byType.length > 1 ? " +" + (byType.length - 1) : "");
                // With a claim-type value beside it, a value in effect drops where it comes from (the tooltip says), so the row fits
                final String shown = byType.length > 0 && !value.effective.isEmpty() ? option.show(value.effective) : text;
                // A value kept as gd_claim_default=global, which GriefDefender 3.0 reads only on the default group: shown so it isn't missed
                final String ignored = value.ignored.isEmpty() ? "" : TextFormatting.RED + "; ignored " + value.ignored;
                fallback.setText((own ? TextFormatting.WHITE : TextFormatting.GRAY) + escape(shown + extra + ignored));
                fallback.setTooltip(explain(value.source) + (byType.length == 0 ? ""
                    : ". Set for single claim types, which win for those claims: " + value.byType)
                    + (value.ignored.isEmpty() ? "" : ". " + value.ignored + " is kept as gd_claim_default=global, which GriefDefender only"
                    + " reads on the default group; Apply a value here (or Clear) to replace it"));
            }
        });
        this.status.setText(message.message.isEmpty() ? "" : (message.error ? TextFormatting.RED : TextFormatting.GREEN) + message.message);
    }

    /**
     * Label text is formatted before it is drawn, where a lone % is a placeholder: doubled, it shows as itself.
     */
    private static String escape(final String text) {
        return text.replace("%", "%%");
    }

    private static String explain(final String source) {
        switch (source) {
            case "this group":
                return "Set on this group for this claim type";
            case "parent group":
                return "Inherited from a parent group, for this claim type";
            case "all types":
                return "Set on this group under All claim types";
            case "parent, all types":
                return "Inherited from a parent group, under All claim types";
            case "default group":
                return "The default group's value for all claim types (GriefDefender's config defaults), used when no group sets one";
            case "not set":
                return "Not set on any group, so GriefDefender uses its built-in default";
            default:
                return source;
        }
    }

    private void showTab(final int tab) {
        this.tab = tab;
        final ClaimAdminOption.Tab[] tabs = ClaimAdminOption.Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            this.pages.get(tabs[i]).setVisible(i == tab);
            this.tabButtons[i].setText((i == tab ? TextFormatting.YELLOW : TextFormatting.WHITE) + tabs[i].label);
        }
    }

    @Subscribe
    public void onSelect(final UISelect.SelectEvent<?> event) {
        // Another group or claim type (sent before the select changes): unsaved edits are dropped, as the fields then show its values
        if (event.getComponent() == this.group) {
            this.reload((String) event.getNewValue(), this.data.scope);
        } else if (event.getComponent() == this.scope) {
            this.reload(this.data.group, (String) event.getNewValue());
        }
    }

    private void reload(final String group, final String scope) {
        this.status.setText(TextFormatting.GRAY + "Loading...");
        network.sendToServer(new ServerboundClaimAdminPacket(group, scope, Collections.<String, String>emptyMap()));
    }

    private Map<String, String> changes() {
        final Map<String, String> changes = new LinkedHashMap<>();
        this.fields.forEach((option, field) -> {
            final ClientboundClaimAdminPacket.Value value = this.shown.get(option.id);
            // Compared as shown, and sent as GriefDefender holds it (a percentage as a ratio)
            if (value != null && this.editable.getOrDefault(option, false) && !field.getText().trim().equals(option.show(value.value))) {
                changes.put(option.id, option.store(field.getText()));
            }
        });
        return changes;
    }

    private void apply() {
        final Map<String, String> changes = this.changes();
        if (changes.isEmpty()) {
            this.status.setText(TextFormatting.GRAY + "Nothing changed.");
            return;
        }
        final String group = this.data.group, scope = this.data.scope;
        final String what = changes.size() == 1 ? "1 option" : changes.size() + " options";
        BasicMessageBox.showDialog(this, "Apply Changes", "Save " + what + " for group " + group + " (" + ClaimAdminOption.scopeLabel(scope)
            + ")?", MessageBoxButtons.YES_NO, result -> {
                if (result != MessageBoxResult.YES) {
                    return;
                }
                this.status.setText(TextFormatting.GRAY + "Saving...");
                network.sendToServer(new ServerboundClaimAdminPacket(group, scope, changes));
            });
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false; // Can't stop the game otherwise the Sponge Scheduler also stops.
    }
}
