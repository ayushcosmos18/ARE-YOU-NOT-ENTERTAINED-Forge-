package com.ayush.deathrematch;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;

/**
 * Minimal, restrained vanilla messaging, clickable controls, titles, action bars, and cues.
 */
public final class RematchMessages {
    public static final TextColor GOLD = TextColor.fromRgb(0xD4B483);     // muted warm stone gold
    public static final TextColor IVORY = TextColor.fromRgb(0xE5E7EB);    // crisp soft white
    public static final TextColor SLATE = TextColor.fromRgb(0x9CA3AF);    // soft ash gray
    public static final TextColor DARK = TextColor.fromRgb(0x4B5563);     // quiet chrome
    public static final TextColor SAGE = TextColor.fromRgb(0x6EE7B7);     // muted accept green
    public static final TextColor CRIMSON = TextColor.fromRgb(0xD16B6B);  // muted terracotta red

    private RematchMessages() {}

    public static MutableComponent text(String value, TextColor color) {
        return Component.literal(value).withStyle(Style.EMPTY.withColor(color));
    }

    public static MutableComponent prefix() {
        return text("Rematch", GOLD).append(text(" · ", DARK));
    }

    public static void sendVictimOfferPrompt(ServerPlayer victim, String killerName, boolean keepInventory) {
        victim.sendSystemMessage(Component.empty());
        victim.sendSystemMessage(
                prefix()
                        .append(text("Killed by ", SLATE))
                        .append(text(killerName, IVORY))
                        .append(text(". Raise a rematch? (30s)", SLATE))
        );
        if (!keepInventory) {
            victim.sendSystemMessage(text("  Your drops are held until you decide.", DARK));
        }

        MutableComponent challengeBtn = Component.literal("  [Challenge]")
                .withStyle(Style.EMPTY
                        .withColor(SAGE)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/rematch challenge"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                text("Challenge " + killerName + " to an axes-only duel.\nTheir inventory locks until they answer.", SLATE))));

        MutableComponent skipBtn = Component.literal("[Skip]")
                .withStyle(Style.EMPTY
                        .withColor(DARK)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/rematch skip"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                text("Drop your items normally and keep the death.", SLATE))));

        victim.sendSystemMessage(challengeBtn.append(text("   ", DARK)).append(skipBtn));
        victim.sendSystemMessage(Component.empty());

        playSound(victim, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.45f, 0.8f);
    }

    public static void sendChallengePrompt(ServerPlayer killer, String victimName, boolean keepInventory) {
        killer.sendSystemMessage(Component.empty());
        killer.sendSystemMessage(
                prefix()
                        .append(text(victimName, IVORY))
                        .append(text(" challenged you to an axes-only duel (30s).", SLATE))
        );
        killer.sendSystemMessage(
                text(keepInventory
                        ? "  Death count only — keepInventory is on."
                        : "  Your inventory is wagered and locked until you decide.",
                        keepInventory ? SLATE : CRIMSON)
        );

        MutableComponent acceptBtn = Component.literal("  [Accept]")
                .withStyle(Style.EMPTY
                        .withColor(SAGE)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/rematch accept"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                text(keepInventory
                                        ? "Enter the Colosseum (death count only)."
                                        : "Enter the Colosseum — full inventory wagered.", SLATE))));

        MutableComponent declineBtn = Component.literal("[Decline]")
                .withStyle(Style.EMPTY
                        .withColor(CRIMSON)
                        .withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/rematch decline"))
                        .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
                                text("Refuse — their loot drops at the death site.", SLATE))));

        killer.sendSystemMessage(acceptBtn.append(text("   ", DARK)).append(declineBtn));
        killer.sendSystemMessage(Component.empty());

        playSound(killer, SoundEvents.NOTE_BLOCK_CHIME.value(), 0.55f, 0.9f);
    }

    public static void sendVictimWaiting(ServerPlayer victim, String killerName) {
        victim.sendSystemMessage(prefix()
                .append(text("Challenge sent to ", SLATE))
                .append(text(killerName, IVORY))
                .append(text(" (30s).", SLATE)));
    }

    public static void sendLootLockedNotice(ServerPlayer player) {
        sendActionBar(player, text("Inventory locked — accept or decline the rematch.", SLATE));
        playSound(player, SoundEvents.NOTE_BLOCK_BASS.value(), 0.35f, 0.6f);
    }

    public static void sendDuelBlockedNotice(ServerPlayer player, String reason) {
        sendActionBar(player, text(reason, SLATE));
    }

    public static void sendActionBar(ServerPlayer player, Component message) {
        player.displayClientMessage(message, true);
    }

    public static void sendTitle(ServerPlayer player, Component title, Component subtitle, int fadeIn, int stay, int fadeOut) {
        player.connection.send(new ClientboundSetTitlesAnimationPacket(fadeIn, stay, fadeOut));
        player.connection.send(new ClientboundSetTitleTextPacket(title));
        player.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
    }

    public static void sendCountdownTick(ServerPlayer player, int secondsLeft, boolean hasGates) {
        TextColor color = secondsLeft <= 2 ? GOLD : IVORY;
        Component sub = (secondsLeft == 5 && hasGates)
                ? text("Gates open in 5s", SLATE)
                : Component.empty();
        sendTitle(player, text(String.valueOf(secondsLeft), color), sub, 2, 16, 4);
        playSound(player, SoundEvents.NOTE_BLOCK_HAT.value(), 0.5f, 0.95f + (5 - secondsLeft) * 0.08f);
    }

    public static void sendFightStart(ServerPlayer player, String opponentName, boolean hasGates) {
        sendTitle(player,
                text("Fight", GOLD),
                text(hasGates ? "Out into the pit" : "vs " + opponentName, SLATE),
                2, 24, 10);
        if (!hasGates) {
            playSound(player, SoundEvents.IRON_DOOR_OPEN, 0.8f, 0.75f);
        }
    }

    public static void sendVictory(ServerPlayer winner, boolean victimWon, boolean keepInventory) {
        String sub = victimWon
                ? "Death erased"
                : (keepInventory ? "Kill stands" : "Spoils claimed");
        sendTitle(winner, text("Victory", GOLD), text(sub, SLATE), 4, 45, 16);
        playSound(winner, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.7f, 0.9f);
        winner.serverLevel().sendParticles(ParticleTypes.END_ROD,
                winner.getX(), winner.getY() + 1.0, winner.getZ(), 10, 0.4, 0.5, 0.4, 0.03);
    }

    public static void sendDefeat(ServerPlayer loser, boolean keepInventory) {
        sendTitle(loser,
                text("Defeat", CRIMSON),
                text(keepInventory ? "Match lost" : "Inventory claimed", SLATE),
                4, 45, 16);
        playSound(loser, SoundEvents.NOTE_BLOCK_BASS.value(), 0.5f, 0.5f);
    }

    public static void sendCrateNotice(ServerPlayer winner, BlockPos pos, int itemCount) {
        winner.sendSystemMessage(prefix()
                .append(text("Spoils chest at ", SLATE))
                .append(text(pos.getX() + ", " + pos.getY() + ", " + pos.getZ(), IVORY))
                .append(text(" (" + itemCount + (itemCount == 1 ? " stack)." : " stacks)."), DARK)));
        playSound(winner, SoundEvents.CHEST_CLOSE, 0.6f, 1.1f);
    }

    public static void broadcast(MinecraftServer server, Component body) {
        server.getPlayerList().broadcastSystemMessage(prefix().append(body), false);
    }

    public static void sendInfo(ServerPlayer player, String value) {
        player.sendSystemMessage(prefix().append(text(value, SLATE)));
    }

    public static void sendSuccess(ServerPlayer player, String value) {
        player.sendSystemMessage(prefix().append(text(value, SAGE)));
    }

    public static void sendError(ServerPlayer player, String value) {
        player.sendSystemMessage(prefix().append(text(value, CRIMSON)));
    }

    public static void playSound(ServerPlayer player, SoundEvent sound, float volume, float pitch) {
        player.playNotifySound(sound, SoundSource.PLAYERS, volume, pitch);
    }

    public static String formatTime(int ticks) {
        int totalSeconds = Math.max(0, (ticks + 19) / 20);
        int mins = totalSeconds / 60;
        int secs = totalSeconds % 60;
        return String.format("%d:%02d", mins, secs);
    }
}
