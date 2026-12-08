/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.servercontrol.client;

import com.almuradev.almura.feature.menu.InGameScreens;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ClientboundServerControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.ServerboundServerControl;
import com.almuradev.almura.feature.servercontrol.network.ServerControlMessages.WhitelistEntry;
import net.minecraft.client.Minecraft;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.attribute.item.Selection;
import org.inspirenxe.strata.api.control.attribute.text.TextInput;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.button.CheckBox;
import org.inspirenxe.strata.api.control.button.CheckState;
import org.inspirenxe.strata.api.control.collection.ListView;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.field.TextBox;
import org.inspirenxe.strata.api.control.pane.TabBar;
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

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Server Control: the whitelist and who is on it, the player limit, the server list MOTD and Nucleus's login message. The server sends it
 * all again after each change; the window then shows the change and what the server said.
 */
final class ServerControlScreen implements Screen {

    private static final float WIDTH = 400f, HEIGHT = 266f, MARGIN = 10f;
    private static final float BUTTON_HEIGHT = 16f, TAB_HEIGHT = 18f, FIELD_HEIGHT = 12f;
    // The Players page's right column, and the Messages page's login message
    private static final float RIGHT_X = 200f, LIST_TOP = 34f, LOGIN_Y = 78f, LOGIN_ROW = 16f;
    private static final int LOGIN_LINES = 5;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, GREEN = 0xFF55FF55, RED = 0xFFFF5555, YELLOW = 0xFFFFFF55;
    // Minecraft's colours for the & codes 0 to f
    private static final int[] CODE_COLORS = {0xFF000000, 0xFF0000AA, 0xFF00AA00, 0xFF00AAAA, 0xFFAA0000, 0xFFAA00AA, 0xFFFFAA00, 0xFFAAAAAA,
        0xFF555555, 0xFF5555FF, 0xFF55FF55, 0xFF55FFFF, 0xFFFF5555, 0xFFFF55FF, 0xFFFFFF55, 0xFFFFFFFF};
    private static final String[] TABS = {"Players", "Messages"};
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);

    private ClientboundServerControl data;
    // Lines of the login message past the fields, saved again as they are
    private final List<String> loginExtra = new ArrayList<>();
    private final TextBox[] loginFields = new TextBox[LOGIN_LINES];
    private final AnchorPanel[] pages = new AnchorPanel[TABS.length];
    // Set while the window shows the server's values, so the whitelist box it sets doesn't tell the server again
    private boolean updating;
    private boolean built;

    private @Nullable TabBar tabs;
    private @Nullable CheckBox whitelist;
    private @Nullable ListView<WhitelistEntry> list;
    private @Nullable Label listLabel, onlineLabel, preview1, preview2, loginNote, status;
    private @Nullable Button remove, saveLogin;
    private @Nullable TextBox name, maxPlayers, motd1, motd2;

    ServerControlScreen(final ClientboundServerControl data) {
        this.data = data;
    }

    @Override
    public Text title() {
        return Text.of("Server Control");
    }

    @Override
    public Component<?> build(final ComponentFactory factory) {
        this.tabs = factory.tabBar();
        for (final String tab : TABS) {
            this.tabs.addTab(tab);
        }
        this.tabs.select(0);
        this.tabs.onEvent(Selection.SELECTED, event -> this.showTab());

        final AnchorPanel body = factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(3f);
        this.pages[0] = this.playersPage(factory);
        this.pages[1] = this.messagesPage(factory);
        for (final AnchorPanel page : this.pages) {
            body.add(page.setAnchor(Anchor.FILL));
        }

        this.status = factory.label(Text.empty());
        final Button close = factory.button(Text.of("Close")).setSize(40f, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> this.close());

        final AnchorPanel content = factory.anchorPanel()
            .add(this.tabs.setAnchor(Anchor.TOP_LEFT).setSize(WIDTH - 6f, TAB_HEIGHT))
            .add(body.setAnchor(Anchor.FILL).setMargin(0f, TAB_HEIGHT + 4f, 0f, BUTTON_HEIGHT + 4f))
            .add(this.status.setAnchor(Anchor.BOTTOM_LEFT).setMargin(2f, 0f, 0f, 2f + (BUTTON_HEIGHT - 9f) / 2f))
            .add(close.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 0f, 2f));

        final Minecraft minecraft = Minecraft.getInstance();
        final Window window = factory.window(this.title())
            .setMovable(true)
            .setResizable(false)
            .setCollapsible(false)
            .setMaximizable(false)
            .add(content.setAnchor(Anchor.FILL))
            .setAnchor(Anchor.CENTER);
        // Keep the height even: a window centred on a half pixel draws its text fields' text half a pixel up and clips it
        window.setSize(Math.min(WIDTH, minecraft.getWindow().getGuiScaledWidth() - MARGIN),
            Math.min(HEIGHT, (float) ((minecraft.getWindow().getGuiScaledHeight() - (int) MARGIN) & ~1)));
        InGameScreens.closesScreen(window, this::close);
        this.built = true;
        this.show(this.data, true);
        this.showTab();
        return factory.anchorPanel().add(window).setAnchor(Anchor.FILL);
    }

    private AnchorPanel playersPage(final ComponentFactory factory) {
        this.whitelist = factory.checkBox(Text.of("Whitelist on").color(WHITE));
        this.whitelist.setTooltip(Text.of("Only the players listed, and operators, may join"));
        this.whitelist.onEvent(CheckBox.CHANGED, event -> {
            if (!this.updating) {
                ClientServerControl.sendServer(ServerboundServerControl.WHITELIST, String.valueOf(event.value().isChecked()));
            }
        });

        // Left column: who is on the whitelist
        this.listLabel = factory.label(Text.of("Allowed players").color(WHITE));
        this.list = factory.<WhitelistEntry>listView(entry -> row(factory, entry));
        this.list.setRowHeight(16f);
        this.list.setPlaceholder(Text.of("No one is on the whitelist").color(GREY));
        this.list.onEvent(Selection.SELECTED, event -> this.updateButtons());
        final AnchorPanel listPane = factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(2f)
            .add(this.list.setAnchor(Anchor.FILL));
        this.remove = factory.button(Text.of("Remove").color(RED)).setSize(60f, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> this.list.selected().ifPresent(entry ->
                ClientServerControl.sendServer(ServerboundServerControl.REMOVE, entry.id())));
        this.remove.setTooltip(Text.of("Takes the selected player off the whitelist"));

        // Right column: adding a player, then the player limit
        final float addWidth = 44f, nameWidth = WIDTH - 12f - RIGHT_X - addWidth - 4f;
        this.name = factory.textBox().setMaxLength(16).setPlaceholder(Text.of("Player name"));
        this.name.setSize(nameWidth, FIELD_HEIGHT);
        this.name.setTooltip(Text.of("Their Minecraft name; players who have never joined are looked up with Mojang"));
        this.name.onEvent(TextBox.SUBMITTED, event -> this.add());
        final Button add = factory.button(Text.of("Add")).setSize(addWidth, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> this.add());
        this.maxPlayers = factory.textBox().setMaxLength(4);
        this.maxPlayers.setSize(50f, FIELD_HEIGHT);
        this.maxPlayers.setTooltip(Text.of("How many players may be online at once (1 to 1000)"));
        this.maxPlayers.onEvent(TextBox.SUBMITTED, event -> this.setMaxPlayers());
        final Button setMax = factory.button(Text.of("Set")).setSize(40f, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> this.setMaxPlayers());
        this.onlineLabel = factory.label(Text.empty());

        final AnchorPanel page = factory.anchorPanel()
            .add(this.whitelist.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 2f, 0f, 0f))
            .add(grey(factory, "Only the players listed (and operators) may join", 100f, 4f))
            .add(this.listLabel.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 22f, 0f, 0f))
            .add(listPane.setAnchor(Anchor.FILL).setMargin(0f, LIST_TOP, 0f, BUTTON_HEIGHT + 4f)
                .setAlignment(HorizontalAlignment.LEFT, VerticalAlignment.STRETCH).setWidth(RIGHT_X - 10f))
            .add(this.remove.setAnchor(Anchor.BOTTOM_LEFT))
            .add(label(factory, "Add a player", RIGHT_X, 22f))
            .add(this.name.setAnchor(Anchor.TOP_LEFT).setMargin(RIGHT_X, LIST_TOP + 2f, 0f, 0f))
            .add(add.setAnchor(Anchor.TOP_LEFT).setMargin(RIGHT_X + nameWidth + 4f, LIST_TOP, 0f, 0f))
            .add(grey(factory, "Operators may join even when they aren't", RIGHT_X, 58f))
            .add(grey(factory, "listed. Turning the whitelist on doesn't", RIGHT_X, 69f))
            .add(grey(factory, "remove players already online.", RIGHT_X, 80f))
            .add(label(factory, "Max players", RIGHT_X, 104f))
            .add(this.maxPlayers.setAnchor(Anchor.TOP_LEFT).setMargin(RIGHT_X, 118f, 0f, 0f))
            .add(setMax.setAnchor(Anchor.TOP_LEFT).setMargin(RIGHT_X + 54f, 116f, 0f, 0f))
            .add(this.onlineLabel.setAnchor(Anchor.TOP_LEFT).setMargin(RIGHT_X, 140f, 0f, 0f));
        return page;
    }

    private AnchorPanel messagesPage(final ComponentFactory factory) {
        final float fieldWidth = WIDTH - 16f, saveWidth = 76f;
        this.motd1 = factory.textBox().setMaxLength(120);
        this.motd2 = factory.textBox().setMaxLength(120);
        for (final TextBox field : new TextBox[] {this.motd1, this.motd2}) {
            field.setSize(fieldWidth, FIELD_HEIGHT);
            field.onEvent(TextInput.EDITED, event -> this.preview());
        }
        this.preview1 = factory.label(Text.empty());
        this.preview2 = factory.label(Text.empty());
        final Button saveMotd = factory.button(Text.of("Save MOTD")).setSize(saveWidth, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> ClientServerControl.sendServer(ServerboundServerControl.MOTD,
                this.motd1.text() + "\n" + this.motd2.text()));
        saveMotd.setTooltip(Text.of("Shown under the server's name in the multiplayer list"));

        // Nucleus's message in chat when a player joins
        final AnchorPanel page = factory.anchorPanel()
            .add(label(factory, "Server list MOTD", 2f, 2f))
            .add(grey(factory, "Two lines; & for colours (&a green, &l bold)", 100f, 2f))
            .add(this.motd1.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 14f, 0f, 0f))
            .add(this.motd2.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 30f, 0f, 0f))
            .add(this.preview1.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 48f, 0f, 0f))
            .add(this.preview2.setAnchor(Anchor.TOP_LEFT).setMargin(2f, 59f, 0f, 0f))
            .add(saveMotd.setAnchor(Anchor.TOP_LEFT).setMargin(fieldWidth + 2f - saveWidth, 47f, 0f, 0f))
            .add(label(factory, "Login message", 2f, LOGIN_Y))
            .add(grey(factory, "Shown in chat when a player joins (Nucleus)", 100f, LOGIN_Y));
        for (int i = 0; i < LOGIN_LINES; i++) {
            final TextBox field = factory.textBox().setMaxLength(256);
            field.setSize(fieldWidth, FIELD_HEIGHT);
            this.loginFields[i] = field;
            page.add(field.setAnchor(Anchor.TOP_LEFT).setMargin(2f, LOGIN_Y + 12f + i * LOGIN_ROW, 0f, 0f));
        }
        final float belowFields = LOGIN_Y + 12f + LOGIN_LINES * LOGIN_ROW + 2f;
        this.loginNote = factory.label(Text.empty());
        this.saveLogin = factory.button(Text.of("Save message")).setSize(saveWidth, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> this.saveLogin());
        this.saveLogin.setTooltip(Text.of("Saves Nucleus's motd.txt and reloads Nucleus"));
        page.add(this.loginNote.setAnchor(Anchor.TOP_LEFT).setMargin(2f, belowFields + 4f, 0f, 0f))
            .add(this.saveLogin.setAnchor(Anchor.TOP_LEFT).setMargin(fieldWidth + 2f - saveWidth, belowFields, 0f, 0f));
        return page;
    }

    private static Component<?> row(final ComponentFactory factory, final WhitelistEntry entry) {
        final AnchorPanel row = factory.anchorPanel()
            .add(factory.label(Text.of(entry.name()).color(WHITE)).setAnchor(Anchor.MIDDLE_LEFT).setMargin(2f, 0f, 0f, 0f));
        if (entry.online()) {
            row.add(factory.label(Text.of("online").color(GREEN)).setAnchor(Anchor.MIDDLE_RIGHT).setMargin(0f, 0f, 2f, 0f));
        }
        row.setHitTestVisible(false);
        return row.setAnchor(Anchor.FILL).setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.STRETCH);
    }

    private static Label label(final ComponentFactory factory, final String text, final float x, final float y) {
        return factory.label(Text.of(text).color(WHITE)).setAnchor(Anchor.TOP_LEFT).setMargin(x, y, 0f, 0f);
    }

    private static Label grey(final ComponentFactory factory, final String text, final float x, final float y) {
        return factory.label(Text.of(text).color(GREY)).setAnchor(Anchor.TOP_LEFT).setMargin(x, y, 0f, 0f);
    }

    void update(final ClientboundServerControl message) {
        this.show(message, false);
    }

    private void show(final ClientboundServerControl message, final boolean opening) {
        this.data = message;
        if (!this.built) {
            return;
        }
        this.updating = true;
        try {
            this.whitelist.setState(message.whitelist() ? CheckState.CHECKED : CheckState.UNCHECKED);
        } finally {
            this.updating = false;
        }

        final String selected = this.list.selected().map(WhitelistEntry::id).orElse(null);
        this.list.setItems(message.players());
        message.players().stream().filter(player -> player.id().equals(selected)).findFirst().ifPresent(this.list::selectItem);
        this.listLabel.setText(Text.of("Allowed players (" + message.players().size() + ")").color(WHITE));
        this.onlineLabel.setText(Text.of(message.online() + " of " + message.maxPlayers() + " online now").color(GREY));

        // Each field keeps what's being typed, except when the window opens or that value was just saved
        if (opening || message.message().startsWith("Max players")) {
            this.maxPlayers.setText(String.valueOf(message.maxPlayers()));
        }
        if (opening || message.message().startsWith("MOTD")) {
            final String[] lines = message.motd().split("\n", -1);
            this.motd1.setText(lines[0]);
            this.motd2.setText(lines.length > 1 ? lines[1] : "");
        }
        if (opening || message.message().startsWith("Login message")) {
            final List<String> lines = message.loginMessage().isEmpty() ? List.of() : Arrays.asList(message.loginMessage().split("\n", -1));
            for (int i = 0; i < LOGIN_LINES; i++) {
                this.loginFields[i].setText(i < lines.size() ? lines.get(i) : "");
            }
            this.loginExtra.clear();
            if (lines.size() > LOGIN_LINES) {
                this.loginExtra.addAll(lines.subList(LOGIN_LINES, lines.size()));
            }
        }
        for (final TextBox field : this.loginFields) {
            field.setReadOnly(!message.nucleus());
            field.setEnabled(message.nucleus());
        }
        this.saveLogin.setEnabled(message.nucleus());
        this.loginNote.setText(Text.of(!message.nucleus() ? "Nucleus isn't installed on the server."
            : this.loginExtra.isEmpty() ? "Nucleus's motd.txt; saving reloads Nucleus."
            : "motd.txt has " + this.loginExtra.size() + " more line(s), kept as they are.").color(GREY));

        this.preview();
        this.status.setText(message.message().isEmpty() ? Text.empty() : Text.of(message.message()).color(message.success() ? GREEN : RED));
        this.updateButtons();
    }

    private void showTab() {
        final int selected = this.tabs.selectedIndex();
        for (int i = 0; i < this.pages.length; i++) {
            this.pages[i].setVisible(i == selected);
        }
    }

    private void add() {
        final String player = this.name.text().strip();
        if (!player.isEmpty()) {
            ClientServerControl.sendServer(ServerboundServerControl.ADD, player);
            this.name.setText("");
        }
    }

    private void setMaxPlayers() {
        ClientServerControl.sendServer(ServerboundServerControl.MAX_PLAYERS, this.maxPlayers.text().strip());
    }

    private void saveLogin() {
        final List<String> lines = new ArrayList<>();
        for (final TextBox field : this.loginFields) {
            lines.add(field.text());
        }
        lines.addAll(this.loginExtra);
        ClientServerControl.sendServer(ServerboundServerControl.LOGIN_MESSAGE, String.join("\n", lines));
    }

    private void updateButtons() {
        this.remove.setEnabled(this.list.selected().isPresent());
    }

    private void preview() {
        if (this.preview1 == null) {
            return;
        }
        this.preview1.setText(Text.of("Preview: ").color(GREY).append(colours(this.motd1.text())));
        this.preview2.setText(Text.of("              ").append(colours(this.motd2.text())));
    }

    /**
     * @return the text as the server list shows it: & codes as colours and styles, as Minecraft draws its section-sign codes
     */
    static Text colours(final String text) {
        final List<Text> parts = new ArrayList<>();
        int color = GREY;
        boolean bold = false, italic = false, underline = false, strikethrough = false;
        final StringBuilder run = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            final char c = text.charAt(i);
            final int code = c == '&' && i + 1 < text.length() ? "0123456789abcdefklmnor".indexOf(Character.toLowerCase(text.charAt(i + 1))) : -1;
            if (code < 0) {
                run.append(c);
                continue;
            }
            parts.add(styled(run.toString(), color, bold, italic, underline, strikethrough));
            run.setLength(0);
            i++;
            if (code < 16) {
                // A colour ends the styles before it, as in Minecraft
                color = CODE_COLORS[code];
                bold = italic = underline = strikethrough = false;
            } else {
                switch ("klmnor".charAt(code - 16)) {
                    case 'l' -> bold = true;
                    case 'm' -> strikethrough = true;
                    case 'n' -> underline = true;
                    case 'o' -> italic = true;
                    case 'r' -> {
                        color = GREY;
                        bold = italic = underline = strikethrough = false;
                    }
                    default -> {
                        // &k (obfuscated) only scrambles letters in the server list
                    }
                }
            }
        }
        parts.add(styled(run.toString(), color, bold, italic, underline, strikethrough));
        return Text.concat(parts.stream().filter(part -> !part.isEmpty()).toList());
    }

    private static Text styled(final String text, final int color, final boolean bold, final boolean italic, final boolean underline,
        final boolean strikethrough) {
        Text part = Text.of(text).color(color);
        if (bold) {
            part = part.bold();
        }
        if (italic) {
            part = part.italic();
        }
        if (underline) {
            part = part.underline();
        }
        if (strikethrough) {
            part = part.strikethrough();
        }
        return part;
    }

    private void close() {
        Minecraft.getInstance().gui.screen().onClose();
    }
}
