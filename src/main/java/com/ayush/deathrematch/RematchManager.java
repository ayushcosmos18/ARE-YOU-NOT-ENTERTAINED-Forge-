package com.ayush.deathrematch;

import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.stats.Stats;
import net.minecraft.world.Containers;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Core state machine and lifecycle manager for Death Rematch.
 */
public final class RematchManager {
    public static final int OFFER_DURATION_TICKS = 30 * 20;     // 30s for victim to raise challenge
    public static final int PROMPT_DURATION_TICKS = 30 * 20;    // 30s for killer to accept/decline
    public static final int COUNTDOWN_DURATION_TICKS = 5 * 20;  // 5s
    public static final int FIGHT_DURATION_TICKS = 3 * 60 * 20; // 3m

    private static volatile boolean internalTeleport = false;

    private RematchManager() {}

    public static boolean isInternalTeleport() {
        return internalTeleport;
    }

    public static RematchSavedData data(MinecraftServer server) {
        return RematchSavedData.get(server);
    }

    public static boolean isDuelist(RematchSavedData data, UUID playerId) {
        if (data.state == RematchState.IDLE) {
            return false;
        }
        return playerId.equals(data.victimId) || playerId.equals(data.killerId);
    }

    public static boolean isLockedKiller(RematchSavedData data, UUID playerId) {
        return (data.state == RematchState.PROMPTED || data.state == RematchState.PREPARING)
                && playerId.equals(data.killerId);
    }

    public static boolean isActiveArenaFight(RematchSavedData data) {
        return data.state == RematchState.PREPARING && data.countdownTicksRemaining > 0
                || data.state == RematchState.FIGHTING;
    }

    public static boolean isFighterInArena(RematchSavedData data, UUID playerId) {
        return isActiveArenaFight(data) && isDuelist(data, playerId);
    }

    /**
     * Generates (or rebuilds) the weathered Roman Colosseum far out in The End
     * and binds the rematch arena & chamber gates to it.
     */
    public static boolean setupEndColosseum(MinecraftServer server) {
        ServerLevel endLevel = server.getLevel(Level.END);
        if (endLevel == null) {
            return false;
        }
        BlockPos center = ColosseumBuilder.DEFAULT_CENTER;
        ColosseumBuilder.build(endLevel, center);

        RematchSavedData data = data(server);
        data.arenaSet = true;
        data.arenaDimension = Level.END;
        data.useColosseum = true;
        data.colosseumCenter = center;
        data.arenaPos1 = ColosseumBuilder.getVictimSpawn(center);
        data.arenaPos2 = ColosseumBuilder.getKillerSpawn(center);
        data.setDirty();
        return true;
    }

    private static void setColosseumGates(MinecraftServer server, RematchSavedData data, boolean closed, boolean withEffects) {
        if (!data.useColosseum) {
            return;
        }
        ServerLevel level = server.getLevel(data.arenaDimension);
        if (level != null) {
            ColosseumBuilder.setGates(level, data.colosseumCenter, closed, withEffects);
        }
    }

    /**
     * Called on server startup to safely recover from any crash or mid-duel stop.
     */
    public static void onServerStarted(MinecraftServer server) {
        RematchSavedData data = data(server);
        if (data.state != RematchState.IDLE) {
            DeathRematchMod.LOGGER.warn("Recovering from interrupted rematch in state {} — canceling and restoring players.", data.state);
            cancelAndRestoreAll(server, "Server restarted — rematch canceled and players restored.");
        }
        setColosseumGates(server, data, true, false);
    }

    /**
     * Called when a player dies to another player in IDLE state.
     * Records death counters before Minecraft increments them, holds drops,
     * and offers the VICTIM the choice to raise a rematch challenge.
     * The killer's inventory is NOT locked until the victim actually raises the challenge.
     */
    public static void beginOfferFromKill(MinecraftServer server, ServerPlayer victim, ServerPlayer killer) {
        RematchSavedData data = data(server);
        if (!data.enabled || !data.arenaSet || data.state != RematchState.IDLE) {
            return;
        }
        if (victim.getUUID().equals(killer.getUUID())) {
            return;
        }

        // Capture pre-kill death counts BEFORE Minecraft increments them
        int preDeaths = victim.getStats().getValue(Stats.CUSTOM.get(Stats.DEATHS));
        Map<String, Integer> preScoreboard = new HashMap<>();
        Scoreboard scoreboard = server.getScoreboard();
        for (Objective objective : scoreboard.getObjectives()) {
            if (objective.getCriteria() == ObjectiveCriteria.DEATH_COUNT) {
                int val = scoreboard.getOrCreatePlayerScore(victim.getScoreboardName(), objective).getScore();
                preScoreboard.put(objective.getName(), val);
            }
        }

        boolean keepInv = server.getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY);

        data.state = RematchState.OFFERED;
        data.victimId = victim.getUUID();
        data.victimName = victim.getGameProfile().getName();
        data.killerId = killer.getUUID();
        data.killerName = killer.getGameProfile().getName();
        data.deathDimension = victim.level().dimension();
        data.deathX = victim.getX();
        data.deathY = victim.getY();
        data.deathZ = victim.getZ();
        data.victimPreKillDeaths = preDeaths;
        data.victimPreKillScoreboardDeaths = preScoreboard;
        data.keepInventoryAtKill = keepInv;
        data.victimRespawned = false;
        data.offerTicksRemaining = OFFER_DURATION_TICKS;
        data.promptTicksRemaining = 0;
        data.countdownTicksRemaining = 0;
        data.fightTicksRemaining = 0;
        data.heldVictimDrops.clear();
        data.victimSnapshot = null;
        data.killerSnapshot = null;
        data.setDirty();

        RematchMessages.sendVictimOfferPrompt(victim, data.killerName, keepInv);
    }

    /**
     * Victim chooses to raise the rematch challenge against their killer.
     * Transitions OFFERED -> PROMPTED and immediately locks the killer's inventory.
     */
    public static void handleChallenge(MinecraftServer server, ServerPlayer victim) {
        RematchSavedData data = data(server);
        if (data.state != RematchState.OFFERED || !victim.getUUID().equals(data.victimId)) {
            RematchMessages.sendError(victim, "You do not have a rematch to raise.");
            return;
        }

        ServerPlayer killer = data.killerId != null ? server.getPlayerList().getPlayer(data.killerId) : null;
        if (killer == null) {
            declineOrTimeout(server, data.killerName + " is offline — rematch canceled.");
            return;
        }

        data.state = RematchState.PROMPTED;
        data.offerTicksRemaining = 0;
        data.promptTicksRemaining = PROMPT_DURATION_TICKS;
        data.setDirty();

        // Force-close any open container the killer has right now so they can't stash loot!
        killer.closeContainer();
        killer.inventoryMenu.broadcastChanges();

        RematchMessages.sendChallengePrompt(killer, data.victimName, data.keepInventoryAtKill);
        RematchMessages.sendVictimWaiting(victim, data.killerName);
    }

    /**
     * Victim chooses not to raise a rematch challenge.
     * Drops held items at the death site and leaves the death standing.
     */
    public static void handleSkip(MinecraftServer server, ServerPlayer victim) {
        RematchSavedData data = data(server);
        if (data.state != RematchState.OFFERED || !victim.getUUID().equals(data.victimId)) {
            RematchMessages.sendError(victim, "You do not have a rematch to skip.");
            return;
        }
        declineOrTimeout(server, data.victimName + " skipped the rematch.");
    }

    /**
     * Captures the victim's drops during the original kill.
     */
    public static void captureVictimDrops(MinecraftServer server, List<ItemEntity> dropEntities) {
        RematchSavedData data = data(server);
        if (data.state != RematchState.OFFERED || data.keepInventoryAtKill) {
            return;
        }
        for (ItemEntity entity : dropEntities) {
            ItemStack stack = entity.getItem();
            if (!stack.isEmpty()) {
                data.heldVictimDrops.add(stack.copy());
            }
        }
        data.setDirty();
    }

    public static void handleAccept(MinecraftServer server, ServerPlayer player) {
        RematchSavedData data = data(server);
        if (data.state != RematchState.PROMPTED || !player.getUUID().equals(data.killerId)) {
            RematchMessages.sendError(player, "You do not have a pending rematch challenge.");
            return;
        }

        // Ensure no container is open when accepting
        player.closeContainer();

        data.state = RematchState.PREPARING;
        data.promptTicksRemaining = 0;
        data.countdownTicksRemaining = 0; // becomes > 0 once both players are alive and teleported
        data.setDirty();

        RematchMessages.broadcast(server,
                RematchMessages.text(data.killerName, RematchMessages.IVORY)
                        .append(RematchMessages.text(" accepted ", RematchMessages.SAGE))
                        .append(RematchMessages.text(data.victimName + "'s rematch.", RematchMessages.SLATE)));

        tryEnterArena(server);
    }

    public static void handleDecline(MinecraftServer server, ServerPlayer player) {
        RematchSavedData data = data(server);
        if (data.state != RematchState.PROMPTED || !player.getUUID().equals(data.killerId)) {
            RematchMessages.sendError(player, "You do not have a pending rematch challenge.");
            return;
        }
        declineOrTimeout(server, data.killerName + " declined the rematch.");
    }

    public static void onVictimRespawn(MinecraftServer server, ServerPlayer victim) {
        RematchSavedData data = data(server);
        if (data.state == RematchState.IDLE || !victim.getUUID().equals(data.victimId)) {
            return;
        }
        data.victimRespawned = true;
        data.setDirty();

        if (data.state == RematchState.OFFERED) {
            RematchMessages.sendVictimOfferPrompt(victim, data.killerName, data.keepInventoryAtKill);
        } else if (data.state == RematchState.PROMPTED) {
            RematchMessages.sendVictimWaiting(victim, data.killerName);
        } else if (data.state == RematchState.PREPARING && data.countdownTicksRemaining == 0) {
            tryEnterArena(server);
        }
    }

    private static void tryEnterArena(MinecraftServer server) {
        RematchSavedData data = data(server);
        if (data.state != RematchState.PREPARING || data.victimId == null || data.killerId == null) {
            return;
        }
        if (data.countdownTicksRemaining > 0) {
            return;
        }

        ServerPlayer victim = server.getPlayerList().getPlayer(data.victimId);
        ServerPlayer killer = server.getPlayerList().getPlayer(data.killerId);
        if (victim == null || killer == null) {
            declineOrTimeout(server, "A player disconnected before the rematch began.");
            return;
        }

        if (!victim.isAlive() || !data.victimRespawned) {
            RematchMessages.sendInfo(killer, "Waiting for " + data.victimName + " to respawn...");
            return;
        }

        ServerLevel arenaLevel = server.getLevel(data.arenaDimension);
        if (arenaLevel == null) {
            declineOrTimeout(server, "The rematch arena dimension could not be loaded.");
            return;
        }

        // Snapshot both players
        data.victimSnapshot = PlayerSnapshot.capture(victim);
        data.killerSnapshot = PlayerSnapshot.capture(killer);
        data.setDirty();

        // Clear both players, equip iron axe, heal/feed
        prepareFighter(victim);
        prepareFighter(killer);

        // Close the chamber portcullis gates before fighters spawn inside
        setColosseumGates(server, data, true, false);

        // Compute facing yaw so fighters look straight at each other across the pit
        double dx = data.arenaPos2.getX() - data.arenaPos1.getX();
        double dz = data.arenaPos2.getZ() - data.arenaPos1.getZ();
        float yaw1to2 = (float) (Math.atan2(-dx, dz) * (180.0 / Math.PI));
        float yaw2to1 = yaw1to2 + 180.0f;

        teleportInternal(victim, arenaLevel,
                data.arenaPos1.getX() + 0.5, data.arenaPos1.getY(), data.arenaPos1.getZ() + 0.5,
                yaw1to2, 0.0f);
        teleportInternal(killer, arenaLevel,
                data.arenaPos2.getX() + 0.5, data.arenaPos2.getY(), data.arenaPos2.getZ() + 0.5,
                yaw2to1, 0.0f);

        data.countdownTicksRemaining = COUNTDOWN_DURATION_TICKS;
        data.fightTicksRemaining = FIGHT_DURATION_TICKS;
        data.setDirty();

        RematchMessages.sendCountdownTick(victim, 5, data.useColosseum);
        RematchMessages.sendCountdownTick(killer, 5, data.useColosseum);
    }

    private static void prepareFighter(ServerPlayer player) {
        player.closeContainer();
        player.getInventory().clearContent();
        player.removeAllEffects();
        player.clearFire();
        player.setHealth(player.getMaxHealth());
        player.getFoodData().setFoodLevel(20);
        player.getFoodData().setSaturation(10.0f);
        player.getFoodData().setExhaustion(0.0f);
        player.fallDistance = 0.0f;
        player.setDeltaMovement(0, 0, 0);

        ItemStack axe = new ItemStack(Items.IRON_AXE);
        player.getInventory().setItem(0, axe);
        player.getInventory().selected = 0;
        player.inventoryMenu.broadcastChanges();
    }

    public static void tick(MinecraftServer server) {
        RematchSavedData data = data(server);
        if (data.state == RematchState.IDLE) {
            return;
        }

        if (data.state == RematchState.OFFERED) {
            data.offerTicksRemaining--;
            ServerPlayer victim = data.victimId != null ? server.getPlayerList().getPlayer(data.victimId) : null;
            if (victim != null && data.offerTicksRemaining > 0 && data.offerTicksRemaining % 20 == 0) {
                int secs = data.offerTicksRemaining / 20;
                if (secs == 15 || secs == 10 || secs <= 5) {
                    RematchMessages.sendActionBar(victim,
                            RematchMessages.text(secs + "s left to raise a rematch",
                                    secs <= 5 ? RematchMessages.CRIMSON : RematchMessages.SLATE));
                }
            }
            if (data.offerTicksRemaining <= 0) {
                declineOrTimeout(server, data.victimName + " did not raise a rematch.");
            }
            return;
        }

        if (data.state == RematchState.PROMPTED) {
            data.promptTicksRemaining--;
            ServerPlayer killer = data.killerId != null ? server.getPlayerList().getPlayer(data.killerId) : null;

            if (killer != null && data.promptTicksRemaining > 0 && data.promptTicksRemaining % 20 == 0) {
                int secs = data.promptTicksRemaining / 20;
                if (secs == 15 || secs == 10 || secs <= 5) {
                    RematchMessages.sendActionBar(killer,
                            RematchMessages.text(secs + "s to respond  ·  inventory locked",
                                    secs <= 5 ? RematchMessages.CRIMSON : RematchMessages.SLATE));
                    if (secs <= 5) {
                        RematchMessages.playSound(killer, SoundEvents.NOTE_BLOCK_HAT.value(), 0.4f, 1.1f);
                    }
                }
            }

            if (data.promptTicksRemaining <= 0) {
                declineOrTimeout(server, data.killerName + " did not respond in time.");
            }
            return;
        }

        if (data.state == RematchState.PREPARING) {
            if (data.countdownTicksRemaining > 0) {
                data.countdownTicksRemaining--;
                ServerPlayer victim = data.victimId != null ? server.getPlayerList().getPlayer(data.victimId) : null;
                ServerPlayer killer = data.killerId != null ? server.getPlayerList().getPlayer(data.killerId) : null;

                if (victim != null && killer != null) {
                    if (data.countdownTicksRemaining > 0 && data.countdownTicksRemaining % 20 == 0) {
                        int secs = data.countdownTicksRemaining / 20;
                        RematchMessages.sendCountdownTick(victim, secs, data.useColosseum);
                        RematchMessages.sendCountdownTick(killer, secs, data.useColosseum);
                    } else if (data.countdownTicksRemaining == 0) {
                        data.state = RematchState.FIGHTING;
                        data.setDirty();
                        // Slam open the chamber gates so both gladiators rush into the pit!
                        setColosseumGates(server, data, false, true);
                        RematchMessages.sendFightStart(victim, data.killerName, data.useColosseum);
                        RematchMessages.sendFightStart(killer, data.victimName, data.useColosseum);
                    }
                }
                enforceArenaPerimeter(server, data);
            }
            return;
        }

        if (data.state == RematchState.FIGHTING) {
            data.fightTicksRemaining--;
            ServerPlayer victim = data.victimId != null ? server.getPlayerList().getPlayer(data.victimId) : null;
            ServerPlayer killer = data.killerId != null ? server.getPlayerList().getPlayer(data.killerId) : null;

            // Update live action bar HUD every 10 ticks (0.5s)
            if (data.fightTicksRemaining % 10 == 0 && victim != null && killer != null) {
                String timeStr = RematchMessages.formatTime(data.fightTicksRemaining);
                boolean lowTime = data.fightTicksRemaining <= 30 * 20;
                TextColor timeColor = lowTime ? RematchMessages.CRIMSON : RematchMessages.GOLD;

                RematchMessages.sendActionBar(victim, buildHud(timeStr, timeColor, data.killerName, killer.getHealth()));
                RematchMessages.sendActionBar(killer, buildHud(timeStr, timeColor, data.victimName, victim.getHealth()));
            }

            enforceArenaPerimeter(server, data);

            if (data.fightTicksRemaining <= 0) {
                timeoutFighting(server);
            }
        }
    }

    private static Component buildHud(String timeStr, TextColor timeColor, String opponentName, float opponentHealth) {
        String hp = String.format("%.1f", Math.max(0.0f, opponentHealth));
        return RematchMessages.text(timeStr, timeColor)
                .append(RematchMessages.text("  ·  ", RematchMessages.DARK))
                .append(RematchMessages.text(opponentName + " ", RematchMessages.IVORY))
                .append(RematchMessages.text(hp + " hp", RematchMessages.SLATE));
    }

    private static void enforceArenaPerimeter(MinecraftServer server, RematchSavedData data) {
        if (!data.arenaSet) {
            return;
        }
        ServerLevel arenaLevel = server.getLevel(data.arenaDimension);
        if (arenaLevel == null) {
            return;
        }
        double cx = data.getArenaCenterX();
        double cy = data.getArenaCenterY();
        double cz = data.getArenaCenterZ();
        double radius = data.getArenaRadius();
        double radiusSq = radius * radius;

        for (ServerPlayer player : arenaLevel.players()) {
            if (isDuelist(data, player.getUUID())) {
                continue;
            }
            double dx = player.getX() - cx;
            double dy = player.getY() - cy;
            double dz = player.getZ() - cz;
            double distSq = dx * dx + dy * dy + dz * dz;
            if (distSq < radiusSq) {
                double dist = Math.sqrt(dx * dx + dz * dz);
                if (dist < 0.01) {
                    dx = 1.0;
                    dz = 0.0;
                    dist = 1.0;
                }
                double pushDist = radius + 2.5;
                double tx = cx + (dx / dist) * pushDist;
                double tz = cz + (dz / dist) * pushDist;
                teleportInternal(player, arenaLevel, tx, Math.max(player.getY(), cy), tz, player.getYRot(), player.getXRot());
                RematchMessages.sendDuelBlockedNotice(player, "A rematch duel is in progress — you cannot enter the arena!");
            }
        }
    }

    public static void declineOrTimeout(MinecraftServer server, String reason) {
        RematchSavedData data = data(server);
        if (data.state == RematchState.IDLE) {
            return;
        }

        // Drop held victim items at original death site
        if (!data.keepInventoryAtKill && !data.heldVictimDrops.isEmpty()) {
            dropItemsAt(server, data.deathDimension, data.deathX, data.deathY, data.deathZ, data.heldVictimDrops);
        }

        RematchMessages.broadcast(server,
                RematchMessages.text(reason, RematchMessages.SLATE)
                        .append(RematchMessages.text(data.keepInventoryAtKill ? " Death stands." : " Loot dropped.",
                                RematchMessages.DARK)));

        data.clearDuelState();
    }

    public static void timeoutFighting(MinecraftServer server) {
        RematchSavedData data = data(server);
        if (data.state == RematchState.IDLE) {
            return;
        }
        data.state = RematchState.RESOLVING;
        data.setDirty();

        // Restore both players to their pre-duel state
        restorePlayerOrQueue(server, data, data.victimId, data.victimSnapshot, null, true, false,
                "The rematch timed out (3m). You have been restored.");
        restorePlayerOrQueue(server, data, data.killerId, data.killerSnapshot, null, true, false,
                "The rematch timed out (3m). You have been restored.");

        // Treat as decline: drop victim's held items at death location
        if (!data.keepInventoryAtKill && !data.heldVictimDrops.isEmpty()) {
            dropItemsAt(server, data.deathDimension, data.deathX, data.deathY, data.deathZ, data.heldVictimDrops);
        }

        RematchMessages.broadcast(server,
                RematchMessages.text("Time expired — rematch drawn, players restored.", RematchMessages.SLATE));

        setColosseumGates(server, data, true, false);
        data.clearDuelState();
    }

    public static void resolveDuel(MinecraftServer server, UUID winnerId, UUID loserId, @Nullable String overrideBroadcast) {
        RematchSavedData data = data(server);
        if (data.state == RematchState.IDLE || data.state == RematchState.RESOLVING) {
            return;
        }
        data.state = RematchState.RESOLVING;
        data.setDirty();

        boolean victimWon = winnerId.equals(data.victimId);
        boolean keepInv = data.keepInventoryAtKill;

        PlayerSnapshot winnerSnap = victimWon ? data.victimSnapshot : data.killerSnapshot;
        PlayerSnapshot loserSnap = victimWon ? data.killerSnapshot : data.victimSnapshot;

        List<ItemStack> loserSpoils = new ArrayList<>();
        if (!keepInv) {
            if (victimWon) {
                if (loserSnap != null) {
                    loserSpoils.addAll(loserSnap.collectAllItems());
                }
            } else {
                for (ItemStack stack : data.heldVictimDrops) {
                    if (!stack.isEmpty()) {
                        loserSpoils.add(stack.copy());
                    }
                }
            }
        }

        // Restore winner
        List<ItemStack> winnerOverrideItems = (!keepInv && victimWon)
                ? copyItemList(data.heldVictimDrops)
                : null;
        boolean winnerKeepSnapItems = keepInv || !victimWon;

        restorePlayerOrQueue(server, data, winnerId, winnerSnap, winnerOverrideItems, winnerKeepSnapItems, victimWon,
                victimWon ? "You won the rematch! Your items and death count have been restored."
                        : "You won the rematch! Your inventory has been restored.");

        // Restore loser (with nothing if keepInv is false)
        restorePlayerOrQueue(server, data, loserId, loserSnap, null, keepInv, false,
                keepInv ? "You lost the rematch." : "You lost the rematch. Your inventory was claimed.");

        ServerPlayer winner = server.getPlayerList().getPlayer(winnerId);
        ServerPlayer loser = server.getPlayerList().getPlayer(loserId);

        if (winner != null) {
            RematchMessages.sendVictory(winner, victimWon, keepInv);
            // Place reward crate(s) beside the winner's return point
            if (!keepInv && !loserSpoils.isEmpty()) {
                BlockPos cratePos = placeRewardCrate(server, winner, loserSpoils);
                if (cratePos != null) {
                    RematchMessages.sendCrateNotice(winner, cratePos, loserSpoils.size());
                }
            }
        } else if (!keepInv && !loserSpoils.isEmpty() && winnerSnap != null) {
            // Winner offline? Place crate at their saved return point anyway
            ServerLevel retLevel = server.getLevel(winnerSnap.dimension);
            if (retLevel != null) {
                BlockPos base = BlockPos.containing(winnerSnap.x, winnerSnap.y, winnerSnap.z);
                placeRewardCrateAt(retLevel, base, loserSpoils);
            }
        }

        if (loser != null) {
            RematchMessages.sendDefeat(loser, keepInv);
        }

        // Broadcast sleek outcome
        if (overrideBroadcast != null) {
            RematchMessages.broadcast(server, RematchMessages.text(overrideBroadcast, RematchMessages.SLATE));
        } else if (victimWon) {
            RematchMessages.broadcast(server,
                    RematchMessages.text(data.victimName, RematchMessages.GOLD)
                            .append(RematchMessages.text(" beat ", RematchMessages.SLATE))
                            .append(RematchMessages.text(data.killerName, RematchMessages.IVORY))
                            .append(RematchMessages.text(" — death erased.", RematchMessages.SAGE)));
        } else {
            RematchMessages.broadcast(server,
                    RematchMessages.text(data.killerName, RematchMessages.GOLD)
                            .append(RematchMessages.text(" beat ", RematchMessages.SLATE))
                            .append(RematchMessages.text(data.victimName, RematchMessages.IVORY))
                            .append(RematchMessages.text(".", RematchMessages.SLATE)));
        }

        setColosseumGates(server, data, true, false);
        data.clearDuelState();
    }

    public static void cancelAndRestoreAll(MinecraftServer server, String reason) {
        RematchSavedData data = data(server);
        if (data.state == RematchState.IDLE) {
            return;
        }

        boolean hadArenaSnapshots = data.victimSnapshot != null || data.killerSnapshot != null;
        if (hadArenaSnapshots) {
            restorePlayerOrQueue(server, data, data.victimId, data.victimSnapshot, null, true, false, reason);
            restorePlayerOrQueue(server, data, data.killerId, data.killerSnapshot, null, true, false, reason);
        }

        // If victim's drops were held and not resolved, drop them safely at the original death location
        if (!data.keepInventoryAtKill && !data.heldVictimDrops.isEmpty()) {
            dropItemsAt(server, data.deathDimension, data.deathX, data.deathY, data.deathZ, data.heldVictimDrops);
        }

        RematchMessages.broadcast(server, RematchMessages.text(reason, RematchMessages.SLATE));
        setColosseumGates(server, data, true, false);
        data.clearDuelState();
    }

    public static void handlePlayerDisconnect(MinecraftServer server, ServerPlayer player) {
        RematchSavedData data = data(server);
        UUID id = player.getUUID();
        if (!isDuelist(data, id)) {
            return;
        }

        if (data.state == RematchState.OFFERED) {
            declineOrTimeout(server, player.getGameProfile().getName() + " disconnected before raising a rematch.");
            return;
        }

        if (data.state == RematchState.PROMPTED) {
            declineOrTimeout(server, player.getGameProfile().getName() + " disconnected during the prompt.");
            return;
        }

        if (data.state == RematchState.PREPARING && data.countdownTicksRemaining == 0) {
            declineOrTimeout(server, player.getGameProfile().getName() + " disconnected before the rematch began.");
            return;
        }

        if (data.state == RematchState.PREPARING || data.state == RematchState.FIGHTING) {
            // Forfeit! Other player wins.
            UUID otherId = id.equals(data.victimId) ? data.killerId : data.victimId;
            if (otherId != null) {
                resolveDuel(server, otherId, id, player.getGameProfile().getName() + " disconnected and forfeited the rematch!");
            }
        }
    }

    public static void handlePlayerLogin(MinecraftServer server, ServerPlayer player) {
        RematchSavedData data = data(server);
        RematchSavedData.PendingRestore pending = data.pendingRestores.remove(player.getUUID());
        if (pending != null) {
            data.setDirty();
            applySnapshot(server, player, pending.snapshot, pending.overrideItems, pending.keepSnapshotItems);
            if (pending.restoreDeathCounter) {
                restoreDeathCounters(server, player, pending.preKillDeaths, pending.preKillScoreboardDeaths);
            }
            if (!pending.message.isEmpty()) {
                RematchMessages.sendInfo(player, pending.message);
            }
        }
    }

    private static void restorePlayerOrQueue(MinecraftServer server, RematchSavedData data, @Nullable UUID playerId,
                                             @Nullable PlayerSnapshot snapshot, @Nullable List<ItemStack> overrideItems,
                                             boolean keepSnapshotItems, boolean restoreDeathCounter, String message) {
        if (playerId == null || snapshot == null) {
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(playerId);
        if (player != null) {
            applySnapshot(server, player, snapshot, overrideItems, keepSnapshotItems);
            if (restoreDeathCounter) {
                restoreDeathCounters(server, player, data.victimPreKillDeaths, data.victimPreKillScoreboardDeaths);
            }
            if (!message.isEmpty()) {
                RematchMessages.sendInfo(player, message);
            }
        } else {
            RematchSavedData.PendingRestore pr = new RematchSavedData.PendingRestore();
            pr.snapshot = snapshot;
            pr.overrideItems = overrideItems;
            pr.keepSnapshotItems = keepSnapshotItems;
            pr.restoreDeathCounter = restoreDeathCounter;
            pr.preKillDeaths = data.victimPreKillDeaths;
            pr.preKillScoreboardDeaths = new HashMap<>(data.victimPreKillScoreboardDeaths);
            pr.message = message;
            data.pendingRestores.put(playerId, pr);
            data.setDirty();
        }
    }

    private static void applySnapshot(MinecraftServer server, ServerPlayer player, PlayerSnapshot snap,
                                      @Nullable List<ItemStack> overrideItems, boolean keepSnapshotItems) {
        player.closeContainer();
        player.getInventory().clearContent();

        if (overrideItems != null) {
            for (ItemStack stack : overrideItems) {
                if (!stack.isEmpty()) {
                    ItemStack copy = stack.copy();
                    if (!player.getInventory().add(copy)) {
                        player.drop(copy, false);
                    }
                }
            }
        } else if (keepSnapshotItems) {
            for (int i = 0; i < Math.min(snap.mainInventory.size(), player.getInventory().items.size()); i++) {
                player.getInventory().items.set(i, snap.mainInventory.get(i).copy());
            }
            for (int i = 0; i < Math.min(snap.armor.size(), player.getInventory().armor.size()); i++) {
                player.getInventory().armor.set(i, snap.armor.get(i).copy());
            }
            player.getInventory().offhand.set(0, snap.offhand.copy());
        }

        player.experienceLevel = snap.experienceLevel;
        player.experienceProgress = snap.experienceProgress;
        player.totalExperience = snap.totalExperience;
        player.onUpdateAbilities();

        player.removeAllEffects();
        for (MobEffectInstance effect : snap.effects) {
            player.addEffect(new MobEffectInstance(effect));
        }

        player.clearFire();
        player.fallDistance = 0.0f;
        player.setDeltaMovement(0, 0, 0);
        player.setHealth(Math.max(1.0f, Math.min(player.getMaxHealth(), snap.health)));
        player.getFoodData().setFoodLevel(snap.foodLevel);
        player.getFoodData().setSaturation(snap.saturationLevel);
        player.getFoodData().setExhaustion(snap.exhaustionLevel);
        player.setGameMode(snap.gameMode);

        ServerLevel targetLevel = server.getLevel(snap.dimension);
        if (targetLevel == null) {
            targetLevel = server.overworld();
        }
        teleportInternal(player, targetLevel, snap.x, snap.y, snap.z, snap.yRot, snap.xRot);
        player.inventoryMenu.broadcastFullState();
    }

    private static void restoreDeathCounters(MinecraftServer server, ServerPlayer player, int preKillDeaths,
                                             Map<String, Integer> preKillScoreboardDeaths) {
        player.getStats().setValue(player, Stats.CUSTOM.get(Stats.DEATHS), preKillDeaths);
        player.getStats().sendStats(player);

        Scoreboard scoreboard = server.getScoreboard();
        for (Map.Entry<String, Integer> entry : preKillScoreboardDeaths.entrySet()) {
            Objective obj = scoreboard.getObjective(entry.getKey());
            if (obj != null && obj.getCriteria() == ObjectiveCriteria.DEATH_COUNT) {
                scoreboard.getOrCreatePlayerScore(player.getScoreboardName(), obj).setScore(entry.getValue());
            }
        }
    }

    public static void teleportInternal(ServerPlayer player, ServerLevel level, double x, double y, double z, float yaw, float pitch) {
        internalTeleport = true;
        try {
            player.teleportTo(level, x, y, z, yaw, pitch);
        } finally {
            internalTeleport = false;
        }
    }

    private static void dropItemsAt(MinecraftServer server, ResourceKey<Level> dimension, double x, double y, double z, List<ItemStack> items) {
        ServerLevel level = server.getLevel(dimension);
        if (level == null) {
            level = server.overworld();
        }
        for (ItemStack stack : items) {
            if (!stack.isEmpty()) {
                Containers.dropItemStack(level, x, y + 0.5, z, stack.copy());
            }
        }
    }

    @Nullable
    private static BlockPos placeRewardCrate(MinecraftServer server, ServerPlayer winner, List<ItemStack> spoils) {
        return placeRewardCrateAt(winner.serverLevel(), winner.blockPosition(), spoils);
    }

    @Nullable
    private static BlockPos placeRewardCrateAt(ServerLevel level, BlockPos origin, List<ItemStack> spoils) {
        boolean needsDouble = spoils.size() > 27;
        BlockPos[] spots = findAirSpots(level, origin, needsDouble);

        if (spots == null) {
            // Absolute fallback: never overwrite blocks — drop items cleanly at winner's feet
            for (ItemStack stack : spoils) {
                Containers.dropItemStack(level, origin.getX() + 0.5, origin.getY() + 0.5, origin.getZ() + 0.5, stack.copy());
            }
            return origin;
        }

        if (needsDouble && spots.length == 2) {
            BlockPos p1 = spots[0];
            BlockPos p2 = spots[1];
            // Determine facing direction perpendicular to the pair
            Direction pairDir = Direction.fromDelta(p2.getX() - p1.getX(), 0, p2.getZ() - p1.getZ());
            if (pairDir == null) pairDir = Direction.EAST;
            Direction facing = pairDir.getCounterClockWise();

            BlockState state1 = Blocks.CHEST.defaultBlockState()
                    .setValue(ChestBlock.FACING, facing)
                    .setValue(ChestBlock.TYPE, ChestType.LEFT);
            BlockState state2 = Blocks.CHEST.defaultBlockState()
                    .setValue(ChestBlock.FACING, facing)
                    .setValue(ChestBlock.TYPE, ChestType.RIGHT);

            level.setBlock(p1, state1, 3);
            level.setBlock(p2, state2, 3);

            int idx = 0;
            idx = fillChest(level, p1, spoils, idx);
            idx = fillChest(level, p2, spoils, idx);

            // Drop any overflow beyond 54 stacks safely above chest
            while (idx < spoils.size()) {
                Containers.dropItemStack(level, p1.getX() + 0.5, p1.getY() + 1.0, p1.getZ() + 0.5, spoils.get(idx).copy());
                idx++;
            }
            return p1;
        } else {
            BlockPos p1 = spots[0];
            BlockState state1 = Blocks.CHEST.defaultBlockState()
                    .setValue(ChestBlock.FACING, Direction.NORTH)
                    .setValue(ChestBlock.TYPE, ChestType.SINGLE);
            level.setBlock(p1, state1, 3);

            int idx = fillChest(level, p1, spoils, 0);
            while (idx < spoils.size()) {
                Containers.dropItemStack(level, p1.getX() + 0.5, p1.getY() + 1.0, p1.getZ() + 0.5, spoils.get(idx).copy());
                idx++;
            }
            return p1;
        }
    }

    private static int fillChest(ServerLevel level, BlockPos pos, List<ItemStack> items, int startIndex) {
        BlockEntity be = level.getBlockEntity(pos);
        if (!(be instanceof ChestBlockEntity chest)) {
            return startIndex;
        }
        int idx = startIndex;
        for (int slot = 0; slot < chest.getContainerSize() && idx < items.size(); slot++) {
            chest.setItem(slot, items.get(idx).copy());
            idx++;
        }
        chest.setChanged();
        return idx;
    }

    @Nullable
    private static BlockPos[] findAirSpots(ServerLevel level, BlockPos origin, boolean needsDouble) {
        int[] yOffsets = {0, 1, -1, 2};
        for (int r = 1; r <= 6; r++) {
            for (int dy : yOffsets) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                            continue;
                        }
                        BlockPos pos = origin.offset(dx, dy, dz);
                        if (!isAirForChest(level, pos)) {
                            continue;
                        }
                        if (!needsDouble) {
                            return new BlockPos[]{pos};
                        }
                        for (Direction dir : new Direction[]{Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.NORTH}) {
                            BlockPos neighbor = pos.relative(dir);
                            if (isAirForChest(level, neighbor)) {
                                return new BlockPos[]{pos, neighbor};
                            }
                        }
                    }
                }
            }
        }
        // Fallback: check origin itself for air
        if (isAirForChest(level, origin)) {
            return new BlockPos[]{origin};
        }
        return null;
    }

    private static boolean isAirForChest(ServerLevel level, BlockPos pos) {
        return level.isInWorldBounds(pos) && level.getBlockState(pos).isAir();
    }

    private static List<ItemStack> copyItemList(List<ItemStack> source) {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : source) {
            if (!stack.isEmpty()) {
                out.add(stack.copy());
            }
        }
        return out;
    }
}
