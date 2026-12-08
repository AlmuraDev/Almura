/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.client;

import com.almuradev.almura.feature.claim.ClaimAdminOption;
import com.almuradev.almura.feature.claim.network.ClaimMessages.AdminValue;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundAdmin;
import com.almuradev.almura.feature.menu.InGameScreens;
import net.minecraft.client.Minecraft;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.attribute.item.Selection;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.collection.ComboBox;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.field.TextBox;
import org.inspirenxe.strata.api.control.pane.TabBar;
import org.inspirenxe.strata.api.control.window.MessageBox;
import org.inspirenxe.strata.api.control.window.Window;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.screen.Screen;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.api.theme.Border;
import org.inspirenxe.strata.api.theme.Paint;
import org.jspecify.annotations.Nullable;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admin Control: GriefDefender's claim options (prices, sizes, claim limits, claim blocks) for a LuckPerms group, for all claims or one
 * claim type. Values are edited here and saved together with Apply; an empty field takes the group's own value away, so it inherits again.
 */
final class AdminControlScreen implements Screen {

    private static final float WIDTH = 440f, HEIGHT = 262f, MARGIN = 10f;
    private static final float BUTTON_HEIGHT = 16f, TAB_HEIGHT = 18f, ROW = 18f;
    private static final float FIELD_X = 150f, FIELD_WIDTH = 80f, RESET_X = FIELD_X + FIELD_WIDTH + 6f, RESET_WIDTH = 40f,
        DEFAULT_X = RESET_X + RESET_WIDTH + 8f;
    private static final float ROWS_TOP = TAB_HEIGHT + 4f + 14f;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, GREEN = 0xFF55FF55, RED = 0xFFFF5555, AMBER = 0xFFFFD060;
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);

    private ClientboundAdmin data;
    private final Map<ClaimAdminOption, TextBox> fields = new EnumMap<>(ClaimAdminOption.class);
    private final Map<ClaimAdminOption, Button> resets = new EnumMap<>(ClaimAdminOption.class);
    private final Map<ClaimAdminOption, Label> defaults = new EnumMap<>(ClaimAdminOption.class);
    private final Map<ClaimAdminOption.Tab, AnchorPanel> pages = new EnumMap<>(ClaimAdminOption.Tab.class);
    // The values last sent by the server, by option id, to tell what was changed
    private final Map<String, AdminValue> shown = new LinkedHashMap<>();
    // Set while the window shows the server's values, so the selectors it changes don't ask the server again
    private boolean updating;
    private boolean built;

    private @Nullable ComponentFactory factory;
    private @Nullable Window window;
    private @Nullable ComboBox<String> group, scope;
    private @Nullable TabBar tabs;
    private @Nullable Label status;

    AdminControlScreen(final ClientboundAdmin data) {
        this.data = data;
    }

    @Override
    public Text title() {
        return Text.of("Admin Control");
    }

    @Override
    public Component<?> build(final ComponentFactory factory) {
        this.factory = factory;
        this.group = factory.comboBox((String value) -> value);
        this.group.setSize(134f, BUTTON_HEIGHT);
        this.group.setTooltip(Text.of("The LuckPerms group these options are set for; \"default\" is every player"));
        this.group.onEvent(Selection.SELECTED, event -> this.reload());
        this.scope = factory.comboBox(ClaimAdminOption::scopeLabel);
        this.scope.setItems(List.of(ClaimAdminOption.SCOPES));
        this.scope.setSize(150f, BUTTON_HEIGHT);
        this.scope.setTooltip(Text.of("All claim types, or only one (which then wins over the value for all)"));
        this.scope.onEvent(Selection.SELECTED, event -> this.reload());

        this.tabs = factory.tabBar();
        for (final ClaimAdminOption.Tab tab : ClaimAdminOption.Tab.values()) {
            this.tabs.addTab(tab.label);
        }
        this.tabs.select(0);
        this.tabs.onEvent(Selection.SELECTED, event -> this.showTab());

        final AnchorPanel body = factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(3f);
        for (final ClaimAdminOption.Tab tab : ClaimAdminOption.Tab.values()) {
            final AnchorPanel page = factory.anchorPanel()
                .add(factory.label(Text.of("Option").color(GREEN)).setAnchor(Anchor.TOP_LEFT).setMargin(4f, 2f, 0f, 0f))
                .add(factory.label(Text.of("Group's value").color(GREEN)).setAnchor(Anchor.TOP_LEFT).setMargin(FIELD_X, 2f, 0f, 0f))
                .add(factory.label(Text.of("In effect").color(GREEN)).setAnchor(Anchor.TOP_LEFT).setMargin(DEFAULT_X, 2f, 0f, 0f));
            float y = 16f;
            for (final ClaimAdminOption option : ClaimAdminOption.values()) {
                if (option.tab != tab) {
                    continue;
                }
                final Label label = factory.label(Text.of(option.label).color(WHITE));
                label.setTooltip(Text.of(option.tooltip));
                final TextBox field = factory.textBox().setMaxLength(16);
                field.setSize(FIELD_WIDTH, 12f);
                field.setTooltip(Text.of(option.tooltip));
                field.onEvent(TextBox.SUBMITTED, event -> this.apply());
                final Button reset = factory.button(Text.of("Clear")).setSize(RESET_WIDTH, 14f)
                    .onEvent(Button.PRESSED, event -> field.setText(""));
                reset.setTooltip(Text.of("Takes the group's own value away on Apply, so it inherits again"));
                final Label fallback = factory.label(Text.empty());
                page.add(label.setAnchor(Anchor.TOP_LEFT).setMargin(4f, y + 2f, 0f, 0f))
                    .add(field.setAnchor(Anchor.TOP_LEFT).setMargin(FIELD_X, y, 0f, 0f))
                    .add(reset.setAnchor(Anchor.TOP_LEFT).setMargin(RESET_X, y - 1f, 0f, 0f))
                    .add(fallback.setAnchor(Anchor.TOP_LEFT).setMargin(DEFAULT_X, y + 2f, 0f, 0f));
                this.fields.put(option, field);
                this.resets.put(option, reset);
                this.defaults.put(option, fallback);
                y += ROW;
            }
            this.pages.put(tab, page);
            body.add(page.setAnchor(Anchor.FILL));
        }

        this.status = factory.label(Text.empty());
        final Button apply = factory.button(Text.of("Apply")).setSize(50f, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> this.apply());
        final Button close = factory.button(Text.of("Close")).setSize(40f, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> this.close());

        final AnchorPanel content = factory.anchorPanel()
            .add(factory.label(Text.of("Group:")).setAnchor(Anchor.TOP_LEFT).setMargin(0f, (BUTTON_HEIGHT - 9f) / 2f, 0f, 0f))
            .add(this.group.setAnchor(Anchor.TOP_LEFT).setMargin(36f, 0f, 0f, 0f))
            .add(factory.label(Text.of("For:")).setAnchor(Anchor.TOP_LEFT).setMargin(178f, (BUTTON_HEIGHT - 9f) / 2f, 0f, 0f))
            .add(this.scope.setAnchor(Anchor.TOP_LEFT).setMargin(198f, 0f, 0f, 0f))
            .add(this.tabs.setAnchor(Anchor.TOP_LEFT).setMargin(0f, BUTTON_HEIGHT + 6f, 0f, 0f).setSize(WIDTH - 6f, TAB_HEIGHT))
            .add(body.setAnchor(Anchor.FILL).setMargin(0f, BUTTON_HEIGHT + 6f + ROWS_TOP - 14f, 0f, BUTTON_HEIGHT + 8f))
            .add(this.status.setAnchor(Anchor.BOTTOM_LEFT).setMargin(2f, 0f, 0f, 2f + (BUTTON_HEIGHT - 9f) / 2f))
            .add(apply.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 44f, 2f))
            .add(close.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 0f, 2f));

        final Minecraft minecraft = Minecraft.getInstance();
        this.window = factory.window(this.title())
            .setMovable(true)
            .setResizable(false)
            .setCollapsible(false)
            .setMaximizable(false)
            .add(content.setAnchor(Anchor.FILL))
            .setAnchor(Anchor.CENTER);
        // Keep the height even: a window centred on a half pixel draws its text fields' text half a pixel up and clips it
        this.window.setSize(Math.min(WIDTH, minecraft.getWindow().getGuiScaledWidth() - MARGIN),
            Math.min(HEIGHT, (float) ((minecraft.getWindow().getGuiScaledHeight() - (int) MARGIN) & ~1)));
        InGameScreens.closesScreen(this.window, this::close);
        this.built = true;
        this.update(this.data);
        this.showTab();
        return factory.anchorPanel().add(this.window).setAnchor(Anchor.FILL);
    }

    /**
     * Shows a group's options as the server sent them, after a change or for another group or claim type.
     */
    void update(final ClientboundAdmin message) {
        this.data = message;
        if (!this.built) {
            return;
        }
        this.updating = true;
        try {
            this.group.setItems(message.groups());
            if (message.groups().contains(message.group())) {
                this.group.selectItem(message.group());
            }
            this.scope.selectItem(message.scope());
        } finally {
            this.updating = false;
        }
        final boolean all = ClaimAdminOption.ALL.equals(message.scope());
        this.shown.clear();
        for (final AdminValue value : message.values()) {
            this.shown.put(value.id(), value);
        }
        this.fields.forEach((option, field) -> {
            final AdminValue value = this.shown.get(option.id);
            final boolean known = value != null;
            // Options about the player rather than a claim are only set for all claim types: no field here, so it doesn't look editable
            final boolean editable = known && (all || !value.allTypesOnly());
            field.setText(known ? option.show(value.value()) : "");
            // An empty field shows, greyed, the value the group gets without one
            final String effective = known ? option.show(value.effective()) : "";
            field.setPlaceholder(Text.of(!effective.isEmpty() ? effective : "none"));
            field.setReadOnly(!editable);
            field.setVisible(editable);
            this.resets.get(option).setVisible(editable);
            this.resets.get(option).setEnabled(editable);
            final Label fallback = this.defaults.get(option);
            if (!known) {
                fallback.setText(Text.of("not in this GriefDefender").color(GREY));
                fallback.setTooltip(Text.of("This GriefDefender version has no such option"));
            } else if (!editable) {
                fallback.setText(effective.isEmpty() ? Text.of("all types only").color(AMBER)
                    : Text.of(effective + "  ").color(WHITE).append(Text.of("all types only").color(AMBER)));
                fallback.setTooltip(Text.of("About the player rather than a claim: the value for All claim types is used, and is changed there"));
            } else {
                final boolean own = !value.value().isEmpty();
                // Values set for single claim types (only sent for all claim types): the first one shown, all in the tooltip
                final String[] byType = value.byType().isEmpty() ? new String[0] : value.byType().split(", ");
                // With a claim-type value beside it, a value in effect drops where it comes from (the tooltip says), so the row fits
                final String main = effective.isEmpty() ? value.source() : byType.length > 0 ? effective : effective + "  " + value.source();
                Text text = Text.of(main).color(own ? WHITE : GREY);
                if (byType.length > 0) {
                    text = text.append(Text.of("; " + byType[0] + (byType.length > 1 ? " +" + (byType.length - 1) : "")).color(AMBER));
                }
                // A value kept as gd_claim_default=global, which GriefDefender reads only on the default group: shown so it isn't missed
                if (!value.ignored().isEmpty()) {
                    text = text.append(Text.of("; ignored " + value.ignored()).color(RED));
                }
                fallback.setText(text);
                fallback.setTooltip(Text.of(explain(value.source())
                    + (byType.length == 0 ? "" : ". Set for single claim types, which win for those claims: " + value.byType())
                    + (value.ignored().isEmpty() ? "" : ". " + value.ignored() + " is kept as gd_claim_default=global, which GriefDefender"
                    + " only reads on the default group; Apply a value here (or Clear) to replace it")));
            }
        });
        this.status.setText(message.message().isEmpty() ? Text.empty() : Text.of(message.message()).color(message.error() ? RED : GREEN));
    }

    private static String explain(final String source) {
        return switch (source) {
            case "this group" -> "Set on this group for this claim type";
            case "parent group" -> "Inherited from a parent group, for this claim type";
            case "all types" -> "Set on this group under All claim types";
            case "default group" -> "The default group's value for all claim types (GriefDefender's config defaults), used when no group sets one";
            case "not set" -> "Not set on any group, so GriefDefender uses its built-in default";
            default -> source;
        };
    }

    private void showTab() {
        final int selected = this.tabs.selectedIndex();
        final ClaimAdminOption.Tab[] tabs = ClaimAdminOption.Tab.values();
        for (int i = 0; i < tabs.length; i++) {
            this.pages.get(tabs[i]).setVisible(i == selected);
        }
    }

    /**
     * Another group or claim type: unsaved edits are dropped, as the fields now show the new one's values.
     */
    private void reload() {
        if (this.updating) {
            return;
        }
        this.status.setText(Text.of("Loading...").color(GREY));
        ClientClaims.admin(this.group.selected().orElse(this.data.group()), this.scope.selected().orElse(ClaimAdminOption.ALL), Map.of());
    }

    private Map<String, String> changes() {
        final Map<String, String> changes = new LinkedHashMap<>();
        this.fields.forEach((option, field) -> {
            final AdminValue value = this.shown.get(option.id);
            if (value != null && !field.isReadOnly() && !field.text().strip().equals(option.show(value.value()))) {
                changes.put(option.id, option.store(field.text()));
            }
        });
        return changes;
    }

    private void apply() {
        final Map<String, String> changes = this.changes();
        if (changes.isEmpty()) {
            this.status.setText(Text.of("Nothing changed.").color(GREY));
            return;
        }
        final String group = this.data.group(), scope = this.data.scope();
        final String what = changes.size() == 1 ? "1 option" : changes.size() + " options";
        this.factory.overlays().dialog(this.factory.messageBox("Apply Changes",
                "Save " + what + " for group " + group + " (" + ClaimAdminOption.scopeLabel(scope) + ")?", MessageBox.Buttons.YES_NO)
            .onEvent(MessageBox.ANSWERED, event -> {
                if (event.value().equals(MessageBox.Result.YES)) {
                    this.status.setText(Text.of("Saving...").color(GREY));
                    ClientClaims.admin(group, scope, changes);
                }
            }));
    }

    private void close() {
        ClientClaims.closed(this);
        Minecraft.getInstance().gui.screen().onClose();
    }
}
