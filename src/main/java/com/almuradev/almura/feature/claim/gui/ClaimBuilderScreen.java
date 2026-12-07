/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.gui;

import com.almuradev.almura.feature.claim.ClientClaimVisuals;
import com.almuradev.almura.feature.claim.network.ClaimBufs;
import com.almuradev.almura.feature.claim.network.ClientboundClaimVisualPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimStakePacket;
import com.almuradev.almura.feature.worldedit.ClientWorldEditSelection;
import com.almuradev.almura.shared.network.NetworkConfig;
import com.google.common.base.Converter;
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
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.malisis.core.client.gui.component.interaction.UICheckBox;
import net.malisis.core.client.gui.component.interaction.UISelect;
import net.malisis.core.client.gui.component.interaction.UISlider;
import net.malisis.core.client.gui.component.interaction.UITextField;
import net.malisis.core.client.gui.component.interaction.button.builder.UIButtonBuilder;
import net.malisis.core.client.gui.event.ComponentEvent;
import net.malisis.core.renderer.font.FontOptions;
import net.malisis.core.util.FontColors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.input.Keyboard;
import org.spongepowered.api.network.ChannelBinding;
import org.spongepowered.api.network.ChannelId;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;
import javax.inject.Inject;

/**
 * The Claim Builder ("Stake your Claim"), opened from the Claim Manager in the wilderness: the player shapes a claim around them, in front
 * of them or from their WorldEdit selection, sees it outlined in the world and on a map of the land around it (green when it can be staked,
 * amber when they can't afford it or have too many claims, red when it's the wrong size or overlaps another claim), and stakes it. The
 * server checks it all again, and GriefDefender charges for it as for any claim.
 */
@SideOnly(Side.CLIENT)
public final class ClaimBuilderScreen extends BasicScreen {

    @Inject @ChannelId(NetworkConfig.CHANNEL) private static ChannelBinding.IndexedMessageChannel network;
    @Inject private static ClientClaimVisuals clientClaimVisuals;
    @Inject private static ClientWorldEditSelection worldEditSelection;

    private static final String TITLE = "Stake your Claim";
    private static final int LEFT_WIDTH = 200, CHECKS_WIDTH = 170, GAP = 6, CONTROL_HEIGHT = 15, CHECK_LINES = 13;
    // How far the sliders reach without GriefDefender limits, and how far a Shift-click moves an edge or the claim
    private static final int DEFAULT_MAX = 256, SHIFT_STEP = 5, CHUNK = 16;

    private enum Mode {
        AROUND("Around me"),
        FRONT("In front of me"),
        WORLDEDIT("WorldEdit selection");

        final String label;

        Mode(final String label) {
            this.label = label;
        }
    }

    // Edges, in the order of the pads
    private static final int NORTH = 0, SOUTH = 1, WEST = 2, EAST = 3;
    private static final String[] EDGE_NAMES = {"North", "South", "West", "East"};

    private ClaimBufs.BuilderData data;
    private final boolean admin;
    // Where the player stood and faced when the window opened
    private final BlockPos origin;
    private final EnumFacing facing;

    private Mode mode = Mode.AROUND;
    private ClaimBufs.TypeLimits type;
    private int width = 16, length = 16, height = 16, depth = 8, nudgeX, nudgeZ;
    private final int[] pads = new int[4];
    private boolean cuboid, snap, staking;

    private UISelect<Mode> modeSelect;
    @Nullable private UISelect<ClaimBufs.TypeLimits> typeSelect;
    private RangeSlider widthSlider, lengthSlider;
    @Nullable private RangeSlider heightSlider, depthSlider;
    @Nullable private UICheckBox threeDBox;
    private UICheckBox snapBox;
    private UITextField nameField;
    private UIButton stakeButton;
    private final UILabel[] padLabels = new UILabel[4];
    private final List<UILabel> checks = new ArrayList<>();
    private final UIClaimMap map = new UIClaimMap("builder");
    private boolean built;

    // The claim as shaped, and whether (and why not) it can be staked
    private int minX, minY, minZ, maxX, maxY, maxZ;
    private boolean shaped;
    private int status = ClaimGui.OUTLINE_GREEN;

    public ClaimBuilderScreen(@Nullable final GuiScreen parent, final ClaimBufs.BuilderData data) {
        super(parent);
        this.data = data;
        this.admin = data.types.stream().anyMatch(limits -> limits.kind == ClientboundClaimVisualPacket.ADMIN);
        this.type = data.types.isEmpty() ? ClaimBufs.TypeLimits.free() : data.types.get(0);
        final EntityPlayerSP player = Minecraft.getMinecraft().player;
        this.origin = player == null ? BlockPos.ORIGIN : new BlockPos(player);
        this.facing = player == null ? EnumFacing.NORTH : player.getHorizontalFacing();
        // Start at the smallest claim GriefDefender allows, but no smaller than 16 x 16
        this.width = Math.max(this.width, this.type.minX);
        this.length = Math.max(this.length, this.type.minZ);
    }

    @Override
    public void construct() {
        this.guiscreenBackground = false;
        Keyboard.enableRepeatEvents(true);

        final BasicForm form = new BasicForm(LEFT_WIDTH + GAP + UIClaimMap.SIZE + GAP + CHECKS_WIDTH + 6, 260, TITLE);
        form.setAnchor(Anchor.CENTER | Anchor.MIDDLE);
        form.setMovable(true);
        form.setClosable(true);
        form.setBorder(FontColors.WHITE, 1, 185);
        form.setBackgroundAlpha(215);
        form.setPadding(3, 20, 3, 3);

        final List<UIComponent> left = new ArrayList<>();
        // Selects are added after everything else, so their option lists open over it
        final List<UIComponent> selects = new ArrayList<>();
        int y = 0;

        this.modeSelect = new UISelect<>(LEFT_WIDTH, Arrays.asList(Mode.values()));
        this.modeSelect.setLabelFunction(mode -> "Mode: " + mode.label);
        this.modeSelect.setSelectedOption(Mode.AROUND);
        this.modeSelect.setTooltip("Around you, ahead of you, or your WorldEdit selection (//wand)");
        this.modeSelect.setPosition(0, y);
        this.modeSelect.register(this);
        selects.add(this.modeSelect);
        y += ClaimGui.ROW;

        if (this.data.types.size() > 1) {
            this.typeSelect = new UISelect<>(LEFT_WIDTH, this.data.types);
            this.typeSelect.setLabelFunction(limits -> "Type: " + ClaimGui.typeName(limits.kind));
            this.typeSelect.setSelectedOption(this.type);
            this.typeSelect.setTooltip("Basic claims are your own; towns hold other players' claims; admin claims cost nothing");
            this.typeSelect.setPosition(0, y);
            this.typeSelect.register(this);
            selects.add(this.typeSelect);
            y += ClaimGui.ROW;
        }

        this.nameField = new UITextField("");
        this.nameField.setSize(LEFT_WIDTH - 36, 0);
        this.nameField.setTooltip("The claim's name (optional)");
        this.nameField.setFontOptions(FontOptions.builder().from(FontColors.WHITE_FO).shadow(false).build());
        this.nameField.setPosition(36, y + 1);
        left.add(ClaimGui.label("Name:", 2, y + 3));
        left.add(this.nameField);
        y += ClaimGui.ROW;

        this.widthSlider = this.slider("Width", "Across, east to west (in front of you: side to side)", this.width, y);
        left.add(this.widthSlider);
        y += ClaimGui.ROW;
        this.lengthSlider = this.slider("Length", "North to south (in front of you: how far ahead)", this.length, y);
        left.add(this.lengthSlider);
        y += ClaimGui.ROW;

        if (this.admin || this.data.volume) {
            // GriefDefender charges by volume: every claim has its own floor and ceiling, so there's no choice to make
            if (!this.data.volume) {
                this.threeDBox = ClaimGui.checkBox("3D claim (its own floor and ceiling)");
                this.threeDBox.setPosition(2, y + 3);
                this.threeDBox.register(this);
                left.add(this.threeDBox);
                y += ClaimGui.ROW;
            }
            this.heightSlider = this.slider("Height", "Blocks from your feet up", this.height, y);
            left.add(this.heightSlider);
            y += ClaimGui.ROW;
            this.depthSlider = this.slider("Depth", "Blocks below your feet", this.depth, y);
            this.depth = this.depthSlider.setRange(0, DEFAULT_MAX);
            left.add(this.depthSlider);
            y += ClaimGui.ROW;
        }

        this.snapBox = ClaimGui.checkBox("Snap to chunks");
        this.snapBox.setTooltip("Grows the claim out to whole chunks");
        this.snapBox.setPosition(2, y + 3);
        this.snapBox.register(this);
        left.add(this.snapBox);
        y += ClaimGui.ROW;

        left.add(ClaimGui.label("Edges", 2, y + 3));
        left.add(ClaimGui.grey("Shift-click: 5 blocks", 40, y + 3));
        y += ClaimGui.ROW - 4;
        for (int edge = 0; edge < 4; edge++) {
            final int x = (edge % 2) * (LEFT_WIDTH / 2);
            final int rowY = y + (edge / 2) * ClaimGui.ROW;
            final int which = edge;
            final String name = EDGE_NAMES[edge].toLowerCase(Locale.ROOT);
            this.padLabels[edge] = ClaimGui.label("", x + 2, rowY + 4);
            final UIButton in = ClaimGui.small("-", "Pull the " + name + " edge in", () -> this.pad(which, -1));
            in.setPosition(x + 58, rowY);
            final UIButton out = ClaimGui.small("+", "Push the " + name + " edge out", () -> this.pad(which, 1));
            out.setPosition(x + 76, rowY);
            left.add(this.padLabels[edge]);
            left.add(in);
            left.add(out);
        }
        y += 2 * ClaimGui.ROW;

        left.add(ClaimGui.label("Move", 2, y + 4));
        final String[] directions = {"N", "S", "W", "E"};
        final String[] directionNames = {"north", "south", "west", "east"};
        final int[][] steps = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        for (int i = 0; i < directions.length; i++) {
            final int[] step = steps[i];
            final UIButton move = ClaimGui.small(directions[i], "Move the claim " + directionNames[i], () -> this.nudge(step[0], step[1]));
            move.setPosition(40 + i * 18, y);
            left.add(move);
        }
        final UIButton reset = ClaimGui.button("Reset", 40, this::reset);
        reset.setPosition(116, y);
        left.add(reset);
        y += ClaimGui.ROW;

        final int columnsHeight = Math.max(Math.max(y, UIClaimMap.SIZE), 20 + CHECK_LINES * 11 + 4);
        final BasicContainer<?> leftColumn = ClaimGui.group(LEFT_WIDTH, columnsHeight);
        leftColumn.add(left.toArray(new UIComponent[0]));
        leftColumn.add(selects.toArray(new UIComponent[0]));

        // The map, with the claim, the claims around it and the player
        this.map.setPosition(LEFT_WIDTH + GAP, 0);

        final BasicForm checksPane = ClaimGui.pane(CHECKS_WIDTH, columnsHeight, "Your Claim");
        checksPane.setPosition(LEFT_WIDTH + GAP + UIClaimMap.SIZE + GAP, 0);
        for (int i = 0; i < CHECK_LINES; i++) {
            final UILabel line = ClaimGui.label("", 4, 20 + i * 11);
            this.checks.add(line);
            checksPane.add(line);
        }

        this.stakeButton = new UIButtonBuilder()
            .width(50)
            .x(-54)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("Stake")
            .onClick(this::confirm)
            .build("button.stake");
        final UIButton cancel = new UIButtonBuilder()
            .width(50)
            .anchor(Anchor.RIGHT | Anchor.BOTTOM)
            .text("Cancel")
            .onClick(this::close)
            .build("button.cancel");

        // Tall enough for the columns, with the same gap above the bottom buttons as below them
        // The columns, then a gap and the bottom row (a button reports no height until it is on screen, so it isn't measured)
        form.setSize(form.getWidth(), 20 + columnsHeight + 4 + 15 + 3);
        form.add(this.map, checksPane, this.stakeButton, cancel, leftColumn);
        this.addToScreen(form);

        this.built = true;
        this.changed();
    }

    private RangeSlider slider(final String name, final String tooltip, final int value, final int y) {
        final RangeSlider slider = new RangeSlider(LEFT_WIDTH, name + ": %d");
        slider.setSize(LEFT_WIDTH, CONTROL_HEIGHT);
        slider.setValue(value);
        slider.setTooltip(tooltip);
        slider.setPosition(0, y);
        slider.register(this);
        return slider;
    }

    // ---- From the server

    public void update(final ClaimBufs.BuilderData message) {
        this.data = message;
        ClaimBufs.TypeLimits match = message.types.isEmpty() ? ClaimBufs.TypeLimits.free() : message.types.get(0);
        for (final ClaimBufs.TypeLimits limits : message.types) {
            if (limits.kind == this.type.kind) {
                match = limits;
            }
        }
        this.type = match;
        if (this.typeSelect != null) {
            this.typeSelect.setOptions(message.types);
            this.typeSelect.setSelectedOption(this.type);
        }
        this.changed();
    }

    public void result(final boolean success) {
        this.staking = false;
        if (success) {
            // Back to the game, not to the Claim Manager the builder was opened from (it still shows the wilderness)
            clientClaimVisuals.preview(null, 0);
            Keyboard.enableRepeatEvents(false);
            this.mc.displayGuiScreen(null);
        } else {
            this.changed();
        }
    }

    @Override
    protected void onClose() {
        clientClaimVisuals.preview(null, 0);
    }

    // ---- The controls

    @Subscribe
    public void onValueChange(final ComponentEvent.ValueChange<?, ?> event) {
        // Sent before the control changes, so the new value comes from the event
        final UIComponent component = event.getComponent();
        final Object value = event.getNewValue();
        if (component == this.widthSlider) {
            this.width = (Integer) value;
        } else if (component == this.lengthSlider) {
            this.length = (Integer) value;
        } else if (component == this.heightSlider) {
            this.height = (Integer) value;
        } else if (component == this.depthSlider) {
            this.depth = (Integer) value;
        } else if (component == this.modeSelect) {
            this.mode = (Mode) value;
        } else if (component == this.typeSelect) {
            this.type = (ClaimBufs.TypeLimits) value;
        } else if (component == this.threeDBox) {
            this.cuboid = (Boolean) value;
        } else if (component == this.snapBox) {
            this.snap = (Boolean) value;
        } else {
            return;
        }
        this.changed();
    }

    // ---- Shaping

    private void pad(final int edge, final int sign) {
        final int step = ClaimGui.shift() ? SHIFT_STEP : 1;
        final int before = this.pads[edge];
        this.pads[edge] += sign * step;
        this.shape();
        // An edge can't be pulled in past the opposite one
        if (this.shaped && (this.maxX < this.minX || this.maxZ < this.minZ)) {
            this.pads[edge] = before;
        }
        this.changed();
    }

    private void nudge(final int x, final int z) {
        final int step = ClaimGui.shift() ? SHIFT_STEP : 1;
        this.nudgeX += x * step;
        this.nudgeZ += z * step;
        this.changed();
    }

    private void reset() {
        this.nudgeX = 0;
        this.nudgeZ = 0;
        Arrays.fill(this.pads, 0);
        this.changed();
    }

    private boolean threeD() {
        return this.data.volume || (this.cuboid && this.admin);
    }

    /**
     * Works out the claim's bounds from the window's settings.
     */
    private void shape() {
        final int ox = this.origin.getX(), oy = this.origin.getY(), oz = this.origin.getZ();
        int x0, z0, x1, z1;
        int y0 = oy - this.depth, y1 = oy + this.height - 1;
        switch (this.mode) {
            case FRONT: {
                final int across = this.width, ahead = this.length;
                switch (this.facing) {
                    case SOUTH:
                        x0 = ox - across / 2;
                        x1 = x0 + across - 1;
                        z0 = oz + 1;
                        z1 = oz + ahead;
                        break;
                    case WEST:
                        z0 = oz - across / 2;
                        z1 = z0 + across - 1;
                        x0 = ox - ahead;
                        x1 = ox - 1;
                        break;
                    case EAST:
                        z0 = oz - across / 2;
                        z1 = z0 + across - 1;
                        x0 = ox + 1;
                        x1 = ox + ahead;
                        break;
                    default:
                        x0 = ox - across / 2;
                        x1 = x0 + across - 1;
                        z0 = oz - ahead;
                        z1 = oz - 1;
                }
                break;
            }
            case WORLDEDIT: {
                final int[][] selection = worldEditSelection.cuboid();
                if (selection == null) {
                    this.shaped = false;
                    return;
                }
                x0 = Math.min(selection[0][0], selection[1][0]);
                x1 = Math.max(selection[0][0], selection[1][0]);
                y0 = Math.min(selection[0][1], selection[1][1]);
                y1 = Math.max(selection[0][1], selection[1][1]);
                z0 = Math.min(selection[0][2], selection[1][2]);
                z1 = Math.max(selection[0][2], selection[1][2]);
                break;
            }
            default:
                x0 = ox - this.width / 2;
                x1 = x0 + this.width - 1;
                z0 = oz - this.length / 2;
                z1 = z0 + this.length - 1;
        }
        x0 += this.nudgeX - this.pads[WEST];
        x1 += this.nudgeX + this.pads[EAST];
        z0 += this.nudgeZ - this.pads[NORTH];
        z1 += this.nudgeZ + this.pads[SOUTH];
        if (this.snap) {
            x0 = Math.floorDiv(x0, CHUNK) * CHUNK;
            z0 = Math.floorDiv(z0, CHUNK) * CHUNK;
            x1 = Math.floorDiv(x1, CHUNK) * CHUNK + CHUNK - 1;
            z1 = Math.floorDiv(z1, CHUNK) * CHUNK + CHUNK - 1;
        }
        this.minX = x0;
        this.maxX = x1;
        this.minZ = z0;
        this.maxZ = z1;
        this.minY = this.threeD() ? Math.max(this.data.worldMinY, y0) : this.data.worldMinY;
        this.maxY = this.threeD() ? Math.min(this.data.worldMaxY, y1) : this.data.worldMaxY;
        this.shaped = true;
    }

    /**
     * Something changed: the claim is shaped again and checked, and the outline, map and checks redrawn.
     */
    private void changed() {
        if (!this.built) {
            return;
        }
        final boolean fromSelection = this.mode == Mode.WORLDEDIT;
        this.widthSlider.setEnabled(!fromSelection);
        this.lengthSlider.setEnabled(!fromSelection);
        if (this.heightSlider != null) {
            this.heightSlider.setEnabled(this.threeD() && !fromSelection);
            this.depthSlider.setEnabled(this.threeD() && !fromSelection);
        }
        this.limitSliders();
        this.shape();
        for (int edge = 0; edge < 4; edge++) {
            final int pad = this.pads[edge];
            this.padLabels[edge].setText(EDGE_NAMES[edge] + " " + (pad > 0 ? "+" : "") + pad);
        }
        this.check();
        clientClaimVisuals.preview(this.shaped ? new ClientboundClaimVisualPacket.Box(this.type.kind, this.threeD(), this.minX, this.minY,
            this.minZ, this.maxX, this.maxY, this.maxZ) : null, this.status);
        this.map.draw(this.shaped ? new ClientboundClaimVisualPacket.Box(this.type.kind, false, this.minX, this.minY, this.minZ, this.maxX,
            this.maxY, this.maxZ) : null, this.status, this.data.nearby, Collections.<ClientboundClaimVisualPacket.Box>emptyList(), this.origin);
    }

    /**
     * The sliders reach as far as GriefDefender lets this claim type go.
     */
    private void limitSliders() {
        final boolean free = this.type.kind == ClientboundClaimVisualPacket.ADMIN;
        final int minX = free ? 1 : Math.max(1, this.type.minX), minZ = free ? 1 : Math.max(1, this.type.minZ);
        final int maxX = free || this.type.maxX <= 0 ? DEFAULT_MAX : this.type.maxX;
        final int maxZ = free || this.type.maxZ <= 0 ? DEFAULT_MAX : this.type.maxZ;
        // Width runs across X around the player, but across Z ahead of a player facing east or west
        final boolean turned = this.mode == Mode.FRONT && this.facing.getAxis() == EnumFacing.Axis.X;
        this.width = this.widthSlider.setRange(turned ? minZ : minX, Math.max(turned ? minZ : minX, turned ? maxZ : maxX));
        this.length = this.lengthSlider.setRange(turned ? minX : minZ, Math.max(turned ? minX : minZ, turned ? maxX : maxZ));
        if (this.heightSlider != null) {
            this.height = this.heightSlider.setRange(1, Math.max(1, this.data.worldMaxY - this.data.worldMinY + 1));
        }
    }

    // ---- Checks

    private void check() {
        final List<String> lines = new ArrayList<>();
        final boolean free = this.type.kind == ClientboundClaimVisualPacket.ADMIN;
        boolean wrong = false, cannot = false;
        if (!this.shaped) {
            lines.add(TextFormatting.RED + "No WorldEdit selection.");
            lines.add(TextFormatting.GRAY + "Select two corners with");
            lines.add(TextFormatting.GRAY + "WorldEdit's wand (//wand).");
            this.status = ClaimGui.OUTLINE_RED;
            this.show(lines, false);
            return;
        }
        final int sizeX = this.maxX - this.minX + 1, sizeZ = this.maxZ - this.minZ + 1, sizeY = this.maxY - this.minY + 1;
        final long blocks = this.data.blocks(sizeX, sizeY, sizeZ);
        lines.add("Size: " + sizeX + " x " + sizeZ + (this.threeD() ? " x " + sizeY : ""));
        lines.add("Blocks: " + ClaimGui.COUNT.format(blocks));
        final double cost = free ? 0 : blocks * this.type.blockCost;
        if (free) {
            lines.add("Price: free (admin claim)");
        } else if (this.data.economy) {
            lines.add("Price per block: $" + ClaimGui.MONEY.format(this.type.blockCost));
            lines.add("Price: $" + ClaimGui.MONEY.format(cost));
            lines.add("Tax rate per block: $" + ClaimGui.MONEY.format(this.type.taxRate));
            lines.add("Taxes per day: $" + ClaimGui.MONEY.format(blocks * this.type.taxRate));
            lines.add("Balance: " + (this.data.balance < 0 ? "unknown" : "$" + ClaimGui.MONEY.format(this.data.balance)));
        } else {
            lines.add("Claim blocks left: " + ClaimGui.COUNT.format(this.data.remainingBlocks));
        }
        if (!free) {
            lines.add("Claims: " + this.type.used + (this.type.limit > 0 ? " of " + this.type.limit : ""));
        }

        // The size GriefDefender allows
        if (!free) {
            final boolean small = sizeX < this.type.minX || sizeZ < this.type.minZ;
            final boolean large = (this.type.maxX > 0 && sizeX > this.type.maxX) || (this.type.maxZ > 0 && sizeZ > this.type.maxZ);
            final boolean low = this.threeD() && sizeY < this.type.minY;
            final boolean high = this.threeD() && this.type.maxY > 0 && sizeY > this.type.maxY;
            if (small) {
                lines.add(ClaimGui.cross("At least " + this.type.minX + " x " + this.type.minZ));
            } else if (large) {
                lines.add(ClaimGui.cross("At most " + this.type.maxX + " x " + this.type.maxZ));
            } else if (low) {
                lines.add(ClaimGui.cross("At least " + this.type.minY + " blocks high"));
            } else if (high) {
                lines.add(ClaimGui.cross("At most " + this.type.maxY + " blocks high"));
            } else {
                lines.add(ClaimGui.tick("Size allowed"));
            }
            wrong = small || large || low || high;
        }
        final boolean overlaps = this.data.nearby.stream().anyMatch(this::overlaps);
        lines.add(overlaps ? ClaimGui.cross(this.data.gap > 0 && !free ? "Too close to another claim" : "Overlaps another claim")
            : ClaimGui.tick("Clear of other claims"));
        wrong |= overlaps;
        if (!free) {
            final boolean tooMany = this.type.limit > 0 && this.type.used >= this.type.limit;
            if (tooMany) {
                lines.add(ClaimGui.cross("No claims of this type left"));
            }
            final boolean poor = this.data.economy ? this.data.balance >= 0 && cost > this.data.balance : blocks > this.data.remainingBlocks;
            lines.add(poor ? ClaimGui.cross(this.data.economy ? "Not enough money" : "Not enough claim blocks")
                : ClaimGui.tick(this.data.economy ? "You can afford it" : "Enough claim blocks"));
            cannot = tooMany || poor;
        }
        this.status = wrong ? ClaimGui.OUTLINE_RED : cannot ? ClaimGui.OUTLINE_AMBER : ClaimGui.OUTLINE_GREEN;
        this.show(lines, !wrong && !cannot);
    }

    private void show(final List<String> lines, final boolean ok) {
        for (int i = 0; i < this.checks.size(); i++) {
            this.checks.get(i).setText(i < lines.size() ? lines.get(i) : "");
        }
        this.stakeButton.setEnabled(ok && !this.staking);
    }

    private boolean overlaps(final ClientboundClaimVisualPacket.Box other) {
        // GriefDefender grows a new claim by its unclaimable radius before looking for other claims; an admin's claims and the player's
        // own aren't sent apart, so it's kept around all of them
        final int gap = this.type.kind == ClientboundClaimVisualPacket.ADMIN ? 0 : this.data.gap;
        if (other.maxX + gap < this.minX || other.minX - gap > this.maxX || other.maxZ + gap < this.minZ || other.minZ - gap > this.maxZ) {
            return false;
        }
        // Two 3D claims can sit above one another; anything else covers the world's height
        return !this.threeD() || !other.cuboid || (other.maxY >= this.minY && other.minY <= this.maxY);
    }

    // ---- Staking

    private void confirm() {
        if (!this.shaped || this.staking) {
            return;
        }
        final boolean free = this.type.kind == ClientboundClaimVisualPacket.ADMIN;
        final long blocks = this.data.blocks(this.maxX - this.minX + 1, this.maxY - this.minY + 1, this.maxZ - this.minZ + 1);
        final String price = free ? "It costs nothing (admin claim)."
            : this.data.economy ? "It costs $" + ClaimGui.MONEY.format(blocks * this.type.blockCost) + "."
            : "It uses " + ClaimGui.COUNT.format(blocks) + " claim blocks.";
        final String message = "Stake this " + ClaimGui.typeName(this.type.kind).toLowerCase(Locale.ROOT) + " claim of " + (this.maxX - this.minX + 1)
            + " x " + (this.maxZ - this.minZ + 1) + " blocks? " + price;
        final ServerboundClaimStakePacket stake = new ServerboundClaimStakePacket(this.type.kind, this.threeD(), this.minX, this.minY, this.minZ,
            this.maxX, this.maxY, this.maxZ, this.nameField.getText().trim());
        BasicMessageBox.showDialog(this, TITLE, message, MessageBoxButtons.YES_NO, result -> {
            if (result != MessageBoxResult.YES) {
                return;
            }
            this.staking = true;
            this.stakeButton.setEnabled(false);
            network.sendToServer(stake);
        });
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false; // Can't stop the game otherwise the Sponge Scheduler also stops.
    }

    /**
     * Turns a slider's position into a whole number between a minimum and a maximum that can change.
     */
    private static final class Range extends Converter<Float, Integer> {

        int min = 1, max = DEFAULT_MAX;

        @Override
        protected Integer doForward(final Float offset) {
            return this.min + Math.round(offset * (this.max - this.min));
        }

        @Override
        protected Float doBackward(final Integer value) {
            return this.max == this.min ? 0F : (float) (value - this.min) / (this.max - this.min);
        }
    }

    /**
     * A slider for a whole number whose range follows the claim type's limits.
     */
    private static final class RangeSlider extends UISlider<Integer> {

        private final Range range;

        RangeSlider(final int width, final String text) {
            this(width, new Range(), text);
        }

        private RangeSlider(final int width, final Range range, final String text) {
            super(width, range, text);
            this.range = range;
        }

        /**
         * @return the slider's value, kept within the new range
         */
        int setRange(final int min, final int max) {
            if (this.range.min != min || this.range.max != max) {
                this.range.min = min;
                this.range.max = max;
                this.value = Math.max(min, Math.min(max, this.value));
                this.offset = Math.max(0F, Math.min(1F, this.range.reverse().convert(this.value)));
            }
            return this.value;
        }
    }
}
