/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.client;

import com.almuradev.almura.feature.servercontrol.network.ClientboundServerControlPacket;
import com.almuradev.almura.feature.servercontrol.network.ServerboundServerControlPacket;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.google.common.eventbus.Subscribe;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.MalisisGui;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.container.BasicList;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.BasicTextBox;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.UICheckBox;
import net.malisis.core.client.gui.component.interaction.button.builder.UIButtonBuilder;
import net.malisis.core.client.gui.event.ComponentEvent;
import net.malisis.core.renderer.font.FontOptions;
import net.malisis.core.util.FontColors;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;

import javax.annotation.Nullable;
import javax.inject.Inject;

/**
 * Server Control, in two tabs. Players: whether the whitelist is on, the players on it (added by name, removed from the list) and how
 * many players may be online at once. Messages: the two lines of the MOTD the server list shows, with a preview, and Nucleus's login
 * message. Colours are {@code &} codes. Each change is sent to the server, which saves it and sends the window what it holds now.
 */
@SideOnly(Side.CLIENT)
public final class ServerControlScreen extends BasicScreen {

    @Inject @ChannelId(NetworkConfig.CHANNEL) private static ChannelBinding.IndexedMessageChannel network;

    private static final int WIDTH = 420, BODY_WIDTH = WIDTH - 6, PAGE_WIDTH = BODY_WIDTH - 6, BODY_HEIGHT = 214, TAB_WIDTH = 80;
    private static final int LIST_WIDTH = 190, LIST_HEIGHT = 120, RIGHT_X = LIST_WIDTH + 12, LOGIN_Y = 86, LOGIN_LINES = 5;
    private static final String[] TABS = {"Players", "Messages"};
    private static final Pattern AMPERSAND_CODE = Pattern.compile("&([0-9a-fk-orA-FK-OR])");

    private ClientboundServerControlPacket data;
    private final BasicContainer<?>[] pages = new BasicContainer<?>[TABS.length];
    private final UIButton[] tabButtons = new UIButton[TABS.length];
    private final BasicTextBox[] loginFields = new BasicTextBox[LOGIN_LINES];
    // Lines of the login message past the fields, kept as they are when it's saved
    private final List<String> loginExtra = new ArrayList<>();
    private UICheckBox whitelistBox;
    private BasicList<ClientboundServerControlPacket.Player> list;
    private BasicTextBox name, maxPlayers, motd1, motd2;
    private UIButton remove, saveLogin;
    private UILabel listLabel, onlineLabel, preview1, preview2, loginNote, status;
    // Set while the window shows what the server sent, so the checkbox doesn't send it back
    private boolean updating;

    public ServerControlScreen(@Nullable final GuiScreen parent, final ClientboundServerControlPacket data) {
        super(parent);
        this.data = data;
    }

    /**
     * Asks the server for what Server Control shows; it opens once that arrives.
     */
    public static void request() {
        network.sendToServer(new ServerboundServerControlPacket(ServerboundServerControlPacket.OPEN, ""));
    }

    /**
     * Sends an action that needs no window, such as the F12 menu's clear weather and morning buttons; the server answers in chat.
     */
    public static void send(final byte action) {
        network.sendToServer(new ServerboundServerControlPacket(action, ""));
    }

    @Override
    public void construct() {
        this.guiscreenBackground = false;
        Keyboard.enableRepeatEvents(true);

        final BasicForm form = new BasicForm(WIDTH, 20 + 20 + BODY_HEIGHT + 4 + 15 + 6, "Server Control");
        form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        form.setMovable(true);
        form.setClosable(true);
        form.setBorder(FontColors.WHITE, 1, 185);
        form.setBackgroundAlpha(215);
        form.setPadding(3, 20, 3, 3);

        for (int i = 0; i < TABS.length; i++) {
            final int which = i;
            this.tabButtons[i] = new UIButtonBuilder()
                .width(TAB_WIDTH)
                .position(i * (TAB_WIDTH + 2), 0)
                .text(TABS[i])
                .onClick(() -> this.showTab(which))
                .build("button.servercontrol.tab." + i);
            form.add(this.tabButtons[i]);
        }

        final BasicForm body = new BasicForm(BODY_WIDTH, BODY_HEIGHT, "");
        body.setAnchor(Anchor.LEFT | Anchor.TOP);
        body.setMovable(false);
        body.setClosable(false);
        body.setBorder(FontColors.WHITE, 1, 185);
        body.setBackgroundAlpha(215);
        body.setPadding(3, 3, 3, 3);
        body.setPosition(0, 20);
        this.pages[0] = this.playersPage();
        this.pages[1] = this.messagesPage();
        body.add(this.pages);

        this.status = label("", 0, 0);
        this.status.setAnchor(Anchor.LEFT | Anchor.BOTTOM);
        this.status.setPosition(2, -3);

        final UIButton close = new UIButtonBuilder()
            .width(40)
            .anchor(Anchor.BOTTOM | Anchor.RIGHT)
            .text("Close")
            .onClick(this::close)
            .build("button.servercontrol.close");

        form.add(body, this.status, close);
        addToScreen(form);

        this.show(this.data, true);
        this.showTab(0);
    }

    private BasicContainer<?> playersPage() {
        final BasicContainer<?> page = group();

        this.whitelistBox = new UICheckBox();
        this.whitelistBox.setText(TextFormatting.WHITE + "Whitelist on");
        this.whitelistBox.setTooltip("Only the players listed, and operators, may join");
        this.whitelistBox.setPosition(2, 2);
        this.whitelistBox.register(this);
        final UILabel whitelistHelp = grey("Only the players listed (and operators) may join", 90, 3);

        this.listLabel = label("Allowed players", 2, 22);
        this.list = new BasicList<>(LIST_WIDTH, LIST_HEIGHT);
        this.list.setBorder(FontColors.WHITE, 1, 185);
        this.list.setPadding(2, 2);
        this.list.setItemComponentSpacing(1);
        this.list.setItemComponentFactory(PlayerComponent::new);
        this.list.setPosition(0, 34);
        this.list.setSelectConsumer(player -> this.updateButtons());

        this.remove = button(TextFormatting.RED + "Remove", 60, () -> {
            final ClientboundServerControlPacket.Player player = this.list.getSelectedItem();
            if (player != null) {
                network.sendToServer(new ServerboundServerControlPacket(ServerboundServerControlPacket.REMOVE, player.id));
            }
        });
        this.remove.setTooltip("Takes the selected player off the whitelist");
        this.remove.setPosition(0, 34 + LIST_HEIGHT + 4);

        // Right column: adding a player, then the player limit
        final int addWidth = 44, nameWidth = PAGE_WIDTH - RIGHT_X - addWidth - 4;
        final UILabel addLabel = label("Add a player", RIGHT_X, 22);
        this.name = new BasicTextBox("");
        this.name.setSize(nameWidth, 0);
        this.name.setAcceptsReturn(false);
        this.name.setAcceptsTab(false);
        this.name.setTooltip("Their Minecraft name; players who have never joined are looked up with Mojang");
        this.name.setOnEnter(box -> this.add());
        this.name.setPosition(RIGHT_X, 35);
        final UIButton add = button("Add", addWidth, this::add);
        add.setPosition(RIGHT_X + nameWidth + 4, 34);
        final UILabel help1 = grey("Operators may join even when", RIGHT_X, 56);
        final UILabel help2 = grey("they aren't listed. Turning the", RIGHT_X, 67);
        final UILabel help3 = grey("whitelist on doesn't remove", RIGHT_X, 78);
        final UILabel help4 = grey("players already online.", RIGHT_X, 89);

        final UILabel maxLabel = label("Max players", RIGHT_X, 114);
        this.maxPlayers = new BasicTextBox("");
        this.maxPlayers.setSize(40, 0);
        this.maxPlayers.setAcceptsReturn(false);
        this.maxPlayers.setAcceptsTab(false);
        this.maxPlayers.setTooltip("How many players may be online at once (1 to 1000)");
        this.maxPlayers.setOnEnter(box -> this.setMaxPlayers());
        this.maxPlayers.setPosition(RIGHT_X + 66, 112);
        final UIButton setMax = button("Set", 40, this::setMaxPlayers);
        setMax.setPosition(RIGHT_X + 66 + 40 + 4, 111);
        this.onlineLabel = grey("", RIGHT_X, 130);

        page.add(this.whitelistBox, whitelistHelp, this.listLabel, this.list, this.remove, addLabel, this.name, add, help1, help2, help3,
            help4, maxLabel, this.maxPlayers, setMax, this.onlineLabel);
        return page;
    }

    private BasicContainer<?> messagesPage() {
        final BasicContainer<?> page = group();
        final int saveWidth = 80;

        // The MOTD the multiplayer server list shows
        final UILabel motdLabel = label("Server list MOTD", 2, 2);
        final UILabel motdHelp = grey("Two lines; & for colours (&a green, &l bold)", 100, 2);
        this.motd1 = field(PAGE_WIDTH, 14);
        this.motd2 = field(PAGE_WIDTH, 32);
        this.preview1 = label("", 2, 52);
        this.preview2 = label("", 2, 63);
        final UIButton saveMotd = button("Save MOTD", saveWidth, () -> network.sendToServer(new ServerboundServerControlPacket(
            ServerboundServerControlPacket.MOTD, this.motd1.getText() + "\n" + this.motd2.getText())));
        saveMotd.setPosition(PAGE_WIDTH - saveWidth, 51);

        // Nucleus's message in chat when a player joins
        final UILabel loginLabel = label("Login message", 2, LOGIN_Y);
        final UILabel loginHelp = grey("Shown in chat when a player joins (Nucleus)", 100, LOGIN_Y);
        for (int i = 0; i < LOGIN_LINES; i++) {
            this.loginFields[i] = field(PAGE_WIDTH, LOGIN_Y + 12 + i * 18);
        }
        final int belowFields = LOGIN_Y + 12 + LOGIN_LINES * 18 + 2;
        this.loginNote = grey("", 2, belowFields + 2);
        this.saveLogin = button("Save message", saveWidth, this::saveLogin);
        this.saveLogin.setTooltip("Saves Nucleus's motd.txt and reloads Nucleus");
        this.saveLogin.setPosition(PAGE_WIDTH - saveWidth, belowFields);

        page.add(motdLabel, motdHelp, this.motd1, this.motd2, this.preview1, this.preview2, saveMotd, loginLabel, loginHelp, this.loginNote,
            this.saveLogin);
        page.add(this.loginFields);
        return page;
    }

    private void showTab(final int tab) {
        for (int i = 0; i < this.pages.length; i++) {
            this.pages[i].setVisible(i == tab);
            this.tabButtons[i].setText(i == tab ? TextFormatting.YELLOW + TABS[i] : TABS[i]);
        }
    }

    public void update(final ClientboundServerControlPacket message) {
        this.show(message, false);
    }

    private void show(final ClientboundServerControlPacket message, final boolean opening) {
        this.data = message;
        this.updating = true;
        this.whitelistBox.setChecked(message.whitelist);
        this.updating = false;

        final ClientboundServerControlPacket.Player selected = this.list.getSelectedItem();
        this.list.setItems(message.players);
        this.list.setSelectedItem(message.players.stream()
            .filter(player -> selected != null && player.id.equals(selected.id))
            .findFirst()
            .orElse(null));
        this.listLabel.setText("Allowed players (" + message.players.size() + ")");
        this.onlineLabel.setText(message.online + " of " + message.maxPlayers + " online now");

        // Each field keeps what's being typed, except when the window opens or that value was just saved
        if (opening || message.message.startsWith("Max players")) {
            this.maxPlayers.setText(String.valueOf(message.maxPlayers));
        }
        if (opening || message.message.startsWith("MOTD")) {
            final String[] lines = message.motd.split("\n", -1);
            this.motd1.setText(lines[0]);
            this.motd2.setText(lines.length > 1 ? lines[1] : "");
        }
        if (opening || message.message.startsWith("Login message")) {
            final List<String> lines = message.loginMessage.isEmpty() ? new ArrayList<>() : Arrays.asList(message.loginMessage.split("\n", -1));
            for (int i = 0; i < LOGIN_LINES; i++) {
                this.loginFields[i].setText(i < lines.size() ? lines.get(i) : "");
            }
            this.loginExtra.clear();
            if (lines.size() > LOGIN_LINES) {
                this.loginExtra.addAll(lines.subList(LOGIN_LINES, lines.size()));
            }
        }
        for (final BasicTextBox field : this.loginFields) {
            field.setEditable(message.nucleus);
        }
        this.saveLogin.setEnabled(message.nucleus);
        this.loginNote.setText(!message.nucleus ? "Nucleus isn't installed on the server."
            : this.loginExtra.isEmpty() ? "Nucleus's motd.txt; saving reloads Nucleus."
            : "motd.txt has " + this.loginExtra.size() + " more line(s), kept as they are.");

        this.preview();
        this.status.setText(message.message.isEmpty() ? "" : (message.success ? TextFormatting.GREEN : TextFormatting.RED) + message.message);
        this.updateButtons();
    }

    private void add() {
        final String player = this.name.getText().trim();
        if (!player.isEmpty()) {
            network.sendToServer(new ServerboundServerControlPacket(ServerboundServerControlPacket.ADD, player));
            this.name.setText("");
        }
    }

    private void setMaxPlayers() {
        network.sendToServer(new ServerboundServerControlPacket(ServerboundServerControlPacket.MAX_PLAYERS, this.maxPlayers.getText()));
    }

    private void saveLogin() {
        final List<String> lines = new ArrayList<>();
        for (final BasicTextBox field : this.loginFields) {
            lines.add(field.getText());
        }
        lines.addAll(this.loginExtra);
        network.sendToServer(new ServerboundServerControlPacket(ServerboundServerControlPacket.LOGIN_MESSAGE, String.join("\n", lines)));
    }

    private void updateButtons() {
        this.remove.setEnabled(this.list.getSelectedItem() != null);
    }

    private void preview() {
        this.preview1.setText(TextFormatting.GRAY + "Preview: " + TextFormatting.RESET + colours(this.motd1.getText()));
        this.preview2.setText(TextFormatting.GRAY + "              " + TextFormatting.RESET + colours(this.motd2.getText()));
    }

    @Subscribe
    public void onValueChange(final ComponentEvent.ValueChange<?, ?> event) {
        // Sent before the control changes, so the new value comes from the event
        if (event.getComponent() == this.whitelistBox && !this.updating) {
            network.sendToServer(new ServerboundServerControlPacket(ServerboundServerControlPacket.WHITELIST,
                String.valueOf(event.getNewValue())));
        }
    }

    @Override
    public void update() {
        super.update();
        if (this.preview1 != null) {
            this.preview();
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static BasicContainer<?> group() {
        final BasicContainer<?> group = new BasicContainer<>(PAGE_WIDTH, BODY_HEIGHT - 6);
        group.setBackgroundAlpha(0);
        group.setPadding(0, 0);
        return group;
    }

    private static BasicTextBox field(final int width, final int y) {
        final BasicTextBox field = new BasicTextBox("");
        field.setSize(width, 0);
        field.setAcceptsReturn(false);
        field.setAcceptsTab(false);
        field.setPosition(0, y);
        return field;
    }

    private static String colours(final String text) {
        return AMPERSAND_CODE.matcher(text).replaceAll(String.valueOf((char) 0xA7) + "$1");
    }

    private static UILabel label(final String text, final int x, final int y) {
        final UILabel label = new UILabel(text);
        label.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).build());
        label.setPosition(x, y, Anchor.LEFT | Anchor.TOP);
        return label;
    }

    private static UILabel grey(final String text, final int x, final int y) {
        final UILabel label = new UILabel(text);
        label.setFontOptions(FontOptions.builder().color(0xA0A0A0).shadow(true).build());
        label.setPosition(x, y, Anchor.LEFT | Anchor.TOP);
        return label;
    }

    private static UIButton button(final String text, final int width, final Runnable onClick) {
        return new UIButtonBuilder()
            .text(text)
            .width(width)
            .onClick(onClick)
            .build("button.servercontrol." + text.toLowerCase().replaceAll("[^a-z]", ""));
    }

    private static final class PlayerComponent extends BasicList.ItemComponent<ClientboundServerControlPacket.Player> {

        PlayerComponent(final MalisisGui gui, final BasicList<ClientboundServerControlPacket.Player> parent,
            final ClientboundServerControlPacket.Player item) {
            super(gui, parent, item);
        }

        @Override
        protected void construct(final MalisisGui gui) {
            super.construct(gui);
            this.setSize(0, 16);

            final UILabel nameLabel = new UILabel(TextFormatting.WHITE + this.item.name);
            nameLabel.setFontOptions(FontColors.WHITE_FO);
            nameLabel.setPosition(2, 0, Anchor.MIDDLE | Anchor.LEFT);
            this.add(nameLabel);
            if (this.item.online) {
                final UILabel online = new UILabel(TextFormatting.GREEN + "online");
                online.setFontOptions(FontColors.WHITE_FO);
                online.setPosition(-2, 0, Anchor.MIDDLE | Anchor.RIGHT);
                this.add(online);
            }
        }
    }
}
