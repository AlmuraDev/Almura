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
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundData;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ClientboundResize;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundAction;
import com.almuradev.almura.feature.claim.network.ClaimMessages.ServerboundResize;
import com.almuradev.almura.feature.claim.network.ClaimMessages.TypeLimits;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import org.inspirenxe.strata.api.ComponentFactory;
import org.inspirenxe.strata.api.control.button.Button;
import org.inspirenxe.strata.api.control.display.Label;
import org.inspirenxe.strata.api.control.window.MessageBox;
import org.inspirenxe.strata.api.layout.Anchor;
import org.inspirenxe.strata.api.layout.AnchorPanel;
import org.inspirenxe.strata.api.layout.HorizontalAlignment;
import org.inspirenxe.strata.api.layout.VerticalAlignment;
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

/**
 * The Claim Manager's Resize tab: the claim's edges moved in or out (Shift for 5 blocks), shown on the map and outlined in the world, with
 * what it costs and whether it fits, and Apply. Resizes the whole claim the player stands in; a 3D claim keeps its height. GriefDefender
 * charges for added blocks and gives nothing back for removed ones.
 */
final class ResizeTab {

    private static final float BUTTON_HEIGHT = 16f, ROW = 18f, LEFT_WIDTH = 200f, GAP = 6f;
    private static final int SHIFT_STEP = 5, CHECK_LINES = 10;
    private static final int WHITE = 0xFFFFFFFF, GREY = 0xFFA0A0A0, GREEN = 0xFF55FF55, RED = 0xFFFF5555;
    private static final int OUTLINE_GREEN = 0x30E030, OUTLINE_RED = 0xFF3030, OUTLINE_AMBER = 0xFFB000, OUTLINE_SAME = 0xFFD700;
    private static final Paint BOX = Paint.solid(0x23FFFFFF);
    private static final Border BOX_BORDER = Border.of(0xB9FFFFFF, 1f);
    private static final DecimalFormat MONEY = new DecimalFormat("###,###,##0.00");
    private static final NumberFormat COUNT = NumberFormat.getIntegerInstance(Locale.US);
    private static final int NORTH = 0, SOUTH = 1, WEST = 2, EAST = 3;
    private static final String[] EDGE_NAMES = {"North", "South", "West", "East"};

    private final boolean canChange;
    private final ClaimMap map = new ClaimMap();
    private final int[] pads = new int[4];
    private final Label[] padLabels = new Label[4];
    private final List<Label> checks = new ArrayList<>();
    private @Nullable ClientboundResize data;
    private @Nullable Box shaped;
    private int status = OUTLINE_SAME;
    private boolean shown, applying;
    private @Nullable Button apply;
    private @Nullable AnchorPanel panel;

    ResizeTab(final boolean canChange) {
        this.canChange = canChange;
    }

    AnchorPanel build(final ComponentFactory factory) {
        final AnchorPanel left = factory.anchorPanel();
        float y = 0f;
        left.add(label(factory, "Move each edge in or out.").setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
        y += ROW - 6f;
        left.add(factory.label(Text.of("Shift-click: 5 blocks").color(GREY)).setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 3f, 0f, 0f));
        y += ROW;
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
        y += 2 * ROW + 4f;
        left.add(button(factory, "Reset", 50f, () -> {
            Arrays.fill(this.pads, 0);
            this.changed();
        }).setAnchor(Anchor.TOP_LEFT).setMargin(0f, y, 0f, 0f));
        y += ROW + 6f;
        left.add(factory.label(Text.of("Growing costs the price of the added").color(GREY)).setAnchor(Anchor.TOP_LEFT).setMargin(2f, y, 0f, 0f));
        left.add(factory.label(Text.of("blocks. Shrinking gives nothing back.").color(GREY)).setAnchor(Anchor.TOP_LEFT)
            .setMargin(2f, y + 11f, 0f, 0f));
        left.add(factory.label(Text.of("Subdivisions must stay inside.").color(GREY)).setAnchor(Anchor.TOP_LEFT).setMargin(2f, y + 22f, 0f, 0f));

        final AnchorPanel checksPane = factory.anchorPanel().setBackground(BOX).setBorder(BOX_BORDER).setPadding(3f)
            .add(label(factory, "Resize").setAnchor(Anchor.TOP_CENTER).setMargin(0f, 1f, 0f, 0f))
            .add(factory.separator().setAnchor(Anchor.TOP_LEFT).setMargin(4f, 13f, 4f, 0f)
                .setAlignment(HorizontalAlignment.STRETCH, VerticalAlignment.TOP));
        for (int i = 0; i < CHECK_LINES; i++) {
            final Label line = label(factory, "");
            this.checks.add(line);
            checksPane.add(line.setAnchor(Anchor.TOP_LEFT).setMargin(4f, 18f + i * 11f, 0f, 0f));
        }
        this.apply = button(factory, "Apply", 50f, () -> this.confirm(factory));
        checksPane.add(this.apply.setAnchor(Anchor.BOTTOM_RIGHT).setMargin(0f, 0f, 2f, 2f));

        this.panel = factory.anchorPanel()
            .add(left.setAnchor(Anchor.TOP_LEFT).setSize(LEFT_WIDTH, ClaimMap.SIZE + 2f))
            .add(this.map.component(factory).setAnchor(Anchor.TOP_LEFT).setMargin(LEFT_WIDTH + GAP, 0f, 0f, 0f)
                .setSize(ClaimMap.SIZE + 2f, ClaimMap.SIZE + 2f))
            .add(checksPane.setAnchor(Anchor.FILL).setMargin(LEFT_WIDTH + GAP + ClaimMap.SIZE + 2f + GAP, 0f, 0f, 0f));
        this.changed();
        return this.panel;
    }

    /**
     * The tab was shown or hidden: shown, it asks the server for the claim; hidden, its outline goes.
     */
    void shown(final boolean shown) {
        this.shown = shown;
        if (shown) {
            ClientClaims.send(ServerboundAction.of(ServerboundAction.RESIZE_INFO, true));
        }
        this.changed();
    }

    void update(final ClientboundResize message) {
        // A new claim (or the one just resized): its edges start where they are
        final boolean moved = this.data == null || !this.data.claim().equals(message.claim());
        this.data = message;
        this.applying = false;
        if (moved) {
            Arrays.fill(this.pads, 0);
        }
        this.changed();
    }

    private void pad(final int edge, final int sign) {
        if (this.data == null) {
            return;
        }
        final int before = this.pads[edge];
        this.pads[edge] += sign * (Minecraft.getInstance().hasShiftDown() ? SHIFT_STEP : 1);
        final Box box = this.box();
        if (box.maxX() < box.minX() || box.maxZ() < box.minZ()) {
            this.pads[edge] = before;
        }
        this.changed();
    }

    private Box box() {
        final Box claim = this.data.claim();
        return new Box(claim.type(), claim.cuboid(), claim.minX() - this.pads[WEST], claim.minY(), claim.minZ() - this.pads[NORTH],
            claim.maxX() + this.pads[EAST], claim.maxY(), claim.maxZ() + this.pads[SOUTH]);
    }

    private void changed() {
        if (this.panel == null) {
            return;
        }
        for (int edge = 0; edge < 4; edge++) {
            final int pad = this.pads[edge];
            this.padLabels[edge].setText(Text.of(EDGE_NAMES[edge] + " " + (pad > 0 ? "+" : "") + pad).color(WHITE));
        }
        if (this.data == null) {
            this.show(List.of(Text.of("Loading...").color(GREY)), false);
            this.shaped = null;
        } else {
            this.shaped = this.box();
            this.check();
        }
        ClientClaims.preview(this.shown ? this.shaped : null, this.status);
        if (this.shown) {
            final LocalPlayer player = Minecraft.getInstance().player;
            this.map.draw(this.shaped, this.status, this.data == null ? List.of() : this.data.limits().nearby(),
                this.data == null ? List.of() : this.data.children(), player == null ? BlockPos.ZERO : player.blockPosition());
        }
    }

    private void check() {
        final ClientboundBuilder limits = this.data.limits();
        final TypeLimits type = limits.types().getFirst();
        final boolean free = type.kind() == ClientboundData.ADMIN;
        final Box claim = this.data.claim(), box = this.shaped;
        final int oldX = claim.maxX() - claim.minX() + 1, oldZ = claim.maxZ() - claim.minZ() + 1;
        final int sizeX = box.maxX() - box.minX() + 1, sizeZ = box.maxZ() - box.minZ() + 1;
        final long oldBlocks = (long) oldX * oldZ, blocks = (long) sizeX * sizeZ;
        final boolean changed = Arrays.stream(this.pads).anyMatch(pad -> pad != 0);
        final List<Text> lines = new ArrayList<>();
        lines.add(Text.of("Now: " + oldX + " x " + oldZ + " (" + COUNT.format(oldBlocks) + ")").color(WHITE));
        lines.add(Text.of("New: " + sizeX + " x " + sizeZ + " (" + COUNT.format(blocks) + ")").color(WHITE));
        final double cost = free ? 0 : Math.max(0, blocks - oldBlocks) * type.blockCost();
        if (free) {
            lines.add(Text.of("Cost: free (admin claim)").color(WHITE));
        } else if (limits.economy()) {
            lines.add(Text.of("Cost: $" + MONEY.format(cost) + (blocks < oldBlocks ? " (no refund)" : "")).color(WHITE));
            lines.add(Text.of("Balance: " + (limits.balance() < 0 ? "unknown" : "$" + MONEY.format(limits.balance()))).color(WHITE));
        } else {
            lines.add(Text.of("Claim blocks left: " + COUNT.format(limits.remainingBlocks())).color(WHITE));
        }
        boolean wrong = false, cannot = false;
        if (!free) {
            final boolean small = sizeX < type.minX() || sizeZ < type.minZ();
            final boolean large = (type.maxX() > 0 && sizeX > type.maxX()) || (type.maxZ() > 0 && sizeZ > type.maxZ());
            lines.add(small ? cross("At least " + type.minX() + " x " + type.minZ()) : large ? cross("At most " + type.maxX() + " x "
                + type.maxZ()) : tick("Size allowed"));
            wrong = small || large;
        }
        final int gap = free ? 0 : limits.gap();
        final boolean overlaps = limits.nearby().stream().anyMatch(other -> other.maxX() + gap >= box.minX() && other.minX() - gap <= box.maxX()
            && other.maxZ() + gap >= box.minZ() && other.minZ() - gap <= box.maxZ());
        lines.add(overlaps ? cross(gap > 0 ? "Too close to another claim" : "Overlaps another claim") : tick("Clear of other claims"));
        final boolean keeps = this.data.children().stream().allMatch(child -> child.minX() >= box.minX() && child.maxX() <= box.maxX()
            && child.minZ() >= box.minZ() && child.maxZ() <= box.maxZ());
        if (!this.data.children().isEmpty()) {
            lines.add(keeps ? tick("Keeps its subdivisions") : cross("Cuts a subdivision"));
        }
        wrong |= overlaps || !keeps;
        if (!free && blocks > oldBlocks) {
            final boolean poor = limits.economy() ? limits.balance() >= 0 && cost > limits.balance()
                : blocks - oldBlocks > limits.remainingBlocks();
            lines.add(poor ? cross(limits.economy() ? "Not enough money" : "Not enough claim blocks") : tick("You can afford it"));
            cannot = poor;
        }
        if (!this.canChange) {
            lines.add(cross("Only the owner can resize"));
        }
        this.status = !changed ? OUTLINE_SAME : wrong ? OUTLINE_RED : cannot ? OUTLINE_AMBER : OUTLINE_GREEN;
        this.show(lines, changed && !wrong && !cannot && this.canChange);
    }

    private void show(final List<Text> lines, final boolean ok) {
        for (int i = 0; i < this.checks.size(); i++) {
            this.checks.get(i).setText(i < lines.size() ? lines.get(i) : Text.empty());
        }
        this.apply.setEnabled(ok && !this.applying);
    }

    private void confirm(final ComponentFactory factory) {
        if (this.data == null || this.shaped == null) {
            return;
        }
        final Box claim = this.data.claim(), box = this.shaped;
        final TypeLimits type = this.data.limits().types().getFirst();
        final long added = (long) (box.maxX() - box.minX() + 1) * (box.maxZ() - box.minZ() + 1)
            - (long) (claim.maxX() - claim.minX() + 1) * (claim.maxZ() - claim.minZ() + 1);
        final String price = type.kind() == ClientboundData.ADMIN || added <= 0 ? ""
            : this.data.limits().economy() ? " It costs $" + MONEY.format(added * type.blockCost()) + "."
            : " It uses " + COUNT.format(added) + " claim blocks.";
        factory.overlays().dialog(factory.messageBox("Resize Claim", "Resize this claim to " + (box.maxX() - box.minX() + 1) + " x "
            + (box.maxZ() - box.minZ() + 1) + "?" + price, MessageBox.Buttons.YES_NO).onEvent(MessageBox.ANSWERED, event -> {
                if (event.value().equals(MessageBox.Result.YES)) {
                    this.applying = true;
                    this.apply.setEnabled(false);
                    ClientClaims.resize(new ServerboundResize(box.minX(), box.minY(), box.minZ(), box.maxX(), box.maxY(), box.maxZ()));
                }
            }));
    }

    private static Text tick(final String text) {
        return Text.of("✔ " + text).color(GREEN);
    }

    private static Text cross(final String text) {
        return Text.of("✘ " + text).color(RED);
    }

    private static Label label(final ComponentFactory factory, final String text) {
        return factory.label(Text.of(text).color(WHITE));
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
