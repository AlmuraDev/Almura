/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.client;

import com.almuradev.almura.feature.servercontrol.network.ClientboundWorldControlPacket;
import com.almuradev.almura.feature.servercontrol.network.ServerboundWorldControlPacket;
import com.almuradev.almura.shared.client.ui.BottomRow;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.google.common.eventbus.Subscribe;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.MalisisGui;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.container.BasicList;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.UICheckBox;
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

import javax.annotation.Nullable;
import javax.inject.Inject;

/**
 * World Control: every world the server knows of, loaded or not, with its kind, its generator and whether Terrain Control generates it.
 * Each world has a button to teleport to its spawn (loading it first when it isn't loaded), one to load it, and an Autoload box for
 * whether it loads when the server starts.
 */
@SideOnly(Side.CLIENT)
public final class WorldControlScreen extends BasicScreen {

    @Inject @ChannelId(NetworkConfig.CHANNEL) private static ChannelBinding.IndexedMessageChannel network;

    private static final int WIDTH = 470, LIST_WIDTH = WIDTH - 12, LIST_HEIGHT = 175, ROW_HEIGHT = 27, LIST_Y = 14, STATUS_X = 190, AUTOLOAD_X = 258;
    private static final int TELEPORT_WIDTH = 60, LOAD_WIDTH = 44;

    private ClientboundWorldControlPacket data;
    private BasicList<ClientboundWorldControlPacket.World> list;
    private UILabel summary, status;

    public WorldControlScreen(@Nullable final GuiScreen parent, final ClientboundWorldControlPacket data) {
        super(parent);
        this.data = data;
    }

    /**
     * Asks the server for its worlds; World Control opens once they arrive.
     */
    public static void request() {
        network.sendToServer(new ServerboundWorldControlPacket(ServerboundWorldControlPacket.OPEN, ""));
    }

    @Override
    public void construct() {
        this.guiscreenBackground = false;
        Keyboard.enableRepeatEvents(true);

        final BasicForm form = new BasicForm(WIDTH, 200, "World Control");
        form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        form.setMovable(true);
        form.setClosable(true);
        form.setBorder(FontColors.WHITE, 1, 185);
        form.setBackgroundAlpha(215);
        form.setPadding(6, 20, 6, 6);

        this.summary = label("", 2, 0);

        this.list = new BasicList<>(LIST_WIDTH, LIST_HEIGHT);
        this.list.setBorder(FontColors.WHITE, 1, 185);
        this.list.setPadding(2, 2);
        this.list.setItemComponentSpacing(1);
        this.list.setItemComponentFactory(WorldRow::new);
        this.list.setPosition(0, LIST_Y);

        this.status = label("", 2, LIST_Y + LIST_HEIGHT + 5);

        final UIButton refresh = new UIButtonBuilder()
            .width(50)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .position(-44, 0)
            .text("Refresh")
            .tooltip("Shows the worlds as they are now")
            .onClick(WorldControlScreen::request)
            .build("button.worldcontrol.refresh");
        final UIButton close = new UIButtonBuilder()
            .width(40)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("Close")
            .onClick(this::close)
            .build("button.worldcontrol.close");

        form.add(this.summary, this.list, this.status, refresh, close);
        BottomRow.fitHeight(form, this.status, close);
        addToScreen(form);

        this.update(this.data);
    }

    public void update(final ClientboundWorldControlPacket message) {
        this.data = message;
        final ClientboundWorldControlPacket.World selected = this.list.getSelectedItem();
        this.list.setItems(message.worlds);
        this.list.setSelectedItem(message.worlds.stream()
            .filter(world -> selected != null && world.id.equals(selected.id))
            .findFirst()
            .orElse(null));
        final long loaded = message.worlds.stream().filter(world -> world.loaded).count();
        this.summary.setText(TextFormatting.WHITE + "Worlds: " + message.worlds.size() + TextFormatting.GRAY + "   Loaded: "
            + TextFormatting.GREEN + loaded + TextFormatting.GRAY + "   Not loaded: " + TextFormatting.WHITE + (message.worlds.size() - loaded));
        this.status.setText(message.message.isEmpty() ? "" : (message.success ? TextFormatting.GREEN : TextFormatting.RED)
            + escape(message.message));
    }

    private void teleport(final ClientboundWorldControlPacket.World world) {
        network.sendToServer(new ServerboundWorldControlPacket(ServerboundWorldControlPacket.TELEPORT, world.id));
        // How it went is said in chat, and the window would only be in the way of the teleport
        this.close();
    }

    private void load(final ClientboundWorldControlPacket.World world) {
        this.status.setText(TextFormatting.YELLOW + "Loading " + escape(world.name) + "...");
        network.sendToServer(new ServerboundWorldControlPacket(ServerboundWorldControlPacket.LOAD, world.id));
    }

    private void autoload(final ClientboundWorldControlPacket.World world, final boolean autoload) {
        this.status.setText(TextFormatting.YELLOW + "Saving " + escape(world.name) + "...");
        network.sendToServer(new ServerboundWorldControlPacket(autoload ? ServerboundWorldControlPacket.AUTOLOAD_ON
            : ServerboundWorldControlPacket.AUTOLOAD_OFF, world.id));
    }

    private static String kindName(final ClientboundWorldControlPacket.World world) {
        switch (world.kind) {
            case ClientboundWorldControlPacket.OVERWORLD:
                return TextFormatting.GREEN + "Overworld";
            case ClientboundWorldControlPacket.NETHER:
                return TextFormatting.RED + "Nether";
            case ClientboundWorldControlPacket.END:
                return TextFormatting.LIGHT_PURPLE + "The End";
            default:
                return TextFormatting.YELLOW + escape(world.dimension);
        }
    }

    /**
     * Label text is formatted before it is drawn, where a lone % is a placeholder: doubled, it shows as itself.
     */
    private static String escape(final String text) {
        return text.replace("%", "%%");
    }

    private static UILabel label(final String text, final int x, final int y) {
        final UILabel label = new UILabel(text);
        label.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).build());
        label.setPosition(x, y, Anchor.LEFT | Anchor.TOP);
        return label;
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static final class WorldRow extends BasicList.ItemComponent<ClientboundWorldControlPacket.World> {

        WorldRow(final MalisisGui gui, final BasicList<ClientboundWorldControlPacket.World> parent, final ClientboundWorldControlPacket.World item) {
            super(gui, parent, item);
        }

        @Override
        protected void construct(final MalisisGui gui) {
            super.construct(gui);
            this.setSize(0, ROW_HEIGHT);
            final WorldControlScreen screen = (WorldControlScreen) gui;
            final ClientboundWorldControlPacket.World world = this.item;

            final UILabel name = label(TextFormatting.AQUA + escape(world.name) + (world.isDefault ? TextFormatting.GRAY + " (default)" : ""), 2, 1);
            name.setTooltip(world.isDefault ? "The server's default world, where players start" : "World " + world.name);

            final UILabel kind = label(kindName(world) + TextFormatting.GRAY + "   "
                + (world.terrainControl ? TextFormatting.GOLD + "Terrain Control" : TextFormatting.GRAY + "Generator: " + escape(world.generator)), 2, 13);
            kind.setTooltip("Dimension type: " + world.dimension + ". Generator: " + world.generator
                + (world.terrainControl ? ". Generated by Terrain Control" : ". Not generated by Terrain Control"));

            final UILabel state = label(!world.enabled ? TextFormatting.RED + "Disabled"
                : world.loaded ? TextFormatting.GREEN + "Loaded" : TextFormatting.GRAY + "Not loaded", STATUS_X, 1);
            state.setTooltip((!world.enabled ? "The world is disabled, so it can't be loaded. " : "")
                + (world.loadOnStartup ? "Loads when the server starts" : "Doesn't load when the server starts"));
            final UILabel players = label(!world.loaded ? "" : TextFormatting.GRAY + (world.players == 1 ? "1 player" : world.players + " players"),
                STATUS_X, 13);

            final UIButton teleport = new UIButtonBuilder()
                .width(TELEPORT_WIDTH)
                .anchor(Anchor.RIGHT | Anchor.MIDDLE)
                .position(-2, 0)
                .text("Teleport")
                .enabled(world.enabled)
                .tooltip(!world.enabled ? "The world is disabled, so it can't be loaded"
                    : world.loaded ? "Teleports you to a safe spot at the world's spawn"
                    : "Loads the world, then teleports you to a safe spot at its spawn")
                .onClick(() -> screen.teleport(world))
                .build("button.worldcontrol.teleport." + world.id);
            final UIButton load = new UIButtonBuilder()
                .width(LOAD_WIDTH)
                .anchor(Anchor.RIGHT | Anchor.MIDDLE)
                .position(-2 - TELEPORT_WIDTH - 4, 0)
                .text("Load")
                .enabled(world.enabled && !world.loaded)
                .tooltip(!world.enabled ? "The world is disabled, so it can't be loaded"
                    : world.loaded ? "The world is already loaded" : "Loads the world now")
                .onClick(() -> screen.load(world))
                .build("button.worldcontrol.load." + world.id);

            final UICheckBox autoload = new UICheckBox();
            autoload.setText(TextFormatting.WHITE + "Autoload");
            autoload.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).build());
            autoload.setChecked(world.loadOnStartup || world.isDefault);
            autoload.setEnabled(!world.isDefault);
            autoload.setPosition(AUTOLOAD_X, 0, Anchor.LEFT | Anchor.MIDDLE);
            autoload.setTooltip(world.isDefault ? "The default world always loads when the server starts"
                : "Loads the world when the server starts (Sponge's load-on-startup)");
            autoload.register(new Object() {
                @Subscribe
                public void onCheck(final UICheckBox.CheckEvent event) {
                    screen.autoload(world, event.isChecked());
                }
            });

            this.add(name, kind, state, players, autoload, load, teleport);
        }
    }
}
