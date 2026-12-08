/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.claim.client;

import com.almuradev.almura.feature.claim.network.ClaimMessages.Box;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundBuilder;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundBuilderResult;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundStake;
import com.almuradev.almura.feature.claim.network.ClaimMessages.TypeLimits;
import com.almuradev.almura.feature.menu.AlmuraScreens;
import com.almuradev.almura.feature.menu.InGameScreens;
import com.almuradev.almura.feature.worldedit.client.ClientWorldEditSelection;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.component.Component;
import org.inspirenxe.strata.api.control.attribute.item.Selection;
import org.inspirenxe.strata.api.control.attribute.value.Ranged;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.button.CheckBox;
import org.inspirenxe.strata.api.control.button.CheckState;
import org.inspirenxe.strata.api.control.collection.ComboBox;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.field.Slider;
import org.inspirenxe.strata.api.control.field.TextBox;
import org.inspirenxe.strata.api.control.window.MessageBox;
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

import java.text.DecimalFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.IntConsumer;

/**
 * The Claim Builder ("Stake your Claim"), opened from the Claim Manager in the wilderness: the player shapes a claim around them, in front
 * of them or from their WorldEdit selection, sees it outlined in the world and on a map of the land around it (green when it can be staked,
 * amber when they can't afford it or have too many claims, red when it's the wrong size or overlaps another claim), and stakes it. The
 * server checks it all again, and GriefDefender charges for it as for any claim.
 */
final class ClaimBuilderScreen implements Screen {

    private static final String TITLE = "Stake your Claim";
    private static final float BUTTON_HEIGHT = 16f, ROW = 18f, LEFT_WIDTH = 200f, CHECKS_WIDTH = 160f, GAP = 6f;
    // The window's frame (title bar and padding) around its content, as the Claim Manager's
    private static final float FRAME_WIDTH = 6f, FRAME_HEIGHT = 28f, MARGIN = 10f;
    private static final int CHECK_LINES = 10;
    // How far the sliders reach without GriefDefender limits, and how far a Shift-click moves an edge or the claim
    private static final int DEFAULT_MAX = 256, SHIFT_STEP = 5, CHUNK = 16;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, GREEN = 0xFF55FF55, RED = 0xFFFF5555, AMBER = 0xFFFFB030;
    private static final int OUTLINE_GREEN = 0x30E030, OUTLINE_RED = 0xFF3030, OUTLINE_AMBER = 0xFFB000;
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);
    private static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    private static final NumberFormat COUNT = NumberFormat.getIntegerInstance(Locale.US);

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

    private ClientboundBuilder data;
    private final boolean admin;
    // Where the player stood and faced when the window opened
    private final BlockPos origin;
    private final Direction facing;

    private Mode mode = Mode.AROUND;
    private TypeLimits type;
    private int width = 16, length = 16, height = 16, depth = 8, nudgeX, nudgeZ;
    private final int[] pads = new int[4];
    private boolean cuboid, snap, staking, built;

    private @Nullable Window window;
    private @Nullable Slider widthSlider, lengthSlider, heightSlider, depthSlider;
    private @Nullable TextBox name;
    private @Nullable Button stake;
    private final Label[] padLabels = new Label[4];
    private final List<Label> checks = new ArrayList<>();
    private final ClaimMap map = new ClaimMap();

    // The claim as shaped, and whether (and why not) it can be staked
    private int minX, minY, minZ, maxX, maxY, maxZ;
    private boolean shaped;
    private int status = OUTLINE_GREEN;

    ClaimBuilderScreen(final ClientboundBuilder data) {
        this.data = data;
        this.admin = data.types().stream().anyMatch(limits -> limits.kind() == ClientboundData.ADMIN);
        this.type = data.types().getFirst();
        final LocalPlayer player = Minecraft.getInstance().player;
        this.origin = player == null ? BlockPos.ZERO : player.blockPosition();
        this.facing = player == null ? Direction.NORTH : player.getDirection();
        // Start at the smallest claim GriefDefender allows, but no smaller than 16 x 16
        this.width = Math.max(this.width, this.type.minX());
        this.length = Math.max(this.length, this.type.minZ());
    }

    @Override
    public Text title() {
        return Text.of(TITLE);
    }

    @Override
    public Component<?> build(final ComponentFactory factory) {
        final AnchorPanel left = factory.anchorPanel();
        float y = 0f;

        final ComboBox<Mode> modeButton = factory.comboBox((Mode mode) -> mode.label);
        modeButton.setItems(List.of(Mode.values()));
        modeButton.select(0);
        modeButton.setTooltip(Text.of("Around you, ahead of you, or your WorldEdit selection (//wand)"));
        modeButton.onEvent(Selection.SELECTED, event -> {
            this.mode = modeButton.selected().orElse(Mode.AROUND);
            this.changed();
        });
        left.add(label(factory, "Mode:").setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
        left.add(modeButton.setSize(LEFT_WIDTH - 36f, BUTTON_HEIGHT).setAnchor(Anchor.TOP_LEFT).setMargin(36f, y, 0f, 0f));
        y += ROW;

        if (this.data.types().size() > 1) {
            final ComboBox<TypeLimits> typeButton = factory.comboBox((TypeLimits limits) -> typeName(limits.kind()));
            typeButton.setItems(this.data.types());
            typeButton.select(0);
            typeButton.setTooltip(Text.of("Basic claims are your own; towns hold other players' claims; admin claims cost nothing"));
            typeButton.onEvent(Selection.SELECTED, event -> {
                this.type = typeButton.selected().orElse(this.data.types().getFirst());
                this.changed();
            });
            left.add(label(factory, "Type:").setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
            left.add(typeButton.setSize(LEFT_WIDTH - 36f, BUTTON_HEIGHT).setAnchor(Anchor.TOP_LEFT).setMargin(36f, y, 0f, 0f));
            y += ROW;
        }

        this.name = factory.textBox().setMaxLength(64).setPlaceholder(Text.of("Optional"));
        this.name.setSize(LEFT_WIDTH - 36f, 12f);
        left.add(label(factory, "Name:").setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
        left.add(this.name.setAnchor(Anchor.TOP_LEFT).setMargin(36f, y + 1f, 0f, 0f));
        y += ROW;

        this.widthSlider = slider(factory, "Width", "Across, east to west (in front of you: side to side)", this.width, value -> this.width = value);
        left.add(this.widthSlider.setAnchor(Anchor.TOP_LEFT).setMargin(0f, y, 0f, 0f));
        y += ROW;
        this.lengthSlider = slider(factory, "Length", "North to south (in front of you: how far ahead)", this.length, value -> this.length = value);
        left.add(this.lengthSlider.setAnchor(Anchor.TOP_LEFT).setMargin(0f, y, 0f, 0f));
        y += ROW;

        if (this.admin) {
            final CheckBox threeD = checkBox(factory, "3D claim (its own floor and ceiling)");
            threeD.onEvent(CheckBox.CHANGED, event -> {
                this.cuboid = event.value() == CheckState.CHECKED;
                this.changed();
            });
            left.add(threeD.setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
            y += ROW;
            this.heightSlider = slider(factory, "Height", "Blocks from your feet up", this.height, value -> this.height = value);
            left.add(this.heightSlider.setAnchor(Anchor.TOP_LEFT).setMargin(0f, y, 0f, 0f));
            y += ROW;
            this.depthSlider = slider(factory, "Depth", "Blocks below your feet", this.depth, value -> this.depth = value);
            this.depthSlider.setRange(0, DEFAULT_MAX);
            left.add(this.depthSlider.setAnchor(Anchor.TOP_LEFT).setMargin(0f, y, 0f, 0f));
            y += ROW;
        }

        final CheckBox snapBox = checkBox(factory, "Snap to chunks");
        snapBox.setTooltip(Text.of("Grows the claim out to whole chunks"));
        snapBox.onEvent(CheckBox.CHANGED, event -> {
            this.snap = event.value() == CheckState.CHECKED;
            this.changed();
        });
        left.add(snapBox.setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
        y += ROW;

        left.add(label(factory, "Edges").setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
        left.add(factory.label(Text.of("Shift-click: 5 blocks").color(GREY)).setAnchor(Anchor.TOP_LEFT).setMargin(40f, y + 3f, 0f, 0f));
        y += ROW - 4f;
        for (int edge = 0; edge < 4; edge++) {
            final float x = (edge % 2) * (LEFT_WIDTH / 2f);
            final float rowY = y + (edge / 2) * ROW;
            final int which = edge;
            this.padLabels[edge] = label(factory, "");
            left.add(this.padLabels[edge].setAnchor(Anchor.TOP_LEFT).setMargin(x + 2f, rowY + 4f, 0f, 0f));
            left.add(small(factory, "-", "Pull the " + EDGE_NAMES[edge].toLowerCase(Locale.ROOT) + " edge in", () -> this.pad(which, -1))
                .setAnchor(Anchor.TOP_LEFT).setMargin(x + 58f, rowY, 0f, 0f));
            left.add(small(factory, "+", "Push the " + EDGE_NAMES[edge].toLowerCase(Locale.ROOT) + " edge out", () -> this.pad(which, 1))
                .setAnchor(Anchor.TOP_LEFT).setMargin(x + 76f, rowY, 0f, 0f));
        }
        y += 2 * ROW;

        left.add(label(factory, "Move").setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 4f, 0f, 0f));
        left.add(small(factory, "N", "Move the claim north", () -> this.nudge(0, -1)).setAnchor(Anchor.TOP_LEFT).setMargin(40f, y, 0f, 0f));
        left.add(small(factory, "S", "Move the claim south", () -> this.nudge(0, 1)).setAnchor(Anchor.TOP_LEFT).setMargin(58f, y, 0f, 0f));
        left.add(small(factory, "W", "Move the claim west", () -> this.nudge(-1, 0)).setAnchor(Anchor.TOP_LEFT).setMargin(76f, y, 0f, 0f));
        left.add(small(factory, "E", "Move the claim east", () -> this.nudge(1, 0)).setAnchor(Anchor.TOP_LEFT).setMargin(94f, y, 0f, 0f));
        left.add(button(factory, "Reset", 40f, this::reset).setAnchor(Anchor.TOP_LEFT).setMargin(116f, y, 0f, 0f));
        y += ROW;

        // The map, with the claim, the claims around it and the player
        final AnchorPanel mapPane = this.map.component(factory);

        final AnchorPanel checksPane = pane(factory)
            .add(label(factory, "Your Claim").setAnchor(Anchor.TOP_CENTER).setMargin(0f, 1f, 0f, 0f))
            .add(factory.separator().setAnchor(Anchor.TOP_LEFT).setMargin(4f, 13f, 4f, 0f)
                .setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP));
        for (int i = 0; i < CHECK_LINES; i++) {
            final Label line = label(factory, "");
            this.checks.add(line);
            checksPane.add(line.setAnchor(Anchor.TOP_LEFT).setMargin(4f, 18f + i * 11f, 0f, 0f));
        }

        final float columnsHeight = Math.max(y, ClaimMap.SIZE + 2f);
        final float contentWidth = LEFT_WIDTH + GAP + ClaimMap.SIZE + 2f + GAP + CHECKS_WIDTH;
        final float contentHeight = columnsHeight + GAP + BUTTON_HEIGHT + 2f;

        this.stake = button(factory, "Stake", 50f, () -> this.confirm(factory));
        final Button cancel = button(factory, "Cancel", 50f, this::close);
        final AnchorPanel content = factory.anchorPanel()
            .add(left.setAnchor(Anchor.TOP_LEFT).setSize(LEFT_WIDTH, columnsHeight))
            .add(mapPane.setAnchor(Anchor.TOP_LEFT).setMargin(LEFT_WIDTH + GAP, 0f, 0f, 0f).setSize(ClaimMap.SIZE + 2f, ClaimMap.SIZE + 2f))
            .add(checksPane.setAnchor(Anchor.TOP_LEFT).setMargin(LEFT_WIDTH + GAP + ClaimMap.SIZE + 2f + GAP, 0f, 0f, 0f)
                .setSize(CHECKS_WIDTH, columnsHeight))
            .add(this.stake.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 54f, 2f))
            .add(cancel.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 0f, 2f));

        final Minecraft minecraft = Minecraft.getInstance();
        // Keep the height even: a window centred on a half pixel draws its text fields' text half a pixel up and clips it
        final int windowHeight = even(Math.min(contentHeight + FRAME_HEIGHT, minecraft.getWindow().getGuiScaledHeight() - MARGIN));
        this.window = factory.window(this.title())
            .setMovable(true)
            .setResizable(false)
            .setCollapsible(false)
            .setMaximizable(false)
            .add(content.setAnchor(Anchor.FILL))
            .setAnchor(Anchor.CENTER);
        this.window.setSize(Math.min(contentWidth + FRAME_WIDTH, minecraft.getWindow().getGuiScaledWidth() - MARGIN), windowHeight);
        InGameScreens.closesScreen(this.window, this::close);
        this.built = true;
        this.changed();
        return factory.anchorPanel().add(this.window).setAnchor(Anchor.FILL);
    }

    private static int even(final float value) {
        final int rounded = (int) value;
        return rounded - (rounded & 1);
    }

    // ---- From the server

    void update(final ClientboundBuilder message) {
        this.data = message;
        this.type = message.types().stream().filter(limits -> limits.kind() == this.type.kind()).findFirst().orElse(message.types().getFirst());
        this.changed();
    }

    void result(final ClientboundBuilderResult message) {
        this.staking = false;
        if (message.success()) {
            // Back to the game, not to the Claim Manager the builder was opened from (it still shows the wilderness)
            ClientClaims.closed(this);
            Minecraft.getInstance().gui.setScreen(null);
        } else {
            this.changed();
        }
    }

    // ---- Shaping

    private void pad(final int edge, final int sign) {
        final int step = shift() ? SHIFT_STEP : 1;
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
        final int step = shift() ? SHIFT_STEP : 1;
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

    private static boolean shift() {
        return Minecraft.getInstance().hasShiftDown();
    }

    /**
     * Works out the claim's bounds from the window's settings.
     */
    private void shape() {
        final int ox = this.origin.getX(), oy = this.origin.getY(), oz = this.origin.getZ();
        int x0, z0, x1, z1;
        int y0 = oy - this.depth, y1 = oy + this.height - 1;
        switch (this.mode) {
            case FRONT -> {
                final int across = this.width, ahead = this.length;
                switch (this.facing) {
                    case SOUTH -> {
                        x0 = ox - across / 2;
                        x1 = x0 + across - 1;
                        z0 = oz + 1;
                        z1 = oz + ahead;
                    }
                    case WEST -> {
                        z0 = oz - across / 2;
                        z1 = z0 + across - 1;
                        x0 = ox - ahead;
                        x1 = ox - 1;
                    }
                    case EAST -> {
                        z0 = oz - across / 2;
                        z1 = z0 + across - 1;
                        x0 = ox + 1;
                        x1 = ox + ahead;
                    }
                    default -> {
                        x0 = ox - across / 2;
                        x1 = x0 + across - 1;
                        z0 = oz - ahead;
                        z1 = oz - 1;
                    }
                }
            }
            case WORLDEDIT -> {
                final int[][] selection = ClientWorldEditSelection.cuboid();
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
            }
            default -> {
                x0 = ox - this.width / 2;
                x1 = x0 + this.width - 1;
                z0 = oz - this.length / 2;
                z1 = z0 + this.length - 1;
            }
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
        final boolean threeD = this.cuboid && this.admin;
        this.minX = x0;
        this.maxX = x1;
        this.minZ = z0;
        this.maxZ = z1;
        this.minY = threeD ? Math.max(this.data.worldMinY(), y0) : this.data.worldMinY();
        this.maxY = threeD ? Math.min(this.data.worldMaxY(), y1) : this.data.worldMaxY();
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
            this.heightSlider.setEnabled(this.cuboid && !fromSelection);
            this.depthSlider.setEnabled(this.cuboid && !fromSelection);
        }
        this.limitSliders();
        this.shape();
        for (int edge = 0; edge < 4; edge++) {
            final int pad = this.pads[edge];
            this.padLabels[edge].setText(Text.of(EDGE_NAMES[edge] + " " + (pad > 0 ? "+" : "") + pad).color(WHITE));
        }
        this.check();
        final boolean threeD = this.cuboid && this.admin;
        ClientClaims.preview(this.shaped ? new Box(this.type.kind(), threeD, this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ)
            : null, this.status);
        this.drawMap();
    }

    /**
     * The sliders reach as far as GriefDefender lets this claim type go.
     */
    private void limitSliders() {
        final boolean free = this.type.kind() == ClientboundData.ADMIN;
        final int minX = free ? 1 : Math.max(1, this.type.minX()), minZ = free ? 1 : Math.max(1, this.type.minZ());
        final int maxX = free || this.type.maxX() <= 0 ? DEFAULT_MAX : this.type.maxX();
        final int maxZ = free || this.type.maxZ() <= 0 ? DEFAULT_MAX : this.type.maxZ();
        // Width runs across X around the player, but across Z ahead of a player facing east or west
        final boolean turned = this.mode == Mode.FRONT && this.facing.getAxis() == Direction.Axis.X;
        range(this.widthSlider, turned ? minZ : minX, turned ? maxZ : maxX);
        range(this.lengthSlider, turned ? minX : minZ, turned ? maxX : maxZ);
        if (this.heightSlider != null) {
            range(this.heightSlider, 1, this.data.worldMaxY() - this.data.worldMinY() + 1);
        }
    }

    private static void range(final Slider slider, final int min, final int max) {
        if (slider.min() != min || slider.max() != Math.max(min, max)) {
            slider.setRange(min, Math.max(min, max));
        }
    }

    // ---- Checks

    private void check() {
        final List<Text> lines = new ArrayList<>();
        final boolean free = this.type.kind() == ClientboundData.ADMIN;
        boolean wrong = false, cannot = false;
        if (!this.shaped) {
            lines.add(Text.of("No WorldEdit selection.").color(RED));
            lines.add(Text.of("Select two corners with").color(GREY));
            lines.add(Text.of("WorldEdit's wand (//wand).").color(GREY));
            this.status = OUTLINE_RED;
            this.show(lines, false);
            return;
        }
        final int sizeX = this.maxX - this.minX + 1, sizeZ = this.maxZ - this.minZ + 1, sizeY = this.maxY - this.minY + 1;
        final long blocks = (long) sizeX * sizeZ;
        final boolean threeD = this.cuboid && this.admin;
        lines.add(Text.of("Size: " + sizeX + " x " + sizeZ + (threeD ? " x " + sizeY : "")).color(WHITE));
        lines.add(Text.of("Blocks: " + COUNT.format(blocks)).color(WHITE));
        final double cost = free ? 0 : blocks * this.type.blockCost();
        if (free) {
            lines.add(Text.of("Price: free (admin claim)").color(WHITE));
        } else if (this.data.economy()) {
            lines.add(Text.of("Price: $" + MONEY.format(cost)).color(WHITE));
            lines.add(Text.of("Balance: " + (this.data.balance() < 0 ? "unknown" : "$" + MONEY.format(this.data.balance()))).color(WHITE));
        } else {
            lines.add(Text.of("Claim blocks left: " + COUNT.format(this.data.remainingBlocks())).color(WHITE));
        }
        if (!free) {
            lines.add(Text.of("Claims: " + this.type.used() + (this.type.limit() > 0 ? " of " + this.type.limit() : "")).color(WHITE));
        }

        // The size GriefDefender allows
        if (!free) {
            final boolean small = sizeX < this.type.minX() || sizeZ < this.type.minZ();
            final boolean large = (this.type.maxX() > 0 && sizeX > this.type.maxX()) || (this.type.maxZ() > 0 && sizeZ > this.type.maxZ());
            if (small) {
                lines.add(cross("At least " + this.type.minX() + " x " + this.type.minZ()));
            } else if (large) {
                lines.add(cross("At most " + this.type.maxX() + " x " + this.type.maxZ()));
            } else {
                lines.add(tick("Size allowed"));
            }
            wrong |= small || large;
        }
        final boolean overlaps = this.data.nearby().stream().anyMatch(other -> this.overlaps(other, threeD));
        lines.add(overlaps ? cross(this.data.gap() > 0 && this.type.kind() != ClientboundData.ADMIN ? "Too close to another claim"
            : "Overlaps another claim") : tick("Clear of other claims"));
        wrong |= overlaps;
        if (!free) {
            final boolean tooMany = this.type.limit() > 0 && this.type.used() >= this.type.limit();
            if (tooMany) {
                lines.add(cross("No claims of this type left"));
            }
            final boolean poor = this.data.economy() ? this.data.balance() >= 0 && cost > this.data.balance()
                : blocks > this.data.remainingBlocks();
            lines.add(poor ? cross(this.data.economy() ? "Not enough money" : "Not enough claim blocks")
                : tick(this.data.economy() ? "You can afford it" : "Enough claim blocks"));
            cannot = tooMany || poor;
        }
        this.status = wrong ? OUTLINE_RED : cannot ? OUTLINE_AMBER : OUTLINE_GREEN;
        this.show(lines, !wrong && !cannot);
    }

    private void show(final List<Text> lines, final boolean ok) {
        for (int i = 0; i < this.checks.size(); i++) {
            this.checks.get(i).setText(i < lines.size() ? lines.get(i) : Text.empty());
        }
        this.stake.setEnabled(ok && !this.staking);
    }

    private boolean overlaps(final Box other, final boolean threeD) {
        // GriefDefender grows a new claim by its unclaimable radius before looking for other claims; an admin's claims and the player's
        // own aren't sent apart, so it's kept around all of them
        final int gap = this.type.kind() == ClientboundData.ADMIN ? 0 : this.data.gap();
        if (other.maxX() + gap < this.minX || other.minX() - gap > this.maxX || other.maxZ() + gap < this.minZ
            || other.minZ() - gap > this.maxZ) {
            return false;
        }
        // Two 3D claims can sit above one another; anything else covers the world's height
        return !threeD || !other.cuboid() || (other.maxY() >= this.minY && other.minY() <= this.maxY);
    }

    private static Text tick(final String text) {
        return Text.of("✔ " + text).color(GREEN);
    }

    private static Text cross(final String text) {
        return Text.of("✘ " + text).color(RED);
    }

    // ---- The map

    private void drawMap() {
        final Box shaped = this.shaped ? new Box(this.type.kind(), false, this.minX, this.minY, this.minZ, this.maxX, this.maxY, this.maxZ) : null;
        this.map.draw(shaped, this.status, this.data.nearby(), List.of(), this.origin);
    }

    // ---- Staking

    private void confirm(final ComponentFactory factory) {
        if (!this.shaped) {
            return;
        }
        final boolean free = this.type.kind() == ClientboundData.ADMIN;
        final long blocks = (long) (this.maxX - this.minX + 1) * (this.maxZ - this.minZ + 1);
        final String price = free ? "It costs nothing (admin claim)."
            : this.data.economy() ? "It costs $" + MONEY.format(blocks * this.type.blockCost()) + "."
            : "It uses " + COUNT.format(blocks) + " claim blocks.";
        final String message = "Stake this " + typeName(this.type.kind()).toLowerCase(Locale.ROOT) + " claim of " + (this.maxX - this.minX + 1)
            + " x " + (this.maxZ - this.minZ + 1) + " blocks? " + price;
        factory.overlays().dialog(factory.messageBox(TITLE, message, MessageBox.Buttons.YES_NO)
            .onEvent(MessageBox.ANSWERED, event -> {
                if (event.value().equals(MessageBox.Result.YES)) {
                    this.staking = true;
                    this.stake.setEnabled(false);
                    final boolean threeD = this.cuboid && this.admin;
                    ClientClaims.stake(new ServerboundStake(this.type.kind(), threeD, this.minX, this.minY, this.minZ, this.maxX, this.maxY,
                        this.maxZ, this.name.text().strip()));
                }
            }));
    }

    private void close() {
        ClientClaims.closed(this);
        Minecraft.getInstance().gui.screen().onClose();
    }

    // ---- Controls

    private static String typeName(final int kind) {
        return switch (kind) {
            case ClientboundData.TOWN -> "Town";
            case ClientboundData.ADMIN -> "Admin";
            default -> "Basic";
        };
    }

    private Slider slider(final ComponentFactory factory, final String name, final String tooltip, final int value,
        final IntConsumer set) {
        final Slider slider = factory.slider();
        slider.setRange(1, DEFAULT_MAX).setStep(1).setValue(value).setLabel(v -> name + ": " + (int) v);
        slider.setSize(LEFT_WIDTH, BUTTON_HEIGHT);
        slider.setTooltip(Text.of(tooltip));
        slider.onEvent(Ranged.CHANGED, event -> {
            set.accept((int) Math.round(event.value()));
            this.changed();
        });
        return slider;
    }

    private static Label label(final ComponentFactory factory, final String text) {
        return factory.label(Text.of(text).color(WHITE));
    }

    private static CheckBox checkBox(final ComponentFactory factory, final String text) {
        return factory.checkBox(Text.of(text).color(WHITE)).setBoxSize(AlmuraScreens.CHECKBOX_SIZE);
    }

    private static AnchorPanel pane(final ComponentFactory factory) {
        return factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(3f);
    }

    private static Button button(final ComponentFactory factory, final String text, final float width, final Runnable press) {
        return factory.button(Text.of(text)).setSize(width, BUTTON_HEIGHT).onEvent(Button.PRESSED, event -> press.run());
    }

    private static Button small(final ComponentFactory factory, final String text, final String tooltip, final Runnable press) {
        final Button button = button(factory, text, 16f, press);
        button.setTooltip(Text.of(tooltip));
        return button;
    }
}
