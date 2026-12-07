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
import com.almuradev.almura.feature.claim.network.ClientboundClaimResizePacket;
import com.almuradev.almura.feature.claim.network.ClientboundClaimVisualPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimActionPacket;
import com.almuradev.almura.feature.claim.network.ServerboundClaimResizePacket;
import net.malisis.core.client.gui.Anchor;
import net.malisis.core.client.gui.component.container.BasicContainer;
import net.malisis.core.client.gui.component.container.BasicForm;
import net.malisis.core.client.gui.component.container.dialog.BasicMessageBox;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxButtons;
import net.malisis.core.client.gui.component.container.dialog.MessageBoxResult;
import net.malisis.core.client.gui.component.decoration.UILabel;
import net.malisis.core.client.gui.component.interaction.UIButton;
import net.minecraft.client.Minecraft;
import net.minecraft.client.entity.EntityPlayerSP;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.spongepowered.api.network.ChannelBinding;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

/**
 * The Claim Manager's Resize tab: the claim's edges moved in or out (Shift for 5 blocks), shown on the map and outlined in the world, with
 * what it costs and whether it fits, and Apply. Resizes the whole claim the player stands in; a 3D claim keeps its height. GriefDefender
 * charges for added blocks and gives nothing back for removed ones.
 */
@SideOnly(Side.CLIENT)
final class ClaimResizeTab {

    private static final int LEFT_WIDTH = 200, GAP = 6, SHIFT_STEP = 5, CHECK_LINES = 10;
    private static final int NORTH = 0, SOUTH = 1, WEST = 2, EAST = 3;
    private static final String[] EDGE_NAMES = {"North", "South", "West", "East"};

    private final GuiScreen screen;
    private final ChannelBinding.IndexedMessageChannel network;
    private final ClientClaimVisuals visuals;
    private final boolean canChange;
    private final UIClaimMap map = new UIClaimMap("resize");
    private final int[] pads = new int[4];
    private final UILabel[] padLabels = new UILabel[4];
    private final List<UILabel> checks = new ArrayList<>();
    @Nullable private ClientboundClaimResizePacket data;
    @Nullable private ClientboundClaimVisualPacket.Box shaped;
    private int status = ClaimGui.OUTLINE_SAME;
    private boolean shown, applying;
    @Nullable private UIButton apply;
    @Nullable private BasicContainer<?> page;

    ClaimResizeTab(final GuiScreen screen, final ChannelBinding.IndexedMessageChannel network, final ClientClaimVisuals visuals,
        final boolean canChange) {
        this.screen = screen;
        this.network = network;
        this.visuals = visuals;
        this.canChange = canChange;
    }

    BasicContainer<?> build(final int width, final int height) {
        final BasicContainer<?> left = ClaimGui.group(LEFT_WIDTH, height);
        left.add(ClaimGui.label("Move each edge in or out.", 2, 5));
        left.add(ClaimGui.grey("Shift-click: 5 blocks", 2, 17));
        int y = 32;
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
            left.add(this.padLabels[edge], in, out);
        }
        y += 2 * ClaimGui.ROW + 4;
        final UIButton reset = ClaimGui.button("Reset", 50, () -> {
            Arrays.fill(this.pads, 0);
            this.changed();
        });
        reset.setPosition(0, y);
        left.add(reset);
        y += ClaimGui.ROW + 8;
        left.add(ClaimGui.grey("Growing costs the price of the added", 2, y));
        left.add(ClaimGui.grey("blocks. Shrinking gives nothing back.", 2, y + 11));
        left.add(ClaimGui.grey("Subdivisions must stay inside.", 2, y + 22));

        this.map.setPosition(LEFT_WIDTH + GAP, 0);

        final int checksX = LEFT_WIDTH + GAP + UIClaimMap.SIZE + GAP;
        final BasicForm checksPane = ClaimGui.pane(width - checksX, height, "Resize");
        checksPane.setPosition(checksX, 0);
        for (int i = 0; i < CHECK_LINES; i++) {
            final UILabel line = ClaimGui.label("", 4, 20 + i * 11);
            this.checks.add(line);
            checksPane.add(line);
        }
        this.apply = ClaimGui.button("Apply", 50, this::confirm);
        this.apply.setPosition(-2, -2, Anchor.RIGHT | Anchor.BOTTOM);
        checksPane.add(this.apply);

        this.page = ClaimGui.group(width, height);
        this.page.add(left, this.map, checksPane);
        this.changed();
        return this.page;
    }

    /**
     * The tab was shown or hidden: shown, it asks the server for the claim; hidden, its outline goes.
     */
    void shown(final boolean shown) {
        this.shown = shown;
        if (shown) {
            this.network.sendToServer(new ServerboundClaimActionPacket(ServerboundClaimActionPacket.RESIZE_INFO));
        }
        this.changed();
    }

    void update(final ClientboundClaimResizePacket message) {
        // Another claim (or the one just resized): its edges start where they are
        final boolean moved = this.data == null || !same(this.data.claim, message.claim);
        this.data = message;
        this.applying = false;
        if (moved) {
            Arrays.fill(this.pads, 0);
        }
        this.changed();
    }

    private static boolean same(final ClientboundClaimVisualPacket.Box a, final ClientboundClaimVisualPacket.Box b) {
        return a.type == b.type && a.cuboid == b.cuboid && a.minX == b.minX && a.minY == b.minY && a.minZ == b.minZ && a.maxX == b.maxX
            && a.maxY == b.maxY && a.maxZ == b.maxZ;
    }

    private void pad(final int edge, final int sign) {
        if (this.data == null) {
            return;
        }
        final int before = this.pads[edge];
        this.pads[edge] += sign * (ClaimGui.shift() ? SHIFT_STEP : 1);
        final ClientboundClaimVisualPacket.Box box = this.box();
        // An edge can't be pulled in past the opposite one
        if (box.maxX < box.minX || box.maxZ < box.minZ) {
            this.pads[edge] = before;
        }
        this.changed();
    }

    private ClientboundClaimVisualPacket.Box box() {
        final ClientboundClaimVisualPacket.Box claim = this.data.claim;
        return new ClientboundClaimVisualPacket.Box(claim.type, claim.cuboid, claim.minX - this.pads[WEST], claim.minY,
            claim.minZ - this.pads[NORTH], claim.maxX + this.pads[EAST], claim.maxY, claim.maxZ + this.pads[SOUTH]);
    }

    private void changed() {
        if (this.page == null) {
            return;
        }
        for (int edge = 0; edge < 4; edge++) {
            final int pad = this.pads[edge];
            this.padLabels[edge].setText(EDGE_NAMES[edge] + " " + (pad > 0 ? "+" : "") + pad);
        }
        if (this.data == null) {
            this.shaped = null;
            this.show(Collections.singletonList(TextFormatting.GRAY + "Loading..."), false);
        } else {
            this.shaped = this.box();
            this.check();
        }
        this.visuals.preview(this.shown ? this.shaped : null, this.status);
        if (this.shown) {
            final EntityPlayerSP player = Minecraft.getMinecraft().player;
            this.map.draw(this.shaped, this.status, this.data == null ? Collections.<ClientboundClaimVisualPacket.Box>emptyList() : this.data.limits.nearby,
                this.data == null ? Collections.<ClientboundClaimVisualPacket.Box>emptyList() : this.data.children, player == null ? BlockPos.ORIGIN : new BlockPos(player));
        }
    }

    private void check() {
        final ClaimBufs.BuilderData limits = this.data.limits;
        final ClaimBufs.TypeLimits type = limits.types.isEmpty() ? ClaimBufs.TypeLimits.free() : limits.types.get(0);
        final boolean free = type.kind == ClientboundClaimVisualPacket.ADMIN;
        final ClientboundClaimVisualPacket.Box claim = this.data.claim, box = this.shaped;
        final int oldX = claim.maxX - claim.minX + 1, oldZ = claim.maxZ - claim.minZ + 1;
        final int sizeX = box.maxX - box.minX + 1, sizeZ = box.maxZ - box.minZ + 1;
        final long oldBlocks = limits.blocks(oldX, claim.maxY - claim.minY + 1, oldZ);
        final long blocks = limits.blocks(sizeX, box.maxY - box.minY + 1, sizeZ);
        final boolean changed = Arrays.stream(this.pads).anyMatch(pad -> pad != 0);
        final List<String> lines = new ArrayList<>();
        lines.add("Now: " + oldX + " x " + oldZ + " (" + ClaimGui.COUNT.format(oldBlocks) + ")");
        lines.add("New: " + sizeX + " x " + sizeZ + " (" + ClaimGui.COUNT.format(blocks) + ")");
        final double cost = free ? 0 : Math.max(0, blocks - oldBlocks) * type.blockCost;
        if (free) {
            lines.add("Cost: free (admin claim)");
        } else if (limits.economy) {
            lines.add("Cost: $" + ClaimGui.MONEY.format(cost) + (blocks < oldBlocks ? " (no refund)" : ""));
            lines.add("Balance: " + (limits.balance < 0 ? "unknown" : "$" + ClaimGui.MONEY.format(limits.balance)));
        } else {
            lines.add("Claim blocks left: " + ClaimGui.COUNT.format(limits.remainingBlocks));
        }
        boolean wrong = false, cannot = false;
        if (!free) {
            final boolean small = sizeX < type.minX || sizeZ < type.minZ;
            final boolean large = (type.maxX > 0 && sizeX > type.maxX) || (type.maxZ > 0 && sizeZ > type.maxZ);
            lines.add(small ? ClaimGui.cross("At least " + type.minX + " x " + type.minZ)
                : large ? ClaimGui.cross("At most " + type.maxX + " x " + type.maxZ) : ClaimGui.tick("Size allowed"));
            wrong = small || large;
        }
        final int gap = free ? 0 : limits.gap;
        final boolean overlaps = limits.nearby.stream().anyMatch(other -> other.maxX + gap >= box.minX && other.minX - gap <= box.maxX
            && other.maxZ + gap >= box.minZ && other.minZ - gap <= box.maxZ);
        lines.add(overlaps ? ClaimGui.cross(gap > 0 ? "Too close to another claim" : "Overlaps another claim")
            : ClaimGui.tick("Clear of other claims"));
        final boolean keeps = this.data.children.stream().allMatch(child -> child.minX >= box.minX && child.maxX <= box.maxX
            && child.minZ >= box.minZ && child.maxZ <= box.maxZ);
        if (!this.data.children.isEmpty()) {
            lines.add(keeps ? ClaimGui.tick("Keeps its subdivisions") : ClaimGui.cross("Cuts a subdivision"));
        }
        wrong |= overlaps || !keeps;
        if (!free && blocks > oldBlocks) {
            final boolean poor = limits.economy ? limits.balance >= 0 && cost > limits.balance : blocks - oldBlocks > limits.remainingBlocks;
            lines.add(poor ? ClaimGui.cross(limits.economy ? "Not enough money" : "Not enough claim blocks") : ClaimGui.tick("You can afford it"));
            cannot = poor;
        }
        if (!this.canChange) {
            lines.add(ClaimGui.cross("Only the owner can resize"));
        }
        this.status = !changed ? ClaimGui.OUTLINE_SAME : wrong ? ClaimGui.OUTLINE_RED : cannot ? ClaimGui.OUTLINE_AMBER : ClaimGui.OUTLINE_GREEN;
        this.show(lines, changed && !wrong && !cannot && this.canChange);
    }

    private void show(final List<String> lines, final boolean ok) {
        for (int i = 0; i < this.checks.size(); i++) {
            this.checks.get(i).setText(i < lines.size() ? lines.get(i) : "");
        }
        this.apply.setEnabled(ok && !this.applying);
    }

    private void confirm() {
        if (this.data == null || this.shaped == null || this.applying) {
            return;
        }
        final ClientboundClaimVisualPacket.Box claim = this.data.claim, box = this.shaped;
        final ClaimBufs.TypeLimits type = this.data.limits.types.isEmpty() ? ClaimBufs.TypeLimits.free() : this.data.limits.types.get(0);
        final ClaimBufs.BuilderData limits = this.data.limits;
        final long added = limits.blocks(box.maxX - box.minX + 1, box.maxY - box.minY + 1, box.maxZ - box.minZ + 1)
            - limits.blocks(claim.maxX - claim.minX + 1, claim.maxY - claim.minY + 1, claim.maxZ - claim.minZ + 1);
        final String price = type.kind == ClientboundClaimVisualPacket.ADMIN || added <= 0 ? ""
            : this.data.limits.economy ? " It costs $" + ClaimGui.MONEY.format(added * type.blockCost) + "."
            : " It uses " + ClaimGui.COUNT.format(added) + " claim blocks.";
        BasicMessageBox.showDialog(this.screen, "Resize Claim", "Resize this claim to " + (box.maxX - box.minX + 1) + " x "
            + (box.maxZ - box.minZ + 1) + "?" + price, MessageBoxButtons.YES_NO, result -> {
                if (result != MessageBoxResult.YES) {
                    return;
                }
                this.applying = true;
                this.apply.setEnabled(false);
                this.network.sendToServer(new ServerboundClaimResizePacket(box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ));
            });
    }
}
