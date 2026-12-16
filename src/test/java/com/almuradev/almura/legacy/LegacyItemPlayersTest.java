package com.almuradev.almura.legacy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * A dropped item's thrower and owner, which 1.12 saved as player names: 26.3 reads them as UUIDs, and failed to read every converted
 * chunk holding such an item ("Failed to decode value '"BoreaAryalis"' from field 'Thrower': Not a list").
 */
final class LegacyItemPlayersTest {

    private static final UUID BOREA = UUID.fromString("0f6b4d2e-1c3a-4e5f-9a7b-2c8d1e0f3a4b");
    // 1.12.2's data version
    private static final int LEGACY_VERSION = 1343;

    @Test
    void knownNamesBecomeUuidsThatSurviveTheUpgrade() {
        final CompoundTag item = LegacyItemPlayersTest.item();
        item.putString("Thrower", "BoreaAryalis");
        item.putString("Owner", "boreaaryalis");

        LegacyItemPlayersTest.converter().itemPlayers(item);
        final CompoundTag upgraded = LegacyItemPlayersTest.upgrade(item);

        assertEquals(Optional.of(LegacyItemPlayersTest.BOREA), upgraded.read("Thrower", UUIDUtil.CODEC), "thrower after the upgrade");
        assertEquals(Optional.of(LegacyItemPlayersTest.BOREA), upgraded.read("Owner", UUIDUtil.CODEC), "owner after the upgrade");
    }

    @Test
    void unknownNamesAreLeftOut() {
        final CompoundTag item = LegacyItemPlayersTest.item();
        item.putString("Thrower", "TheChomper");

        LegacyItemPlayersTest.converter().itemPlayers(item);
        final CompoundTag upgraded = LegacyItemPlayersTest.upgrade(item);

        assertFalse(upgraded.contains("Thrower"), "an unknown thrower was kept: " + upgraded.get("Thrower"));
        assertEquals("minecraft:stone", upgraded.getCompoundOrEmpty("Item").getStringOr("id", ""), "the item itself");
    }

    private static LegacyWorldConverter converter() {
        final LegacyWorldConverter converter = new LegacyWorldConverter(Map.of(), Map.of(), Identifier.withDefaultNamespace("overworld"));
        converter.players(Map.of("boreaaryalis", LegacyItemPlayersTest.BOREA));
        return converter;
    }

    /** A dropped stone as 1.12 saved it */
    private static CompoundTag item() {
        final CompoundTag stack = new CompoundTag();
        stack.putString("id", "minecraft:stone");
        stack.putByte("Count", (byte) 1);
        stack.putShort("Damage", (short) 0);
        final CompoundTag item = new CompoundTag();
        item.putString("id", "minecraft:item");
        item.putLong("UUIDMost", 1L);
        item.putLong("UUIDLeast", 2L);
        item.put("Item", stack);
        return item;
    }

    /** The game's own upgrade of a 1.12 entity, as a chunk's entities get it */
    private static CompoundTag upgrade(final CompoundTag entity) {
        final int target = SharedConstants.getCurrentVersion().dataVersion().version();
        final CompoundTag chunk = (CompoundTag) DataFixers.getDataFixer().update(References.ENTITY_CHUNK,
            new Dynamic<>(NbtOps.INSTANCE, LegacyItemPlayersTest.wrap(entity)), LegacyItemPlayersTest.LEGACY_VERSION, target).getValue();
        return chunk.getListOrEmpty("Entities").getCompound(0).orElseThrow();
    }

    /** An entity chunk holding just this entity, the form the game upgrades entities in */
    private static CompoundTag wrap(final CompoundTag entity) {
        final CompoundTag chunk = new CompoundTag();
        final net.minecraft.nbt.ListTag entities = new net.minecraft.nbt.ListTag();
        entities.add(entity);
        chunk.put("Entities", entities);
        return chunk;
    }
}
