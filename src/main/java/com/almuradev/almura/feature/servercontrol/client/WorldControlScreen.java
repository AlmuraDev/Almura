/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.client;

import com.almuradev.almura.feature.menu.InGameScreens;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ClientboundWorldControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ServerboundWorldControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.WorldEntry;
import net.minecraft.client.Minecraft;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.attribute.item.Selection;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.button.CheckBox;
import org.inspirenxe.strata.api.control.button.CheckState;
import org.inspirenxe.strata.api.control.collection.ListView;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.window.Window;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.layout.HorizontalAlignment;
import org.inspirenxe.strata.api.layout.VerticalAlignment;
import org.inspirenxe.strata.api.screen.Screen;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.api.theme.Border;
import org.inspirenxe.strata.api.theme.Paint;
import org.jspecify.annotations.Nullable;

import java.util.Optional;

/**
 * World Control: the server's worlds, the default one first, whether each is loaded and loads when the server starts, its kind and
 * generator and its players. The selected world can be loaded, teleported to (at a safe spot at its spawn) or set to load on startup.
 */
final class WorldControlScreen implements Screen {

    private static final float WIDTH = 420f, HEIGHT = 262f, MARGIN = 10f;
    private static final float BUTTON_HEIGHT = 16f, ROW_HEIGHT = 26f;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, GREEN = 0xFF55FF55, RED = 0xFFFF5555, YELLOW = 0xFFFFFF55,
        AQUA = 0xFF55FFFF, PURPLE = 0xFFFF55FF, GOLD = 0xFFFFAA00;
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);

    private ClientboundWorldControl data;
    // Set while the window shows the server's values, so the autoload box it sets doesn't tell the server again
    private boolean updating;
    private boolean built;

    private @Nullable ListView<WorldEntry> list;
    private @Nullable Label summary, status;
    private @Nullable Button teleport, load;
    private @Nullable CheckBox autoload;

    WorldControlScreen(final ClientboundWorldControl data) {
        this.data = data;
    }

    @Override
    public Text title() {
        return Text.of("World Control");
    }

    @Override
    public Component<?> build(final ComponentFactory factory) {
        this.summary = factory.label(Text.empty());
        this.list = factory.<WorldEntry>listView(world -> row(factory, world));
        this.list.setRowHeight(ROW_HEIGHT);
        this.list.setPlaceholder(Text.of("No worlds").color(GREY));
        this.list.onEvent(Selection.SELECTED, event -> this.updateButtons());
        final AnchorPanel listPane = factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(2f)
            .add(this.list.setAnchor(Anchor.FILL));

        this.teleport = factory.button(Text.of("Teleport")).setSize(60f, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> this.selected().ifPresent(this::teleport));
        this.load = factory.button(Text.of("Load")).setSize(44f, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> this.selected().ifPresent(this::load));
        this.autoload = factory.checkBox(Text.of("Autoload").color(WHITE));
        this.autoload.onEvent(CheckBox.CHANGED, event -> {
            if (!this.updating) {
                this.selected().ifPresent(world -> this.autoload(world, event.value().isChecked()));
            }
        });
        final Button refresh = factory.button(Text.of("Refresh")).setSize(50f, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> ClientServerControl.sendWorld(ServerboundWorldControl.OPEN, ""));
        refresh.setTooltip(Text.of("Shows the worlds as they are now"));
        final Button close = factory.button(Text.of("Close")).setSize(40f, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> this.close());
        this.status = factory.label(Text.empty());

        final AnchorPanel content = factory.anchorPanel()
            .add(this.summary.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 2f, 0f, 0f))
            .add(listPane.setAnchor(Anchor.FILL).setMargin(0f, 14f, 0f, BUTTON_HEIGHT * 2f + 8f))
            .add(this.status.setAnchor(Anchor.BOTTOM_LEFT).setMargin(2f, 0f, 0f, BUTTON_HEIGHT + 4f + (BUTTON_HEIGHT - 9f) / 2f))
            .add(this.teleport.setAnchor(Anchor.BOTTOM_LEFT).setMargin(0f, 0f, 0f, 2f))
            .add(this.load.setAnchor(Anchor.BOTTOM_LEFT).setMargin(64f, 0f, 0f, 2f))
            .add(this.autoload.setAnchor(Anchor.BOTTOM_LEFT).setMargin(114f, 0f, 0f, 2f + (BUTTON_HEIGHT - 10f) / 2f))
            .add(refresh.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 44f, 2f))
            .add(close.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 0f, 2f));

        final Minecraft minecraft = Minecraft.getInstance();
        final Window window = factory.window(this.title())
            .setMovable(true)
            .setResizable(false)
            .setCollapsible(false)
            .setMaximizable(false)
            .add(content.setAnchor(Anchor.FILL))
            .setAnchor(Anchor.CENTER);
        // Keep the height even: a window centred on a half pixel draws its text half a pixel up and clips it
        window.setSize(Math.min(WIDTH, minecraft.getWindow().getGuiScaledWidth() - MARGIN),
            Math.min(HEIGHT, (float) ((minecraft.getWindow().getGuiScaledHeight() - (int) MARGIN) & ~1)));
        InGameScreens.closesScreen(window, this::close);
        this.built = true;
        this.update(this.data);
        return factory.anchorPanel().add(window).setAnchor(Anchor.FILL);
    }

    private static Component<?> row(final ComponentFactory factory, final WorldEntry world) {
        final Text name = Text.of(world.name()).color(AQUA).append(world.isDefault() ? Text.of(" (default)").color(GREY) : Text.empty());
        final Text kind = kindName(world).append(Text.of("   "))
            .append(world.terrainControl() ? Text.of("Terrain Control").color(GOLD) : Text.of(world.generator().isEmpty() ? "Generator shown once loaded" : "Generator: " + generatorName(world.generator())).color(GREY));
        final Text state = world.loaded() ? Text.of("Loaded").color(GREEN) : Text.of("Not loaded").color(GREY);
        final Text players = !world.loaded() ? Text.empty() : Text.of(world.players() == 1 ? "1 player" : world.players() + " players").color(GREY);
        final Text autoload = Text.of(world.loadOnStartup() ? "Autoload" : "").color(GREY);
        final AnchorPanel row = factory.anchorPanel()
            .add(factory.label(name).setAnchor(Anchor.TOP_LEFT).setMargin(2f, 2f, 0f, 0f))
            .add(factory.label(kind).setAnchor(Anchor.TOP_LEFT).setMargin(2f, 14f, 0f, 0f))
            .add(factory.label(state).setAnchor(Anchor.TOP_RIGHT).setMargin(0f, 2f, 4f, 0f))
            .add(factory.label(players.isEmpty() ? autoload : players.append(autoload.isEmpty() ? Text.empty()
                : Text.of(", autoload").color(GREY))).setAnchor(Anchor.TOP_RIGHT).setMargin(0f, 14f, 4f, 0f));
        row.setHitTestVisible(false);
        return row.setAnchor(Anchor.FILL).setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.STRETCH);
    }

    private static Text kindName(final WorldEntry world) {
        return switch (world.kind()) {
            case ClientboundWorldControl.OVERWORLD -> Text.of("Overworld").color(GREEN);
            case ClientboundWorldControl.NETHER -> Text.of("Nether").color(RED);
            case ClientboundWorldControl.END -> Text.of("The End").color(PURPLE);
            default -> Text.of(world.dimension()).color(YELLOW);
        };
    }

    /**
     * Shows the worlds as the server sent them, after a change or Refresh.
     */
    void update(final ClientboundWorldControl message) {
        this.data = message;
        if (!this.built) {
            return;
        }
        final String selected = this.selected().map(WorldEntry::id).orElse(null);
        this.list.setItems(message.worlds());
        message.worlds().stream().filter(world -> world.id().equals(selected)).findFirst()
            .or(() -> message.worlds().stream().findFirst())
            .ifPresent(this.list::selectItem);
        final long loaded = message.worlds().stream().filter(WorldEntry::loaded).count();
        this.summary.setText(Text.of("Worlds: " + message.worlds().size()).color(WHITE)
            .append(Text.of("   Loaded: ").color(GREY)).append(Text.of(String.valueOf(loaded)).color(GREEN))
            .append(Text.of("   Not loaded: ").color(GREY)).append(Text.of(String.valueOf(message.worlds().size() - loaded)).color(WHITE)));
        this.status.setText(message.message().isEmpty() ? Text.empty() : Text.of(message.message()).color(message.success() ? GREEN : RED));
        this.updateButtons();
    }

    private Optional<WorldEntry> selected() {
        return this.list == null ? Optional.empty() : this.list.selected();
    }

    private void updateButtons() {
        final Optional<WorldEntry> selected = this.selected();
        final WorldEntry world = selected.orElse(null);
        this.teleport.setEnabled(world != null);
        this.teleport.setTooltip(Text.of(world == null || world.loaded() ? "Teleports you to a safe spot at the world's spawn"
            : "Loads the world, then teleports you to a safe spot at its spawn"));
        this.load.setEnabled(world != null && !world.loaded());
        this.load.setTooltip(Text.of(world != null && world.loaded() ? "The world is already loaded" : "Loads the world now"));
        this.updating = true;
        try {
            this.autoload.setState(world != null && (world.isDefault() || world.loadOnStartup()) ? CheckState.CHECKED : CheckState.UNCHECKED);
        } finally {
            this.updating = false;
        }
        this.autoload.setEnabled(world != null && !world.isDefault());
        this.autoload.setTooltip(Text.of(world != null && world.isDefault() ? "The default world always loads when the server starts"
            : "Loads the world when the server starts (Sponge's load-on-startup)"));
    }

    private void teleport(final WorldEntry world) {
        ClientServerControl.sendWorld(ServerboundWorldControl.TELEPORT, world.id());
        // How it went is said in chat, and the window would only be in the way of the teleport
        this.close();
    }

    private void load(final WorldEntry world) {
        this.status.setText(Text.of("Loading " + world.name() + "...").color(YELLOW));
        ClientServerControl.sendWorld(ServerboundWorldControl.LOAD, world.id());
    }

    private void autoload(final WorldEntry world, final boolean autoload) {
        this.status.setText(Text.of("Saving " + world.name() + "...").color(YELLOW));
        ClientServerControl.sendWorld(autoload ? ServerboundWorldControl.AUTOLOAD_ON : ServerboundWorldControl.AUTOLOAD_OFF, world.id());
    }

    private void close() {
        Minecraft.getInstance().gui.screen().onClose();
    }

    // Minecraft's own generators by what players know them as; any other (a mod's) by its registry name
    private static String generatorName(final String generator) {
        return switch (generator) {
            case "minecraft:noise" -> "Vanilla";
            case "minecraft:flat" -> "Superflat";
            case "minecraft:debug" -> "Debug";
            default -> generator;
        };
    }
}
