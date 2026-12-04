/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.hud;

import com.almuradev.almura.Almura;
import com.almuradev.almura.core.client.config.AlmuraClientConfig;
import com.almuradev.almura.feature.claim.client.ClientClaims;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import com.almuradev.almura.feature.notification.PopupNotification;
import com.almuradev.almura.feature.notification.client.ClientNotifications;
import com.almuradev.almura.feature.skills.SkillEntry;
import com.almuradev.almura.feature.skills.client.ClientSkills;
import com.almuradev.almura.shared.WorldNames;
import com.mojang.authlib.GameProfile;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.display.Image;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.geometry.Rect;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.layout.HorizontalAlignment;
import org.inspirenxe.strata.api.layout.Orientation;
import org.inspirenxe.strata.api.layout.StackPanel;
import org.inspirenxe.strata.api.layout.VerticalAlignment;
import org.inspirenxe.strata.api.screen.Screen;
import org.inspirenxe.strata.api.text.Text;
import org.inspirenxe.strata.api.text.TextStyle;
import org.inspirenxe.strata.api.theme.SpriteId;
import org.inspirenxe.strata.minecraft.MinecraftText;
import org.inspirenxe.strata.minecraft.MinecraftVisuals;
import org.jspecify.annotations.Nullable;

import java.text.DecimalFormat;
import java.util.ArrayList;
import java.util.List;

/**
 * Almura's in-game HUD ("Origin"), as on 1.12: the player in the top left (face, name, level, and bars for experience, health, armour,
 * hunger, stamina, air and the mount's health, in place of vanilla's), the compass at the top middle, and where the player is with the
 * frame rate and the server's ticks per second in the top right. Refreshed from the game every frame by {@link Huds}.
 */
final class OriginHud implements Screen {

    // The panels and the experience orb, drawn in the 1.12 HUD's look
    private static final SpriteId PANEL = SpriteId.of(Almura.ID, "hud/panel");
    private static final SpriteId XP_ORB = SpriteId.of(Almura.ID, "hud/xp_orb");
    private static final SpriteId STAMINA = SpriteId.of(Almura.ID, "hud/stamina");
    // 3.5's generic avatar, beside the player count
    private static final SpriteId PLAYER_COUNT = SpriteId.of(Almura.ID, "hud/player_count");
    private static final SpriteId HEART_BACK = SpriteId.of("minecraft", "hud/heart/container");
    private static final SpriteId HEART = SpriteId.of("minecraft", "hud/heart/full");
    private static final SpriteId ARMOR = SpriteId.of("minecraft", "hud/armor_full");
    private static final SpriteId FOOD_BACK = SpriteId.of("minecraft", "hud/food_empty");
    private static final SpriteId FOOD = SpriteId.of("minecraft", "hud/food_full");
    private static final SpriteId AIR = SpriteId.of("minecraft", "hud/air");
    private static final SpriteId MOUNT = SpriteId.of("minecraft", "hud/heart/vehicle_full");

    // The top right panel's lines: 1 apart (10 from line to line), and its text 2 further in from the sides, as on 1.12
    private static final float DETAILS_LINE = 9f, DETAILS_LINE_GAP = 1f, DETAILS_INSET = 2f;
    private static final float USER_WIDTH = 124f, PADDING = 3f, AVATAR = 16f, COMPASS_MIN_WIDTH = 50f, COMPASS_MARGIN = 7f;
    private static final int WHITE = 0xFFFFFFFF, GOLD = 0xFFFFAA00, GRAY = 0xFFAAAAAA, DARK_GRAY = 0xFF555555, GREEN = 0xFF55FF55,
        YELLOW = 0xFFFFFF55, RED = 0xFFFF5555, BLUE = 0xFF5555FF, DARK_AQUA = 0xFF00AAAA, DARK_PURPLE = 0xFFAA00AA,
        LIGHT_PURPLE = 0xFFFF55FF;
    private static final String COMPASS = "S.......W.......N.......E.......";
    private static final DecimalFormat COORDINATE = new DecimalFormat("0.##"), TPS = new DecimalFormat("0.0");


    // The skills panel's rows: name and level on a line, a thin bar under them; gaps as on 1.12
    private static final float SKILL_BAR_HEIGHT = 4f, SKILL_ROW_GAP = 3f, SKILL_TEXT_INSET = 2f, SKILL_NAME_GAP = 6f;
    private static final SpriteId WHITE_SPRITE = SpriteId.of(Almura.ID, "theme/white");
    private static final int TRACK = 0xB4000000;
    // The debug panels' gap from the panels above them, and a row of vanilla's effect icons (24 and a gap)
    private static final float DEBUG_GAP = 1f, EFFECT_ROW = 26f;

    private @Nullable ComponentFactory factory;
    private @Nullable AnchorPanel userPanel, worldPanel, detailsPanel, skillsPanel;
    private @Nullable StackPanel skillRows;
    private @Nullable PlayerListPanel playerList;
    private @Nullable InformationDebugPanel debugInformation;
    private @Nullable LookingDebugPanel debugLooking;
    private @Nullable AnchorPanel notificationPanel;
    private @Nullable Label notificationTitle, notificationMessage;
    private @Nullable PopupNotification shownNotification;
    private @Nullable ClientboundData shownClaim;
    // The skills the panel shows, and each one's bar and fill
    private List<SkillEntry> shownSkills = List.of();
    private final List<AnchorPanel> skillBars = new ArrayList<>();
    private final List<Image> skillFills = new ArrayList<>();
    // Every panel's background, which the opacity setting applies to (the text stays as it is)
    private final List<Image> backgrounds = new ArrayList<>();
    private float shownOpacity = -1f;
    private @Nullable Image avatar;
    private @Nullable GameProfile avatarProfile;
    private @Nullable Label name, level, money, worldName, claimName, compass, x, y, z, performance;
    private @Nullable HudBar experience, health, armor, hunger, stamina, air, mount;
    private @Nullable Image clock, playerCountIcon;
    private @Nullable Label playerCount;

    @Override
    public Component<?> build(final ComponentFactory factory) {
        final float inner = USER_WIDTH - PADDING * 2f;

        // The player: face, name and level, then the bars
        this.avatar = factory.image();
        this.avatar.setImageSize(AVATAR, AVATAR).setSize(AVATAR, AVATAR);
        // As 1.12 drew them, without a shadow
        this.name = plain(factory.label(""));
        this.level = plain(factory.label("").setTextScale(0.7f));
        final StackPanel nameAndLevel = factory.stackPanel().add(this.name).add(this.level);
        final StackPanel face = factory.stackPanel(Orientation.HORIZONTAL).setSpacing(3f).add(this.avatar).add(nameAndLevel);
        // The player's money, from a server with an economy: gold, small, at the right of the level's row, as on 1.12
        this.money = plain(factory.label("").setTextScale(0.7f));
        this.money.setVisible(false);
        final AnchorPanel header = factory.anchorPanel()
            .add(face.setAnchor(Anchor.TOP_LEFT))
            .add(this.money.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 1f, 0f));
        header.setHeight(AVATAR);

        this.experience = new HudBar(factory, inner, 0xFF009600, null, XP_ORB);
        this.health = new HudBar(factory, inner, 0xFFBB1313, HEART_BACK, HEART);
        this.armor = new HudBar(factory, inner, 0xFF66676D, null, ARMOR);
        this.hunger = new HudBar(factory, inner, 0xFF89592F, FOOD_BACK, FOOD);
        this.stamina = new HudBar(factory, inner, 0xFF0094FF, null, STAMINA);
        this.air = new HudBar(factory, inner, 0xFF0094FF, null, AIR);
        this.mount = new HudBar(factory, inner, 0xFFEF7E4A, null, MOUNT);
        final StackPanel user = factory.stackPanel().setSpacing(1f)
            .add(header.setMargin(0f, 0f, 0f, 2f).setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP))
            .add(this.experience.component())
            .add(this.health.component())
            .add(this.armor.component())
            .add(this.hunger.component())
            .add(this.stamina.component())
            .add(this.air.component())
            .add(this.mount.component());
        this.userPanel = panel(factory, user);
        this.userPanel.setWidth(USER_WIDTH);
        this.userPanel.setAnchor(Anchor.TOP_LEFT);

        // The world's name and the claim the player stands in (with GriefDefender) over the compass, at the top middle
        this.worldName = plain(factory.label(""));
        this.claimName = plain(factory.label(""));
        this.claimName.setVisible(false);
        this.compass = plain(factory.label(""));
        final StackPanel world = factory.stackPanel().setSpacing(2f)
            .add(this.worldName.setAlignment(HorizontalAlignment.CENTER, VerticalAlignment.TOP))
            .add(this.claimName.setAlignment(HorizontalAlignment.CENTER, VerticalAlignment.TOP))
            .add(this.compass.setAlignment(HorizontalAlignment.CENTER, VerticalAlignment.TOP));
        this.worldPanel = panel(factory, world);
        // Further in at the sides than the other panels, as on 1.12
        world.setMargin(PADDING + COMPASS_MARGIN, PADDING, PADDING + COMPASS_MARGIN, PADDING);
        this.worldPanel.setMinSize(COMPASS_MIN_WIDTH, 0f);
        this.worldPanel.setAnchor(Anchor.TOP_CENTER);

        // The skills the player chose to show, in the bottom right
        this.skillRows = factory.stackPanel().setSpacing(SKILL_ROW_GAP);
        this.skillsPanel = panel(factory, this.skillRows);
        this.skillRows.setMargin(PADDING + SKILL_TEXT_INSET, PADDING, PADDING + SKILL_TEXT_INSET, PADDING);
        this.skillsPanel.setMinSize(USER_WIDTH, 0f);
        this.skillsPanel.setAnchor(Anchor.BOTTOM_RIGHT);
        this.skillsPanel.setVisible(false);
        this.factory = factory;

        // Where the player is, the frame rate and the server's speed, with the clock, in the top right: as 1.12 drew them, without a
        // shadow, a line each, 10 apart
        this.x = plain(factory.label(""));
        this.y = plain(factory.label(""));
        this.z = plain(factory.label(""));
        this.performance = plain(factory.label(""));
        final StackPanel coordinates = factory.stackPanel().setSpacing(DETAILS_LINE_GAP)
            .add(this.x).add(this.y).add(this.z);
        this.clock = factory.image();
        this.clock.setImageSize(16f, 16f).setSize(16f, 16f);
        // Players online and the server's most, with 3.5's avatar, left of the clock: on a server, or in a world opened to LAN
        this.playerCount = plain(factory.label(""));
        this.playerCountIcon = factory.image(PLAYER_COUNT).setImageSize(16f, 16f).setScaling(Image.Scaling.FIT);
        this.playerCountIcon.setSize(16f, 16f);
        final StackPanel icons = factory.stackPanel(Orientation.HORIZONTAL).setSpacing(2f)
            .add(this.playerCount.setAlignment(HorizontalAlignment.RIGHT, VerticalAlignment.MIDDLE))
            .add(this.playerCountIcon.setAlignment(HorizontalAlignment.RIGHT, VerticalAlignment.TOP).setMargin(0f, 0f, 4f, 0f))
            .add(this.clock.setAlignment(HorizontalAlignment.RIGHT, VerticalAlignment.TOP));
        // The coordinates with the icons in the top right corner over them, as 1.12 drew them, as wide as the lines below make the
        // panel (the icons don't widen it): three lines of 9 with a gap between each
        final AnchorPanel top = factory.anchorPanel()
            .add(coordinates.setAnchor(Anchor.TOP_LEFT))
            .add(icons.setAnchor(Anchor.TOP_RIGHT));
        top.setHeight(3f * DETAILS_LINE + 2f * DETAILS_LINE_GAP);
        final StackPanel details = factory.stackPanel().setSpacing(DETAILS_LINE_GAP)
            .add(top.setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP))
            .add(this.performance);
        this.detailsPanel = panel(factory, details);
        // Further in than the other panels, as on 1.12
        details.setMargin(PADDING + DETAILS_INSET, PADDING + 1f, PADDING + DETAILS_INSET, PADDING + 1f);
        this.detailsPanel.setAnchor(Anchor.TOP_RIGHT);

        // The player list (held Tab), below the panel at the top middle
        this.playerList = PlayerListPanel.create(factory, content -> panel(factory, content));

        // A notification from the server, in place of the world panel while it shows: a red title over the message
        this.notificationTitle = factory.label("");
        this.notificationMessage = factory.label("");
        final StackPanel notification = factory.stackPanel().setSpacing(4f)
            .add(this.notificationTitle.setAlignment(HorizontalAlignment.CENTER, VerticalAlignment.TOP))
            .add(this.notificationMessage.setAlignment(HorizontalAlignment.CENTER, VerticalAlignment.TOP));
        this.notificationPanel = panel(factory, notification);
        notification.setMargin(PADDING + 5f, PADDING, PADDING + 5f, PADDING);
        this.notificationPanel.setAnchor(Anchor.TOP_CENTER);
        this.notificationPanel.setOpacity(0f);

        // The debug panels while the debug screen (F3) is open: what is looked at under the player, the game's details under the top right
        this.debugLooking = new LookingDebugPanel(factory, content -> panel(factory, content));
        this.debugLooking.component().setAnchor(Anchor.TOP_LEFT);
        this.debugInformation = new InformationDebugPanel(factory, content -> panel(factory, content));
        this.debugInformation.component().setAnchor(Anchor.TOP_RIGHT);

        return factory.anchorPanel().add(this.userPanel).add(this.worldPanel).add(this.detailsPanel).add(this.skillsPanel)
            .add(this.debugLooking.component()).add(this.debugInformation.component())
            .add(this.playerList.component()).add(this.notificationPanel)
            .setAnchor(Anchor.FILL);
    }

    /**
     * A HUD panel: the dark tile 1.12's panels had behind its content.
     */
    private AnchorPanel panel(final ComponentFactory factory, final Component<?> content) {
        final Image background = factory.image(PANEL).setImageSize(1f, 1f).setScaling(Image.Scaling.STRETCH);
        this.backgrounds.add(background);
        return factory.anchorPanel()
            .add(background.setAnchor(Anchor.FILL))
            .add(content.setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP).setMargin(PADDING));
    }

    private static Label plain(final Label label) {
        return label.setStyle(TextStyle.DEFAULT.withShadow(false));
    }

    /**
     * Shows the game as it is now; called each frame before drawing.
     */
    void refresh() {
        final LocalPlayer player = Minecraft.getInstance().player;
        if (player == null || this.name == null) {
            return;
        }
        this.refreshSettings();
        this.refreshUser(player);
        this.refreshWorldName(player);
        this.refreshCompass(player);
        this.refreshDetails();
        this.refreshSkills();
        this.playerList.refresh(Minecraft.getInstance().options.keyPlayerList.isDown(), this.worldPanelBottom() + 1f);
        this.refreshNotification();
        this.refreshDebug(player);
    }

    /**
     * The debug panels, while the debug screen (F3) is open: below the player's panel, and below the top right panel and the effects vanilla
     * draws under it, as on 1.12.
     */
    private void refreshDebug(final LocalPlayer player) {
        final boolean shown = Minecraft.getInstance().debugEntries.isOverlayVisible() && AlmuraClientConfig.get(AlmuraClientConfig.ENHANCED_DEBUG);
        this.debugLooking.refresh(shown);
        this.debugLooking.component().setMargin(0f, bottom(this.userPanel) + DEBUG_GAP, 0f, 0f);
        this.debugInformation.refresh(shown);
        this.debugInformation.component().setMargin(0f, this.detailsPanelBottom() + DEBUG_GAP + effectsHeight(player), 0f, 0f);
    }

    /**
     * @return How far down vanilla's effect icons reach below the top right panel: a row of good ones, the bad ones a row lower
     */
    private static float effectsHeight(final LocalPlayer player) {
        boolean beneficial = false, harmful = false;
        for (final MobEffectInstance effect : player.getActiveEffects()) {
            if (effect.showIcon()) {
                if (effect.getEffect().value().isBeneficial()) {
                    beneficial = true;
                } else {
                    harmful = true;
                }
            }
        }
        return harmful ? EFFECT_ROW * 2f : beneficial ? EFFECT_ROW : 0f;
    }

    /**
     * The player's settings: which panels show, the numbers on the bars, and how opaque the panels are.
     */
    private void refreshSettings() {
        this.worldPanel.setVisible(AlmuraClientConfig.get(AlmuraClientConfig.DISPLAY_WORLD_COMPASS_WIDGET));
        this.detailsPanel.setVisible(AlmuraClientConfig.get(AlmuraClientConfig.DISPLAY_LOCATION_WIDGET));
        this.performance.setVisible(AlmuraClientConfig.get(AlmuraClientConfig.DISPLAY_PERFORMANCE_STATS));
        final boolean numbers = AlmuraClientConfig.get(AlmuraClientConfig.DISPLAY_NUMERIC_HUD_VALUES);
        for (final HudBar bar : List.of(this.experience, this.health, this.armor, this.hunger, this.stamina, this.air, this.mount)) {
            bar.setNumbersVisible(numbers);
        }
        final float opacity = AlmuraClientConfig.get(AlmuraClientConfig.ORIGIN_HUD_OPACITY) / 255f;
        if (opacity != this.shownOpacity) {
            this.shownOpacity = opacity;
            this.backgrounds.forEach(background -> background.setOpacity(opacity));
        }
    }

    /**
     * Fades a notification in over the world panel while one shows, and back out after, at 1.12's rates (per frame, as 1.12's were).
     */
    private void refreshNotification() {
        final PopupNotification notification = ClientNotifications.current();
        if (notification != null) {
            if (notification != this.shownNotification) {
                this.shownNotification = notification;
                // Red unless the title says otherwise, white unless the message does
                this.notificationTitle.setText(MinecraftText.of("§c" + notification.title()));
                this.notificationMessage.setText(MinecraftText.of("§f" + notification.message()));
            }
            this.notificationPanel.setOpacity(Math.min(1f, this.notificationPanel.opacity() + 5f / 255f));
            this.worldPanel.setOpacity(Math.max(0f, this.worldPanel.opacity() - 20f / 255f));
        } else {
            this.notificationPanel.setOpacity(Math.max(0f, this.notificationPanel.opacity() - 2f / 255f));
            this.worldPanel.setOpacity(Math.min(1f, this.worldPanel.opacity() + 2f / 255f));
        }
        this.notificationPanel.setVisible(this.notificationPanel.opacity() > 0f);
    }

    /**
     * @return Whether the player list took a mouse wheel scroll (it shows and is taller than fits)
     */
    boolean scrollPlayerList(final double notches) {
        return this.playerList != null && this.playerList.scroll(notches);
    }

    /**
     * The world's name over the compass, as Almura's server tells it; until it does, playing on this computer, the save's name in the
     * overworld and the dimension's elsewhere.
     */
    private void refreshWorldName(final LocalPlayer player) {
        final IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        final String sent = ServerHudData.worldName();
        final String name = sent != null ? sent : server == null ? "" : worldName(server, player.level().dimension());
        this.worldName.setVisible(!name.isEmpty());
        this.worldName.setText(Text.of(name).color(WHITE));
        this.refreshClaimName();
    }

    /**
     * The claim the player stands in, under the world's name, coloured by its kind as 3.5 did; only shown when the server has
     * GriefDefender.
     */
    private void refreshClaimName() {
        final ClientboundData claim = ClientClaims.data();
        if (claim.kind() == ClientboundData.NONE) {
            this.claimName.setVisible(false);
            return;
        }
        this.claimName.setVisible(true);
        if (claim.equals(this.shownClaim)) {
            return;
        }
        this.shownClaim = claim;
        // A wilderness with a name of its own (3.5's "Server Protected Area") shows it
        final Text text = claim.wilderness() ? claim.name().isEmpty() ? Text.of("Wilderness").color(GREEN) : Text.of(claim.name()).color(GRAY)
            : claim.name().isEmpty() ? Text.of("claim name not set").color(LIGHT_PURPLE)
            : switch (claim.kind()) {
                case ClientboundData.TOWN -> Text.of(claim.name()).color(YELLOW);
                case ClientboundData.ADMIN -> Text.of(claim.name()).color(BLUE);
                case ClientboundData.BASIC -> Text.of(claim.name()).color(DARK_AQUA);
                case ClientboundData.SUBDIVISION -> Text.of(claim.name()).color(DARK_PURPLE);
                default -> Text.of(claim.name()).color(GRAY);
            };
        this.claimName.setText(text);
    }

    /**
     * A world's name, playing on this computer: the save's name for the overworld, the dimension's otherwise ("The Nether").
     */
    static String worldName(final IntegratedServer server, final ResourceKey<Level> dimension) {
        return WorldNames.of(server, dimension);
    }


    /**
     * The skills the player chose to show: the rows are made again only when that list changes, the bars filled every frame.
     */
    private void refreshSkills() {
        final List<SkillEntry> skills = ClientSkills.hudSkills();
        if (!skills.equals(this.shownSkills)) {
            this.shownSkills = skills;
            this.skillRows.clear();
            this.skillBars.clear();
            this.skillFills.clear();
            for (final SkillEntry skill : skills) {
                this.skillRows.add(this.skillRow(skill));
            }
            this.skillsPanel.setVisible(!skills.isEmpty());
        }
        for (int i = 0; i < skills.size(); i++) {
            // The fill's width from the bar's as last laid out
            final float width = Math.max(0f, this.skillBars.get(i).bounds().width() - 2f);
            final float filled = width * skills.get(i).levelProgress();
            this.skillFills.get(i).setWidth(filled).setVisible(filled > 0f);
        }
    }

    private Component<?> skillRow(final SkillEntry skill) {
        final ComponentFactory factory = this.factory;
        final Label name = factory.label(MinecraftText.of(skill.name()));
        final Label level = factory.label(Text.concat(Text.of("Lv. " + skill.level()).color(WHITE), Text.of(" / " + skill.maxLevel()).color(GRAY)));
        // Name and level side by side, at least the gap between them and as much more as the panel is wider
        final StackPanel line = factory.stackPanel(Orientation.HORIZONTAL)
            .add(name)
            .add(factory.spacer(SKILL_NAME_GAP, 0f), 1f)
            .add(level);

        final Image track = factory.image(WHITE_SPRITE).setTint(TRACK).setScaling(Image.Scaling.STRETCH).setImageSize(1f, 1f);
        final Image fill = factory.image(WHITE_SPRITE).setTint(0xFF000000 | skill.color()).setScaling(Image.Scaling.STRETCH)
            .setImageSize(1f, 1f);
        fill.setHeight(SKILL_BAR_HEIGHT - 2f);
        final AnchorPanel bar = factory.anchorPanel()
            .add(track.setAnchor(Anchor.FILL))
            .add(fill.setAnchor(Anchor.MIDDLE_LEFT).setMargin(1f, 0f, 0f, 0f));
        bar.setHeight(SKILL_BAR_HEIGHT);
        this.skillBars.add(bar);
        this.skillFills.add(fill);

        // Across the whole panel: as wide as the widest row's name and level
        return factory.stackPanel().setSpacing(1f)
            .add(line.setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP))
            .add(bar.setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP))
            .setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP);
    }

    private void refreshUser(final LocalPlayer player) {
        final GameProfile profile = player.getGameProfile();
        if (profile != this.avatarProfile) {
            this.avatarProfile = profile;
            this.avatar.setVisual(MinecraftVisuals.playerFace(profile));
        }
        this.name.setText(Text.of(player.getDisplayName().getString()).color(WHITE));
        this.level.setText(Text.of("Lv. " + player.experienceLevel).color(WHITE));
        final String money = ServerHudData.money();
        this.money.setVisible(money != null);
        if (money != null) {
            this.money.setText(Text.of(money).color(GOLD));
        }

        final int needed = player.getXpNeededForNextLevel();
        this.experience.set((int) (player.experienceProgress * needed), needed);
        this.health.set(player.getHealth(), player.getMaxHealth());

        // Armour as the durability left in what is worn, as 1.12 showed it
        int most = 0, left = 0;
        for (final EquipmentSlot slot : EquipmentSlot.values()) {
            if (slot.getType() != EquipmentSlot.Type.HUMANOID_ARMOR) {
                continue;
            }
            final ItemStack stack = player.getItemBySlot(slot);
            if (stack.isDamageableItem()) {
                most += stack.getMaxDamage();
                left += stack.getMaxDamage() - stack.getDamageValue();
            }
        }
        // Always shown, as on 1.12: 0/0 without armor
        this.armor.set(left, most);

        this.hunger.set(player.getFoodData().getFoodLevel(), 20f);
        // Stamina: the food's saturation, while there is any
        final float saturation = player.getFoodData().getSaturationLevel();
        this.stamina.setVisible(saturation > 0f);
        this.stamina.set(saturation, 20f);

        this.air.setVisible(player.isUnderWater());
        this.air.set(Math.max(player.getAirSupply(), 0), player.getMaxAirSupply());

        final Entity vehicle = player.getVehicle();
        this.mount.setVisible(vehicle instanceof LivingEntity);
        if (vehicle instanceof final LivingEntity living) {
            this.mount.set(living.getHealth(), living.getMaxHealth());
        }
    }

    /**
     * The compass: the 16 points either side of where the player faces, brightest in the middle.
     */
    private void refreshCompass(final LocalPlayer player) {
        final int position = (int) ((((player.getYRot() + 5.25) % 360 + 360) % 360) / 360 * 32);
        Text text = Text.empty();
        for (int offset = -8; offset <= 8; offset++) {
            final int color = offset == 0 ? WHITE : Math.abs(offset) == 1 ? GRAY : DARK_GRAY;
            text = text.append(Text.of(String.valueOf(COMPASS.charAt((position + offset) & 31))).color(color));
        }
        this.compass.setText(text);
    }

    private void refreshDetails() {
        final Entity view = Minecraft.getInstance().getCameraEntity() != null ? Minecraft.getInstance().getCameraEntity() : Minecraft.getInstance().player;
        this.x.setText(coordinate("X", view.getX()));
        this.y.setText(coordinate("Y", view.getY()));
        this.z.setText(coordinate("Z", view.getZ()));

        Text performance = Text.concat(
            Text.of("FPS: ").color(GOLD), Text.of(Minecraft.getInstance().getFps() + "  ").color(WHITE), Text.of("TPS: ").color(GOLD), this.tps());
        // The round trip to the server, playing on one (the server tells each player theirs), on the same line
        final PlayerInfo info = Minecraft.getInstance().isLocalServer() || Minecraft.getInstance().getConnection() == null ? null
            : Minecraft.getInstance().getConnection().getPlayerInfo(Minecraft.getInstance().player.getUUID());
        if (info != null) {
            final int ping = info.getLatency();
            performance = Text.concat(performance, Text.of("  Ping: ").color(GOLD),
                Text.of(ping + "ms").color(ping <= 50 ? GREEN : ping <= 150 ? YELLOW : RED));
        }
        this.performance.setText(performance);

        this.refreshPlayerCount();

        // Vanilla's clock, which shows the time of day in every world with a sun (Almura's assets/minecraft/items/clock.json; vanilla's
        // only did in the overworld and spun elsewhere, as in TerrainControl's worlds)
        if (this.clock.visual().isEmpty()) {
            this.clock.setVisual(MinecraftVisuals.item(new ItemStack(Items.CLOCK)));
        }
    }

    /**
     * The player count, as 3.5's: shown playing on a server (as it says) or in a world of this computer opened to LAN (read from the
     * game's own server), hidden in a world played alone.
     */
    private void refreshPlayerCount() {
        final IntegratedServer local = Minecraft.getInstance().getSingleplayerServer();
        int[] count = null;
        if (local != null) {
            if (local.isPublished()) {
                count = new int[] {local.getPlayerCount(), local.getMaxPlayers()};
            }
        } else {
            count = ServerHudData.playerCount();
        }
        final boolean shown = count != null;
        this.playerCount.setVisible(shown);
        this.playerCountIcon.setVisible(shown);
        if (shown) {
            this.playerCount.setText(Text.of(count[0] + "/" + count[1]).color(WHITE));
        }
    }

    private static Text coordinate(final String axis, final double value) {
        return Text.concat(Text.of(axis + ": ").color(GOLD), Text.of(COORDINATE.format(value)).color(WHITE));
    }

    /**
     * The server's ticks per second, green when healthy, yellow when slowing, red when lagging. Playing on this computer it's read from the
     * game's own server; from a remote server it needs Almura's server side, so "--" until that is ported.
     */
    private Text tps() {
        final IntegratedServer server = Minecraft.getInstance().getSingleplayerServer();
        final Double sent = ServerHudData.tps();
        final double tps;
        if (sent != null) {
            tps = sent;
        } else if (server != null) {
            final float millis = server.getCurrentSmoothedTickTime();
            tps = millis <= 50f ? 20.0 : 1000.0 / millis;
        } else {
            return Text.of("--").color(GRAY);
        }
        return Text.of(TPS.format(tps)).color(tps >= 18.0 ? GREEN : tps >= 15.0 ? YELLOW : RED);
    }

    /**
     * @return How far down the panels at the top middle and top right reach, for what vanilla draws there (boss bars, the player list, effects)
     */
    float worldPanelBottom() {
        return bottom(this.worldPanel);
    }

    float detailsPanelBottom() {
        return bottom(this.detailsPanel);
    }

    private static float bottom(final @Nullable Component<?> panel) {
        if (panel == null || !panel.isVisible()) {
            return 0f;
        }
        final Rect bounds = panel.bounds();
        return bounds.y() + bounds.height();
    }
}
