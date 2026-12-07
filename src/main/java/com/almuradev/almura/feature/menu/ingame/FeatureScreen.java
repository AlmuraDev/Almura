/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.menu.ingame;

import com.almuradev.almura.shared.client.ui.BottomRow;
import com.almuradev.almura.feature.accessory.client.ClientAccessoryManager;
import com.almuradev.almura.feature.bank.BankAction;
import com.almuradev.almura.feature.bank.client.ClientBankManager;
import com.almuradev.almura.feature.claim.ClientClaimManager;
import com.almuradev.almura.feature.exchange.client.ClientExchangeManager;
import com.almuradev.almura.feature.guide.ClientPageManager;
import com.almuradev.almura.feature.membership.ClientMembershipManager;
import com.almuradev.almura.feature.nick.ClientNickManager;
import com.almuradev.almura.feature.notification.history.NotificationHistoryScreen;
import com.almuradev.almura.feature.servercontrol.client.ServerControlScreen;
import com.almuradev.almura.feature.servercontrol.network.ServerboundServerControlPacket;
import com.almuradev.almura.shared.client.GuiConfig;
import com.almuradev.almura.feature.servercontrol.client.WorldControlScreen;
import com.almuradev.almura.feature.skills.client.ClientSkillsManager;
import com.almuradev.almura.feature.skills.client.gui.SkillsScreen;
import com.almuradev.almura.feature.store.client.ClientStoreManager;
import com.almuradev.almura.feature.title.ClientTitleManager;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.BasicScreen;
import net.malisis.core.client.gui.component.UIComponent;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.decoration.UIImage;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.decoration.UISeparator;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.button.builder.UIButtonBuilder;
import net.malisis.core.renderer.font.FontOptions;
import net.malisis.core.util.FontColors;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.resources.I18n;
import net.minecraft.init.Items;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.inject.Inject;

@SideOnly(Side.CLIENT)
public final class FeatureScreen extends BasicScreen {

  private int lastUpdate = 0;
  private boolean unlockMouse = true;
  private boolean isAdmin;
  private UIButton guideButton, titleButton, nicknameButton, manageExchangeButton, manageStoreButton, accessoriesButton, claimButton, membershipButton, bankingButton, skillsButton, notificationsButton;

  private World world;
  private EntityPlayerSP player;

  @Inject private static ClientExchangeManager exchangeManager;
  @Inject private static ClientPageManager guideManager;
  @Inject private static ClientNickManager nickManager;
  @Inject private static ClientTitleManager titleManager;
  @Inject private static ClientClaimManager claimManager;
  @Inject private static ClientStoreManager storeManager;
  @Inject private static ClientMembershipManager membershipManager;
  @Inject private static ClientAccessoryManager accessoryManager;
  @Inject private static ClientBankManager bankManager;
  @Inject private static ClientSkillsManager skillsManager;

  public FeatureScreen(EntityPlayerSP player, World worldIn, boolean isAdmin) {
    this.player = player;
    this.world = worldIn;
    this.isAdmin = isAdmin;
  }

  // Each section is a column of buttons under its heading
  // The sun the sky draws, for the clear weather button
  private static final ResourceLocation SUN = new ResourceLocation("textures/environment/sun.png");
  private static final int QUICK_SIZE = 22, PICTURE_SIZE = 16;
  private static final int COLUMN_WIDTH = 130, COLUMN_GAP = 8, BUTTON_WIDTH = 120, HEADING_HEIGHT = 18, BUTTON_SPACING = 18;

  @Override
  public void construct() {
    guiscreenBackground = false;
    Keyboard.enableRepeatEvents(true);

    // The server only sends skills when it runs the Skills plugin
    final boolean hasSkills = !skillsManager.getSkills().isEmpty();

    guideButton = button("Guide", "button.guide", () -> guideManager.requestGuideGUI());
    nicknameButton = button("Nicknames", "button.nickname", () -> nickManager.requestNicknameGUI());
    titleButton = button("Titles", "button.title.manage", () -> titleManager.requestManageTitlesGui());
    accessoriesButton = button("Accessories", "button.accessories", () -> accessoryManager.requestGui());
    membershipButton = button("Memberships", "button.memberships", () -> membershipManager.requestMembershipGUI());
    bankingButton = button("Banking", "button.banking", () -> bankManager.request(BankAction.OPEN, -1));
    skillsButton = button("Skills", "button.skills", () -> new SkillsScreen(this).display());
    notificationsButton = button("Notifications", "button.notifications", () -> new NotificationHistoryScreen(this).display());

    final UIButton playerClaimsButton = button("Player Claims", "button.claim.player", () -> claimManager.requestPlayerClaims());
    playerClaimsButton.setTooltip("The claims you own: where they are, what they're worth and the taxes they owe");
    final UIButton adminClaimsButton = button("Admin Claims", "button.claim.admins", () -> claimManager.requestAdminClaims());
    adminClaimsButton.setTooltip("The server's admin claims: where they are, and teleporting to them");
    claimButton = button("Claim Management", "button.claim", () -> claimManager.requestClaimGUI());
    claimButton.setTooltip("The claim you're standing in, or staking a new one");

    manageExchangeButton = button("Manage Exchanges", "button.exchange.manage", () -> exchangeManager.requestExchangeManageGui());
    manageStoreButton = button("Manage Stores", "button.stores.manage", () -> storeManager.requestStoreManage());
    final UIButton claimAdminButton = button("Claim Admin Control", "button.claim.admin", () -> claimManager.requestAdminControl());
    claimAdminButton.setTooltip("Claim prices, sizes and limits for each group");
    final UIButton serverControlButton = button("Server Control", "button.server.control", ServerControlScreen::request);
    serverControlButton.setTooltip("Whitelist, allowed players and MOTD");
    final UIButton worldControlButton = button("World Control", "button.world.control", WorldControlScreen::request);
    worldControlButton.setTooltip("The server's worlds: load them and teleport to them");

    final List<BasicContainer<?>> columns = new ArrayList<>();
    final List<UIButton> features = new ArrayList<>(Arrays.asList(guideButton, nicknameButton, titleButton, accessoriesButton,
        membershipButton, bankingButton));
    if (hasSkills) {
      features.add(skillsButton);
    }
    features.add(notificationsButton);
    columns.add(column("Almura Features", features));
    columns.add(column("Claims", isAdmin ? Arrays.asList(playerClaimsButton, adminClaimsButton, claimButton)
        : Arrays.asList(playerClaimsButton, claimButton)));
    if (isAdmin) {
      columns.add(column("Admin Options", Arrays.asList(manageExchangeButton, manageStoreButton, claimAdminButton, serverControlButton,
          worldControlButton)));
    }

    // Main Panel
    // The form keeps its own padding: its title bar is placed from it when the form is built, so changing it
    // afterwards leaves a gap at the left of the title bar. The columns are inset instead.
    final int inset = 3;
    final BasicForm form = new BasicForm(columns.size() * COLUMN_WIDTH + (columns.size() - 1) * COLUMN_GAP + 6 + inset * 2, 200, "Almura");
    for (int i = 0; i < columns.size(); i++) {
      columns.get(i).setPosition(inset + i * (COLUMN_WIDTH + COLUMN_GAP), 0, Anchor.LEFT | Anchor.TOP);
    }
    form.add(columns.toArray(new BasicContainer<?>[0]));

    // Close button
    final UIButton buttonClose = new UIButtonBuilder()
        .width(40)
        .anchor(Anchor.BOTTOM | Anchor.RIGHT)
        .text(I18n.format("almura.button.close"))
        .onClick(this::close)
        .build("button.close");

    // Administrators' quick buttons at the bottom left, for the world they're in: clear weather, and 7 in the morning
    final UIButton sunButton = new UIButtonBuilder()
        .size(QUICK_SIZE)
        .anchor(Anchor.BOTTOM | Anchor.LEFT)
        .position(0, 0)
        .image(picture(new UIImage(GuiConfig.wholeTexture(SUN))))
        .tooltip("Clears the weather in this world")
        .visible(isAdmin)
        .onClick(() -> ServerControlScreen.send(ServerboundServerControlPacket.CLEAR_WEATHER))
        .build("button.weather.clear");
    final UIButton clockButton = new UIButtonBuilder()
        .size(QUICK_SIZE)
        .anchor(Anchor.BOTTOM | Anchor.LEFT)
        .position(QUICK_SIZE + 4, 0)
        .image(picture(new UIImage(new ItemStack(Items.CLOCK))))
        .tooltip("Sets the time in this world to 7am")
        .visible(isAdmin)
        .onClick(() -> ServerControlScreen.send(ServerboundServerControlPacket.MORNING))
        .build("button.time.morning");

    // Tall enough for the longest column, with the same gap above the bottom buttons as below them
    BottomRow.fitHeight(form, isAdmin ? sunButton : buttonClose, columns.toArray(new UIComponent[0]));
    form.add(buttonClose, sunButton, clockButton);

    addToScreen(form);
  }

  private static UIImage picture(final UIImage image) {
    image.setSize(PICTURE_SIZE, PICTURE_SIZE);
    return image;
  }

  private static UIButton button(final String text, final String id, final Runnable onClick) {
    return new UIButtonBuilder()
        .width(BUTTON_WIDTH)
        .anchor(Anchor.TOP | Anchor.CENTER)
        .text(text)
        .onClick(onClick)
        .build(id);
  }

  /**
   * A section of the menu: its heading, a line under it, and its buttons below one another.
   */
  private BasicContainer<?> column(final String heading, final List<UIButton> buttons) {
    final BasicContainer<?> column = new BasicContainer<>(COLUMN_WIDTH, HEADING_HEIGHT + buttons.size() * BUTTON_SPACING);
    column.setBackgroundAlpha(0);
    column.setPadding(0, 0);

    final UILabel label = new UILabel(heading);
    label.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(true).scale(1.1F).build());
    label.setPosition(0, 0, Anchor.TOP | Anchor.CENTER);
    final UISeparator separator = new UISeparator(false);
    separator.setSize(COLUMN_WIDTH - 6, 1);
    separator.setPosition(0, 12, Anchor.TOP | Anchor.CENTER);
    column.add(label, separator);

    int y = HEADING_HEIGHT;
    for (final UIButton button : buttons) {
      button.setPosition(0, y, Anchor.TOP | Anchor.CENTER);
      column.add(button);
      y += BUTTON_SPACING;
    }
    return column;
  }

  @Override
  public void update() {
    super.update();
    if (unlockMouse && this.lastUpdate == 25) {
      Mouse.setGrabbed(false); // Force the mouse to be visible even though Mouse.isGrabbed() is false.  //#BugsUnited.
      unlockMouse = false; // Only unlock once per session.
    }

    if (++this.lastUpdate > 100) {}
  }

  @Override
  protected void keyTyped(char keyChar, int keyCode) {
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

