/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.feature.machine;

import com.almuradev.almura.Almura;
import net.minecraft.core.Direction;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.BlockCapability;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;

/**
 * BuildCraft's power (MJ) into the machines that need power (the wash plant), when BuildCraft is loaded: each such machine is one of
 * BuildCraft's MJ receivers, its engines and power pipes connecting to it. BuildCraft's API is only reached at runtime (by reflection), so
 * Almura builds and runs without BuildCraft.
 * <p>
 * MJ becomes the machine's power at BuildCraft's own rate for NeoForge's energy ({@code MjAPI.getRfConversion()}).
 */
final class MachinesMj {

    private static final String MJ_API = "buildcraft.api.mj.MjAPI";
    private static final String RECEIVER = "buildcraft.api.mj.IMjReceiver";

    private MachinesMj() {
    }

    @SuppressWarnings("unchecked")
    static void register(final RegisterCapabilitiesEvent event) {
        if (!ModList.get().isLoaded("buildcraftcore")) {
            return;
        }
        try {
            final Class<?> api = Class.forName(MJ_API);
            final Class<?> receiver = Class.forName(RECEIVER);
            final BlockCapability<Object, Direction> capability = (BlockCapability<Object, Direction>) api.getField("CAP_RECEIVER").get(null);
            final Object conversion = api.getMethod("getRfConversion").invoke(null);
            final long microMjPerUnit = Math.max(1L, conversion.getClass().getField("mjPerRf").getLong(conversion));
            event.registerBlockEntity(capability, Machines.blockEntityType(), (machine, side) -> machine.type().usesEnergy()
                ? Proxy.newProxyInstance(receiver.getClassLoader(), new Class<?>[] {receiver}, new Receiver(machine, microMjPerUnit))
                : null);
            Almura.LOGGER.info("Machines take BuildCraft's MJ ({} micro-MJ a unit of power)", microMjPerUnit);
        } catch (final ReflectiveOperationException | LinkageError | ClassCastException e) {
            Almura.LOGGER.warn("Couldn't hook the machines into BuildCraft's MJ; they still take NeoForge's energy", e);
        }
    }

    /**
     * BuildCraft's {@code IMjReceiver} (and {@code IMjConnector}) for one machine.
     */
    private record Receiver(ProcessingBlockEntity machine, long microMjPerUnit) implements InvocationHandler {

        @Override
        public Object invoke(final Object proxy, final Method method, final Object[] args) {
            return switch (method.getName()) {
                // How much it would take, in micro-MJ
                case "getPowerRequested" -> (long) this.machine.energyRoom() * this.microMjPerUnit;
                // Takes what fits; BuildCraft gets back what didn't (in micro-MJ)
                case "receivePower" -> {
                    final long offered = (Long) args[0];
                    final boolean simulate = (Boolean) args[1];
                    final int units = (int) Math.min(Integer.MAX_VALUE, offered / this.microMjPerUnit);
                    final int taken = this.machine.receiveEnergy(units, simulate);
                    yield offered - taken * this.microMjPerUnit;
                }
                case "canConnect", "canReceive" -> true;
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy == args[0];
                case "toString" -> "Almura machine MJ receiver at " + this.machine.getBlockPos().toShortString();
                default -> null;
            };
        }
    }
}
