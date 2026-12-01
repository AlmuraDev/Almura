/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.machine;

import com.almuradev.almura.feature.machine.recipe.ProcessingRecipe;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BaseContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.energy.EnergyHandler;
import net.neoforged.neoforge.transfer.energy.SimpleEnergyHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.fluid.FluidStacksResourceHandler;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * A processing machine, as 3.5's {@code ProcessingTileEntity}: turns its input into what its {@link MachineType}'s recipes make, over
 * {@link MachineType#processTicks} ticks. Progress starts over when the input goes or nothing more fits. When the input has several recipes the player
 * picks the output on its screen (and the kitchen machines wait for Start).
 * <p>
 * The wash plant also needs water ({@link MachineType#waterPerOperation} mB per operation, from a tank filled by pipes or by water buckets
 * put in its screen) and power ({@link MachineType#energyPerTick} a tick while working, from Tech Reborn's cables and generators through
 * NeoForge's energy, or BuildCraft's MJ): without either, its progress pauses. A chance output (its nuggets) uses up the input whether or
 * not it comes out.
 * <p>
 * Hoppers, as seen facing the front: the input goes in on the left, the output comes out on the right.
 */
public final class ProcessingBlockEntity extends BaseContainerBlockEntity implements WorldlyContainer {

    public static final int INPUT_SLOT = 0, OUTPUT_SLOT = 1;
    // Machines that use water: a slot for water buckets and one for the emptied buckets
    public static final int WATER_INPUT_SLOT = 2, WATER_OUTPUT_SLOT = 3;
    // What the screen is told: progress, the selected output, Start pressed, how many outputs there are to choose from, and the water and
    // energy, each in two 16-bit halves (the game sends a menu's values as 16 bits; see ProcessingMenu#value)
    public static final int DATA_PROGRESS = 0, DATA_SELECTED = 1, DATA_STARTED = 2, DATA_CHOICES = 3, DATA_WATER = 4, DATA_ENERGY = 6,
        DATA_COUNT = 8;
    // How often a machine with a working sound plays it while working, as 3.5's
    private static final int SOUND_INTERVAL = 20;
    private static final int BUCKET = 1000;
    private static final int[] INPUT = {INPUT_SLOT}, OUTPUT = {OUTPUT_SLOT}, NONE = {};
    private static final String PROGRESS = "Progress", SELECTED = "Selected", STARTED = "Started", WATER = "Water", ENERGY = "Energy";

    private NonNullList<ItemStack> items = NonNullList.withSize(this.slotCount(), ItemStack.EMPTY);
    // What the selected recipe makes, shown on the screen (not kept)
    private final SimpleContainer preview = new SimpleContainer(1);
    private int progress;
    // Which of the input's recipes is made (the screen's output selector)
    private int selected;
    // Whether the player pressed Start (only needed when the input has a choice, see MachineType#startOnChoice)
    private boolean started;
    // The selected recipe and how many there were, worked out again when the input or the selection changes
    private @Nullable ProcessingRecipe recipe;
    private int choices;
    private boolean recipeDirty = true;
    // The input the selection was made for: a different item starts again at its first output (and has to be started again)
    private ItemStack selectedFor = ItemStack.EMPTY;
    /** Client only: the angle of the machine's spinning part, kept when it stops so the part doesn't snap back. */
    public float spinAngle;

    // Water, for machines that use it: only water goes in, and nothing outside the machine takes it back out
    private final @Nullable WaterTank water = this.type().usesWater() ? new WaterTank(this.type().waterCapacity()) : null;
    private final @Nullable ResourceHandler<FluidResource> waterAccess = this.water == null ? null : new WaterAccess(this.water);
    // Power, for machines that need it: taken in from anything that gives NeoForge's energy (or BuildCraft's MJ), never given out
    private final @Nullable Energy energy = this.type().usesEnergy() ? new Energy(this.type().energyCapacity()) : null;

    private final ContainerData data = new ContainerData() {
        @Override
        public int get(final int index) {
            final ProcessingBlockEntity machine = ProcessingBlockEntity.this;
            return switch (index) {
                case DATA_PROGRESS -> machine.progress;
                case DATA_SELECTED -> machine.selected;
                case DATA_STARTED -> machine.started ? 1 : 0;
                case DATA_CHOICES -> machine.choices;
                case DATA_WATER -> machine.water() & 0xFFFF;
                case DATA_WATER + 1 -> machine.water() >>> 16;
                case DATA_ENERGY -> machine.energyStored() & 0xFFFF;
                case DATA_ENERGY + 1 -> machine.energyStored() >>> 16;
                default -> 0;
            };
        }

        @Override
        public void set(final int index, final int value) {
            // The server's values only
        }

        @Override
        public int getCount() {
            return DATA_COUNT;
        }
    };

    public ProcessingBlockEntity(final BlockPos pos, final BlockState state) {
        super(Machines.blockEntityType(), pos, state);
    }

    public MachineType type() {
        return this.getBlockState().getBlock() instanceof final ProcessingBlock block ? block.type() : MachineType.SEED_PROCESSOR;
    }

    private int slotCount() {
        return this.type().usesWater() ? 4 : 2;
    }

    /**
     * @return the water in the tank, in mB (0 for machines that don't use water)
     */
    public int water() {
        return this.water == null ? 0 : this.water.getAmountAsInt(0);
    }

    private int energyStored() {
        return this.energy == null ? 0 : (int) this.energy.getAmountAsLong();
    }

    // ---- Capabilities

    /**
     * Pipes fill the tank (from any side); nothing takes water out. Null for machines that don't use water.
     */
    public @Nullable ResourceHandler<FluidResource> waterHandler() {
        return this.waterAccess;
    }

    /**
     * Power goes in (Tech Reborn's cables and generators); none comes out. Null for machines that need no power.
     */
    public @Nullable EnergyHandler energyHandler() {
        return this.energy;
    }

    /**
     * Power from BuildCraft, already in the machine's units ({@link MachinesMj}).
     *
     * @return how much was (or, simulating, would be) taken
     */
    int receiveEnergy(final int amount, final boolean simulate) {
        if (this.energy == null || amount <= 0) {
            return 0;
        }
        final int taken = Math.min(amount, (int) (this.energy.getCapacityAsLong() - this.energy.getAmountAsLong()));
        if (!simulate && taken > 0) {
            this.energy.set((int) this.energy.getAmountAsLong() + taken);
        }
        return taken;
    }

    /**
     * @return the room for power, in the machine's units (what BuildCraft is asked for)
     */
    int energyRoom() {
        return this.energy == null ? 0 : (int) (this.energy.getCapacityAsLong() - this.energy.getAmountAsLong());
    }

    // ---- Working

    void serverTick(final ServerLevel level) {
        this.fillFromBuckets();
        final RecipeManager recipes = level.recipeAccess();
        this.refreshRecipe(recipes);
        boolean worked = false;
        if (!this.canProcess()) {
            // Nothing to make (or nowhere to put it): start over next time, like a furnace
            if (this.progress != 0) {
                this.progress = 0;
                this.setChanged();
            }
        } else if (this.usePower()) {
            // Without power progress simply pauses
            worked = true;
            this.progress++;
            final @Nullable Identifier sound = this.type().sound();
            if (sound != null && level.getGameTime() % SOUND_INTERVAL == 0) {
                BuiltInRegistries.SOUND_EVENT.getOptional(sound).ifPresent(event -> this.playSound(level, event));
            }
            if (this.progress >= this.type().processTicks()) {
                this.process(level.getRandom());
                this.progress = 0;
                // The input just changed: check against what's left
                this.refreshRecipe(recipes);
            }
            this.setChanged();
        }
        // Working, and able to keep going: checked after an operation, so it stays on straight into the next instead of flickering
        final boolean active = worked && this.canProcess();
        final BlockState state = this.getBlockState();
        if (state.getBlock() instanceof ProcessingBlock && state.getValue(ProcessingBlock.ACTIVE) != active) {
            level.setBlock(this.worldPosition, state.setValue(ProcessingBlock.ACTIVE, active), Block.UPDATE_ALL);
        }
    }

    private void playSound(final ServerLevel level, final SoundEvent event) {
        level.playSound(null, this.worldPosition, event, SoundSource.BLOCKS, 1f, 1f);
    }

    /**
     * @return whether there's power for this tick's work (taking it), or none is needed
     */
    private boolean usePower() {
        if (this.energy == null) {
            return true;
        }
        final int needed = this.type().energyPerTick();
        final int stored = (int) this.energy.getAmountAsLong();
        if (stored < needed) {
            return false;
        }
        this.energy.set(stored - needed);
        return true;
    }

    /**
     * A water bucket in the water slot goes into the tank when there's room, its empty bucket to the slot below.
     */
    private void fillFromBuckets() {
        if (this.water == null) {
            return;
        }
        final ItemStack full = this.items.get(WATER_INPUT_SLOT);
        if (!full.is(Items.WATER_BUCKET) || this.type().waterCapacity() - this.water() < BUCKET) {
            return;
        }
        final ItemStack emptied = this.items.get(WATER_OUTPUT_SLOT);
        if (!emptied.isEmpty() && (!emptied.is(Items.BUCKET) || emptied.getCount() >= emptied.getMaxStackSize())) {
            return;
        }
        this.water.fill(BUCKET);
        full.shrink(1);
        if (emptied.isEmpty()) {
            this.items.set(WATER_OUTPUT_SLOT, new ItemStack(Items.BUCKET));
        } else {
            emptied.grow(1);
        }
        this.setChanged();
    }

    private void refreshRecipe(final RecipeManager recipes) {
        if (!this.recipeDirty) {
            return;
        }
        this.recipeDirty = false;
        final ItemStack input = this.items.get(INPUT_SLOT);
        // An empty slot keeps the selection (and Start), so refills of the same item carry on; a different item starts over, unless the
        // machine's outputs are modes (the wash plant's)
        if (!input.isEmpty() && !ItemStack.isSameItemSameComponents(input, this.selectedFor)) {
            if (!this.type().recipes().keepsSelection()) {
                this.selected = 0;
                this.started = false;
            }
            this.selectedFor = input.copyWithCount(1);
        }
        final List<ProcessingRecipe> found = this.type().recipes().recipesFor(recipes, input);
        this.choices = found.size();
        if (found.isEmpty()) {
            this.recipe = null;
        } else {
            if (this.selected >= found.size()) {
                this.selected = 0;
            }
            this.recipe = found.get(this.selected);
        }
        this.preview.setItem(0, this.recipe == null ? ItemStack.EMPTY : this.recipe.output());
    }

    private boolean needsStart() {
        return this.type().startOnChoice() && this.choices > 1;
    }

    private boolean canProcess() {
        if (this.recipe == null || this.items.get(INPUT_SLOT).getCount() < this.recipe.inputCount()) {
            return false;
        }
        // A choice of outputs: wait until the player has picked one and pressed Start
        if (this.needsStart() && !this.started) {
            return false;
        }
        if (this.water != null && this.water() < this.type().waterPerOperation()) {
            return false;
        }
        final ItemStack output = this.recipe.output();
        final ItemStack current = this.items.get(OUTPUT_SLOT);
        return current.isEmpty() || ItemStack.isSameItemSameComponents(current, output)
            && current.getCount() + output.getCount() <= Math.min(current.getMaxStackSize(), this.getMaxStackSize());
    }

    private void process(final RandomSource random) {
        final ProcessingRecipe recipe = this.recipe;
        if (recipe == null) {
            return;
        }
        // Chance recipes (the wash plant's nuggets) use up the input whether or not they make anything
        if (recipe.chance() >= 1 || random.nextDouble() < recipe.chance()) {
            final ItemStack output = recipe.output();
            final ItemStack current = this.items.get(OUTPUT_SLOT);
            if (current.isEmpty()) {
                this.items.set(OUTPUT_SLOT, output);
            } else {
                current.grow(output.getCount());
            }
        }
        this.items.get(INPUT_SLOT).shrink(recipe.inputCount());
        if (this.water != null) {
            this.water.drain(this.type().waterPerOperation());
        }
        this.recipeDirty = true;
    }

    /**
     * The previous ({@code -1}) or next ({@code 1}) output for the input, starting the operation over.
     */
    void cycleSelection(final int direction) {
        if (this.choices < 2) {
            return;
        }
        this.selected = Math.floorMod(this.selected + direction, this.choices);
        this.progress = 0;
        this.recipeDirty = true;
        this.setChanged();
    }

    /**
     * Start / Stop from the screen. Stopping throws away the operation's progress.
     */
    void toggleStarted() {
        this.started = !this.started;
        if (!this.started) {
            this.progress = 0;
        }
        this.setChanged();
    }

    // ---- Container

    @Override
    protected NonNullList<ItemStack> getItems() {
        return this.items;
    }

    @Override
    protected void setItems(final NonNullList<ItemStack> items) {
        this.items = items;
        this.recipeDirty = true;
    }

    @Override
    public int getContainerSize() {
        return this.slotCount();
    }

    @Override
    public void setItem(final int slot, final ItemStack stack) {
        super.setItem(slot, stack);
        if (slot == INPUT_SLOT) {
            this.recipeDirty = true;
        }
    }

    @Override
    public ItemStack removeItem(final int slot, final int count) {
        final ItemStack removed = super.removeItem(slot, count);
        if (slot == INPUT_SLOT) {
            this.recipeDirty = true;
        }
        return removed;
    }

    @Override
    public void setChanged() {
        super.setChanged();
        // Slots change their stack in place (a player adding to a stack); the recipe is checked again
        this.recipeDirty = true;
    }

    @Override
    public boolean canPlaceItem(final int slot, final ItemStack stack) {
        if (slot == WATER_INPUT_SLOT) {
            return this.water != null && stack.is(Items.WATER_BUCKET);
        }
        return slot == INPUT_SLOT && this.level instanceof final ServerLevel serverLevel
            && this.type().recipes().isInput(serverLevel.recipeAccess(), stack);
    }

    @Override
    public int[] getSlotsForFace(final Direction side) {
        final Direction front = this.getBlockState().hasProperty(ProcessingBlock.FACING)
            ? this.getBlockState().getValue(ProcessingBlock.FACING) : Direction.NORTH;
        if (side == front.getClockWise()) {
            return INPUT;
        }
        return side == front.getCounterClockWise() ? OUTPUT : NONE;
    }

    @Override
    public boolean canPlaceItemThroughFace(final int slot, final ItemStack stack, final @Nullable Direction side) {
        return slot == INPUT_SLOT && this.canPlaceItem(slot, stack);
    }

    @Override
    public boolean canTakeItemThroughFace(final int slot, final ItemStack stack, final Direction side) {
        return slot == OUTPUT_SLOT;
    }

    @Override
    protected Component getDefaultName() {
        return this.getBlockState().getBlock().getName();
    }

    @Override
    protected AbstractContainerMenu createMenu(final int containerId, final Inventory inventory) {
        return new ProcessingMenu(Machines.menuType(), containerId, inventory, this, this.preview, this.data, this.type());
    }

    // ---- Saved

    @Override
    protected void saveAdditional(final ValueOutput output) {
        super.saveAdditional(output);
        ContainerHelper.saveAllItems(output, this.items);
        output.putInt(PROGRESS, this.progress);
        output.putInt(SELECTED, this.selected);
        output.putBoolean(STARTED, this.started);
        if (this.water != null) {
            output.putInt(WATER, this.water());
        }
        if (this.energy != null) {
            output.putInt(ENERGY, (int) this.energy.getAmountAsLong());
        }
    }

    @Override
    protected void loadAdditional(final ValueInput input) {
        super.loadAdditional(input);
        this.items = NonNullList.withSize(this.slotCount(), ItemStack.EMPTY);
        ContainerHelper.loadAllItems(input, this.items);
        this.progress = input.getIntOr(PROGRESS, 0);
        this.selected = input.getIntOr(SELECTED, 0);
        this.started = input.getBooleanOr(STARTED, false);
        if (this.water != null) {
            this.water.setAmount(input.getIntOr(WATER, 0));
        }
        if (this.energy != null) {
            this.energy.set(Math.max(0, Math.min(input.getIntOr(ENERGY, 0), this.type().energyCapacity())));
        }
        // The saved selection belongs to the saved input
        final ItemStack in = this.items.get(INPUT_SLOT);
        this.selectedFor = in.isEmpty() ? ItemStack.EMPTY : in.copyWithCount(1);
        this.recipeDirty = true;
    }

    /**
     * The water tank: water only, kept as an amount.
     */
    private final class WaterTank extends FluidStacksResourceHandler {

        private final FluidResource waterResource = FluidResource.of(Fluids.WATER);

        WaterTank(final int capacity) {
            super(1, capacity);
        }

        @Override
        public boolean isValid(final int index, final FluidResource resource) {
            return resource.is(Fluids.WATER);
        }

        void fill(final int amount) {
            this.setAmount(this.getAmountAsInt(0) + amount);
        }

        void drain(final int amount) {
            this.setAmount(this.getAmountAsInt(0) - amount);
        }

        void setAmount(final int amount) {
            final int clamped = Math.max(0, Math.min(amount, this.capacity));
            this.set(0, clamped == 0 ? FluidResource.EMPTY : this.waterResource, clamped);
        }

        @Override
        protected void onContentsChanged(final int index, final net.neoforged.neoforge.fluids.FluidStack previous) {
            ProcessingBlockEntity.this.setChanged();
        }
    }

    /**
     * What pipes see of the tank: they can fill it, not empty it.
     */
    private static final class WaterAccess implements ResourceHandler<FluidResource> {

        private final WaterTank tank;

        WaterAccess(final WaterTank tank) {
            this.tank = tank;
        }

        @Override
        public int size() {
            return this.tank.size();
        }

        @Override
        public FluidResource getResource(final int index) {
            return this.tank.getResource(index);
        }

        @Override
        public long getAmountAsLong(final int index) {
            return this.tank.getAmountAsLong(index);
        }

        @Override
        public long getCapacityAsLong(final int index, final FluidResource resource) {
            return this.tank.getCapacityAsLong(index, resource);
        }

        @Override
        public boolean isValid(final int index, final FluidResource resource) {
            return this.tank.isValid(index, resource);
        }

        @Override
        public int insert(final int index, final FluidResource resource, final int amount, final TransactionContext transaction) {
            return this.tank.insert(index, resource, amount, transaction);
        }

        @Override
        public int extract(final int index, final FluidResource resource, final int amount, final TransactionContext transaction) {
            return 0;
        }
    }

    /**
     * The power buffer: takes power in, never gives it out.
     */
    private final class Energy extends SimpleEnergyHandler {

        Energy(final int capacity) {
            super(capacity, ProcessingBlockEntity.this.type().maxEnergyIn(), 0);
        }

        @Override
        protected void onEnergyChanged(final int previous) {
            ProcessingBlockEntity.this.setChanged();
        }
    }
}
