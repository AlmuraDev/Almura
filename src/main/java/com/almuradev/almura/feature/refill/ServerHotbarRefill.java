/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.refill;

import com.almuradev.almura.Almura;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.entity.item.ItemTossEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;

/**
 * Hotbar auto-refill, as Inventory Tweaks did on 3.5: when the stack in a player's hand is used up (the last block placed, the last food
 * eaten, the last pearl thrown, a tool broken), a matching stack from the rest of their inventory takes its place.
 * <p>
 * Done on the server, so it works for every player and every mod's items, and the inventory change reaches the client the usual way.
 * Each tick the held slot is remembered; a slot that held something and is now empty was used up when that item is now fewer in the
 * player's inventory (its slots, crafting grid and the stack on the cursor) than before, so moving the stack around the inventory, to
 * the crafting grid or the cursor never refills. Nothing is refilled with another menu open (a chest), when the player dropped
 * something this tick, or after switching slots, nor in creative or spectator mode.
 * <p>
 * A replacement is the same item with the same components (a named or enchanted stack never stands in for a plain one); for a tool
 * that breaks, any of the same item, the most worn first. The main inventory is searched first, then the rest of the hotbar.
 * <p>
 * On for everyone; {@code /almura refill off} turns it off for a player, saved with them.
 */
public final class ServerHotbarRefill {

    private static final DeferredRegister<AttachmentType<?>> ATTACHMENTS = DeferredRegister.create(NeoForgeRegistries.Keys.ATTACHMENT_TYPES, Almura.ID);
    // Saved only when turned off
    private static final Supplier<AttachmentType<Boolean>> ENABLED = ATTACHMENTS.register("hotbar_refill",
        () -> AttachmentType.builder(() -> Boolean.TRUE).serialize(Codec.BOOL.fieldOf("enabled"), enabled -> !enabled).copyOnDeath().build());

    /** The held slot as it was at the end of a player's last tick, and how many of its item the player had then. */
    private record Held(int slot, ItemStack stack, int total) {
    }

    private final Map<UUID, Held> held = new HashMap<>();
    // Players who dropped something this tick: an empty hand then was thrown away, not used up
    private final Set<UUID> tossed = new HashSet<>();

    /**
     * Registers the saved setting. Called by the mod's setup with its event bus.
     */
    public static void register(final IEventBus modBus) {
        ATTACHMENTS.register(modBus);
    }

    @SubscribeEvent
    public void onToss(final ItemTossEvent event) {
        this.tossed.add(event.getPlayer().getUUID());
    }

    @SubscribeEvent
    public void onLogout(final PlayerEvent.PlayerLoggedOutEvent event) {
        this.held.remove(event.getEntity().getUUID());
        this.tossed.remove(event.getEntity().getUUID());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onPlayerTick(final PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof final ServerPlayer player) || player instanceof FakePlayer) {
            return;
        }
        final UUID id = player.getUUID();
        final boolean tossed = this.tossed.remove(id);
        final Inventory inventory = player.getInventory();
        final int slot = inventory.getSelectedSlot();
        final ItemStack stack = inventory.getItem(slot);
        final Held before = this.held.get(id);

        if (before != null && stack.isEmpty() && before.slot == slot && !before.stack.isEmpty() && !tossed && usable(player)
            && total(player, before.stack) < before.total) {
            final ItemStack refill = refill(inventory, slot, before.stack);
            if (!refill.isEmpty()) {
                this.remember(player, slot, refill);
                return;
            }
        }
        this.remember(player, slot, stack);
    }

    private void remember(final ServerPlayer player, final int slot, final ItemStack stack) {
        final Held before = this.held.get(player.getUUID());
        // A copy only when the held stack changed, so an idle player costs nothing
        if (before != null && before.slot == slot && ItemStack.matches(before.stack, stack)) {
            if (!stack.isEmpty() && before.total != total(player, stack)) {
                this.held.put(player.getUUID(), new Held(slot, before.stack, total(player, stack)));
            }
            return;
        }
        this.held.put(player.getUUID(), new Held(slot, stack.copy(), stack.isEmpty() ? 0 : total(player, stack)));
    }

    private static boolean usable(final ServerPlayer player) {
        return !player.isCreative() && !player.isSpectator() && player.isAlive() && player.containerMenu == player.inventoryMenu
            && player.getData(ENABLED);
    }

    /**
     * How many of the stack's item the player has: every slot of their own menu (inventory, armour, offhand, crafting grid) and the
     * stack on the cursor. Tools count by item, whatever their wear.
     */
    private static int total(final ServerPlayer player, final ItemStack like) {
        int total = 0;
        for (final Slot slot : player.inventoryMenu.slots) {
            if (matches(like, slot.getItem())) {
                total += slot.getItem().getCount();
            }
        }
        final ItemStack carried = player.inventoryMenu.getCarried();
        if (matches(like, carried)) {
            total += carried.getCount();
        }
        return total;
    }

    private static boolean matches(final ItemStack used, final ItemStack candidate) {
        if (candidate.isEmpty()) {
            return false;
        }
        return used.isDamageableItem() ? candidate.is(used.getItem()) : ItemStack.isSameItemSameComponents(used, candidate);
    }

    /**
     * Moves the best match for the used-up stack into the empty slot: from the main inventory, else the rest of the hotbar.
     *
     * @return the stack moved, or empty if there was none
     */
    private static ItemStack refill(final Inventory inventory, final int empty, final ItemStack used) {
        int best = pick(inventory, used, Inventory.SELECTION_SIZE, Inventory.INVENTORY_SIZE, -1);
        if (best < 0) {
            best = pick(inventory, used, 0, Inventory.SELECTION_SIZE, empty);
        }
        if (best < 0) {
            return ItemStack.EMPTY;
        }
        final ItemStack moved = inventory.getItem(best);
        inventory.setItem(best, ItemStack.EMPTY);
        inventory.setItem(empty, moved);
        return moved;
    }

    private static int pick(final Inventory inventory, final ItemStack used, final int from, final int to, final int skip) {
        int best = -1;
        for (int i = from; i < to; i++) {
            final ItemStack candidate = inventory.getItem(i);
            if (i == skip || !matches(used, candidate)) {
                continue;
            }
            // A tool: the most worn one, so half-used tools are finished first
            if (best < 0 || used.isDamageableItem() && candidate.getDamageValue() > inventory.getItem(best).getDamageValue()) {
                best = i;
                if (!used.isDamageableItem()) {
                    break;
                }
            }
        }
        return best;
    }

    // ---- /almura refill [on|off]

    @SubscribeEvent
    public void onRegisterCommands(final RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("almura")
            .then(Commands.literal("refill")
                .requires(source -> source.getPlayer() != null)
                .executes(ServerHotbarRefill::status)
                .then(Commands.literal("on").executes(context -> set(context, true)))
                .then(Commands.literal("off").executes(context -> set(context, false)))
                .then(Commands.argument("enabled", BoolArgumentType.bool())
                    .executes(context -> set(context, BoolArgumentType.getBool(context, "enabled"))))));
    }

    private static int status(final CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        final boolean enabled = context.getSource().getPlayerOrException().getData(ENABLED);
        context.getSource().sendSuccess(() -> Component.literal("Hotbar auto-refill is " + (enabled ? "on" : "off")
            + ". Use /almura refill " + (enabled ? "off" : "on") + " to turn it " + (enabled ? "off" : "on") + "."), false);
        return enabled ? 1 : 0;
    }

    private static int set(final CommandContext<CommandSourceStack> context, final boolean enabled) throws CommandSyntaxException {
        context.getSource().getPlayerOrException().setData(ENABLED, enabled);
        context.getSource().sendSuccess(() -> Component.literal("Hotbar auto-refill turned " + (enabled ? "on" : "off") + "."), false);
        return 1;
    }
}
