/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.menu.ingame;

import com.almuradev.almura.feature.accessory.client.ClientAccessories;
import com.almuradev.almura.feature.bank.client.ClientBank;
import com.almuradev.almura.feature.claim.client.ClientClaims;
import com.almuradev.almura.feature.claim.client.ClientPlayerClaims;
import com.almuradev.almura.feature.exchange.client.ClientExchange;
import com.almuradev.almura.feature.guide.client.ClientGuide;
import com.almuradev.almura.feature.membership.client.ClientMemberships;
import com.almuradev.almura.feature.menu.InGameScreens;
import com.almuradev.almura.feature.nick.client.ClientNicks;
import com.almuradev.almura.feature.servercontrol.client.ClientServerControl;
import com.almuradev.almura.feature.notification.history.NotificationHistoryScreen;
import com.almuradev.almura.feature.skills.client.ClientSkills;
import com.almuradev.almura.feature.skills.client.SkillsScreen;
import com.almuradev.almura.feature.store.client.ClientStore;
import com.almuradev.almura.feature.title.client.ClientTitles;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.window.Window;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.layout.HorizontalAlignment;
import org.inspirenxe.strata.api.layout.Orientation;
import org.inspirenxe.strata.api.layout.StackPanel;
import org.inspirenxe.strata.api.layout.VerticalAlignment;
import org.inspirenxe.strata.api.screen.Screen;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.minecraft.MinecraftVisuals;

import java.util.ArrayList;
import java.util.List;

/**
 * The Almura Features window, as 3.5's: its buttons in columns under headings, Almura Features (Skills only where the server runs skills),
 * Claims (Admin Claims for administrators) and, for administrators, Admin Options, with Close in the bottom right and the administrators'
 * quick buttons for the world they're in (clear weather, 7 in the morning) in the bottom left.
 */
final class FeaturesScreen implements Screen {

    private static final float COLUMN_WIDTH = 130f, COLUMN_GAP = 8f, BUTTON_WIDTH = 120f, CLOSE_WIDTH = 40f, BUTTON_HEIGHT = 16f;
    private static final float BUTTON_GAP = 2f, SECTION_GAP = 4f, QUICK_SIZE = 22f, PICTURE_SIZE = 16f, PADDING = 6f;

    private final boolean admin;

    FeaturesScreen(final boolean admin) {
        this.admin = admin;
    }

    @Override
    public Text title() {
        return Text.of("Almura");
    }

    @Override
    public Component<?> build(final ComponentFactory factory) {
        final List<Button> features = new ArrayList<>(List.of(
            button(factory, "Guide", null, ClientGuide::requestOpen),
            button(factory, "Nicknames", null, ClientNicks::requestOpen),
            button(factory, "Titles", null, ClientTitles::requestOpen),
            button(factory, "Accessories", null, ClientAccessories::requestOpen),
            button(factory, "Memberships", null, ClientMemberships::requestOpen),
            button(factory, "Banking", null, ClientBank::requestOpen)));
        // The server only sends skills when it runs the Skills plugin
        if (!ClientSkills.skills().isEmpty()) {
            features.add(button(factory, "Skills", null, () -> InGameScreens.open(new SkillsScreen(), Minecraft.getInstance().gui.screen())));
        }
        // What the player was sent, over this menu
        features.add(button(factory, "Notifications", null,
            () -> InGameScreens.open(new NotificationHistoryScreen(), Minecraft.getInstance().gui.screen())));

        final List<Button> claims = new ArrayList<>();
        claims.add(button(factory, "Player Claims", "The claims you own: where they are, what they're worth and the taxes they owe",
            ClientPlayerClaims::requestPlayerClaims));
        if (this.admin) {
            claims.add(button(factory, "Admin Claims", "The server's admin claims: where they are, and teleporting to them",
                ClientPlayerClaims::requestAdminClaims));
        }
        claims.add(button(factory, "Claim Management", "The claim you're standing in, or staking a new one", ClientClaims::requestOpen));

        final StackPanel columns = factory.stackPanel(Orientation.HORIZONTAL).setSpacing(COLUMN_GAP)
            .add(column(factory, "Almura Features", features))
            .add(column(factory, "Claims", claims));
        int count = 2;
        if (this.admin) {
            columns.add(column(factory, "Admin Options", List.of(
                button(factory, "Manage Exchanges", null, ClientExchange::requestManage),
                button(factory, "Manage Stores", null, ClientStore::requestManage),
                button(factory, "Claim Admin Control", "Claim prices, sizes and limits for each group", ClientClaims::requestAdmin),
                button(factory, "Server Control", "Whitelist, allowed players and MOTD", ClientServerControl::requestServerControl),
                button(factory, "World Control", "The server's worlds: load them and teleport to them", ClientServerControl::requestWorldControl))));
            count++;
        }

        final Button close = factory.button(Text.translatable("almura.button.close"))
            .setSize(CLOSE_WIDTH, BUTTON_HEIGHT)
            .onEvent(Button.PRESSED, event -> Minecraft.getInstance().gui.screen().onClose());
        // The bottom row: Close on the right; for administrators the quick buttons for the world they're in on the left
        final AnchorPanel bottom = factory.anchorPanel().add(close.setAnchor(Anchor.BOTTOM_RIGHT));
        if (this.admin) {
            bottom.add(quick(factory, new ItemStack(Items.SUNFLOWER), "Clears the weather in this world", ClientServerControl::clearWeather)
                    .setAnchor(Anchor.BOTTOM_LEFT))
                .add(quick(factory, new ItemStack(Items.CLOCK), "Sets the time in this world to 7am", ClientServerControl::morning)
                    .setAnchor(Anchor.BOTTOM_LEFT).setMargin(QUICK_SIZE + 4f, 0f, 0f, 0f));
        }
        bottom.setHeight(this.admin ? QUICK_SIZE : BUTTON_HEIGHT);

        final StackPanel content = factory.stackPanel().setSpacing(SECTION_GAP)
            .add(centred(columns))
            .add(stretched(bottom).setMargin(0f, SECTION_GAP, 0f, 0f));

        final Window window = factory.window(this.title())
            .setMovable(true)
            .setResizable(false)
            .setCollapsible(false)
            .setMaximizable(false)
            .add(stretched(content))
            .setWidth(count * COLUMN_WIDTH + (count - 1) * COLUMN_GAP + PADDING * 2)
            .setAnchor(Anchor.CENTER);
        // Its x closes the menu, as Close does
        InGameScreens.closesScreen(window);
        return factory.anchorPanel().add(window).setAnchor(Anchor.FILL);
    }

    /**
     * A section of the menu: its heading, a line under it, and its buttons below one another.
     */
    private static StackPanel column(final ComponentFactory factory, final String heading, final List<Button> buttons) {
        final StackPanel column = factory.stackPanel().setSpacing(BUTTON_GAP)
            .add(centred(factory.label(heading).setTextScale(1.1f)))
            .add(stretched(factory.separator()).setMargin(3f, 0f, 3f, SECTION_GAP - BUTTON_GAP));
        for (final Button button : buttons) {
            column.add(centred(button));
        }
        column.setWidth(COLUMN_WIDTH);
        column.setAlignment(HorizontalAlignment.LEFT, VerticalAlignment.TOP);
        return column;
    }

    private static Button button(final ComponentFactory factory, final String text, final String tooltip, final Runnable press) {
        final Button button = factory.button(Text.of(text)).setSize(BUTTON_WIDTH, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> press.run());
        if (tooltip != null) {
            button.setTooltip(Text.of(tooltip));
        }
        return button;
    }

    private static Button quick(final ComponentFactory factory, final ItemStack picture, final String tooltip, final Runnable press) {
        return factory.button(Text.empty())
            .setIcon(MinecraftVisuals.item(picture))
            .setIconSize(PICTURE_SIZE, PICTURE_SIZE)
            .setSize(QUICK_SIZE, QUICK_SIZE)
            .setTooltip(Text.of(tooltip))
            .onEvent(Button.PRESSED, event -> press.run());
    }

    private static <C extends Component<C>> C centred(final C component) {
        component.setAlignment(HorizontalAlignment.CENTER, VerticalAlignment.TOP);
        return component;
    }

    private static <C extends Component<C>> C stretched(final C component) {
        component.setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP);
        return component;
    }
}
