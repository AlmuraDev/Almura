/*
 * This file is part of Almura.
 *
 * Copyright (c) AlmuraDev <https://github.com/AlmuraDev/>
 *
 * All Rights Reserved.
 */
package com.almuradev.almura.mixin;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerInterface;
import net.minecraft.server.rcon.NetworkDataOutputStream;
import net.minecraft.server.rcon.thread.QueryThreadGs4;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.io.IOException;
import java.net.DatagramPacket;

/**
 * The query thread copies the player limit and MOTD when the server starts: read again for each request, so what Server Control changes
 * shows in the multiplayer list without a restart. The full answer also says whether the whitelist is on, which Almura's server list
 * shows as a lock.
 */
@Mixin(QueryThreadGs4.class)
public abstract class QueryThreadGs4Mixin {

    @Shadow @Final @Mutable private int maxPlayers;
    @Shadow @Final @Mutable private String serverName;
    @Shadow @Final private ServerInterface serverInterface;
    @Shadow @Final private NetworkDataOutputStream rulesResponse;

    @Inject(method = "processPacket", at = @At("HEAD"))
    private void almura$refresh(final DatagramPacket packet, final CallbackInfoReturnable<Boolean> cir) {
        this.maxPlayers = this.serverInterface.getMaxPlayers();
        this.serverName = this.serverInterface.getServerName();
    }

    // After the host's IP, the last of the rules before the players
    @Inject(method = "buildRuleResponse", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/rcon/NetworkDataOutputStream;writeString(Ljava/lang/String;)V", ordinal = 20, shift = At.Shift.AFTER))
    private void almura$whitelist(final DatagramPacket packet, final CallbackInfoReturnable<byte[]> cir) throws IOException {
        this.rulesResponse.writeString("whitelist");
        this.rulesResponse.writeString(String.valueOf(this.serverInterface instanceof MinecraftServer server && server.isUsingWhitelist()));
    }
}
