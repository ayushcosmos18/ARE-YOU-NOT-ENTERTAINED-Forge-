package com.ayush.deathrematch;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Registers /rematch commands:
 * - /rematch challenge (victim, during OFFERED)
 * - /rematch skip (victim, during OFFERED)
 * - /rematch accept (killer, during PROMPTED)
 * - /rematch decline (killer, during PROMPTED)
 * - /rematch colosseum (OP) — builds & binds the End Colosseum with chamber gates
 * - /rematch setarena <pos1> <pos2> (OP)
 * - /rematch cancel (OP)
 * - /rematch toggle (OP)
 * - /rematch status (OP)
 */
public final class RematchCommands {

    private RematchCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("rematch")
                .then(Commands.literal("challenge")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            RematchManager.handleChallenge(ctx.getSource().getServer(), player);
                            return 1;
                        }))
                .then(Commands.literal("skip")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            RematchManager.handleSkip(ctx.getSource().getServer(), player);
                            return 1;
                        }))
                .then(Commands.literal("accept")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            RematchManager.handleAccept(ctx.getSource().getServer(), player);
                            return 1;
                        }))
                .then(Commands.literal("decline")
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayerOrException();
                            RematchManager.handleDecline(ctx.getSource().getServer(), player);
                            return 1;
                        }))
                .then(Commands.literal("colosseum")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            MinecraftServer server = ctx.getSource().getServer();
                            boolean ok = RematchManager.setupEndColosseum(server);
                            if (!ok) {
                                ctx.getSource().sendFailure(RematchMessages.prefix()
                                        .append(RematchMessages.text("Could not load The End dimension.", RematchMessages.CRIMSON)));
                                return 0;
                            }
                            ctx.getSource().sendSuccess(() -> RematchMessages.prefix()
                                    .append(RematchMessages.text("End Colosseum built at ", RematchMessages.SLATE))
                                    .append(RematchMessages.text(ColosseumBuilder.DEFAULT_CENTER.toShortString(), RematchMessages.IVORY))
                                    .append(RematchMessages.text(" (chambers linked).", RematchMessages.DARK)), true);
                            return 1;
                        }))
                .then(Commands.literal("setarena")
                        .requires(src -> src.hasPermission(2))
                        .then(Commands.argument("pos1", BlockPosArgument.blockPos())
                                .then(Commands.argument("pos2", BlockPosArgument.blockPos())
                                        .executes(ctx -> {
                                            BlockPos pos1 = BlockPosArgument.getLoadedBlockPos(ctx, "pos1");
                                            BlockPos pos2 = BlockPosArgument.getLoadedBlockPos(ctx, "pos2");
                                            MinecraftServer server = ctx.getSource().getServer();
                                            RematchSavedData data = RematchManager.data(server);

                                            data.arenaSet = true;
                                            data.useColosseum = false;
                                            data.arenaDimension = ctx.getSource().getLevel().dimension();
                                            data.arenaPos1 = pos1;
                                            data.arenaPos2 = pos2;
                                            data.setDirty();

                                            ctx.getSource().sendSuccess(() -> RematchMessages.prefix()
                                                    .append(RematchMessages.text("Arena set: ", RematchMessages.SLATE))
                                                    .append(RematchMessages.text(pos1.toShortString(), RematchMessages.IVORY))
                                                    .append(RematchMessages.text(" / ", RematchMessages.DARK))
                                                    .append(RematchMessages.text(pos2.toShortString(), RematchMessages.IVORY))
                                                    .append(RematchMessages.text(" (" + data.arenaDimension.location() + ")", RematchMessages.DARK)), true);
                                            return 1;
                                        }))))
                .then(Commands.literal("cancel")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            MinecraftServer server = ctx.getSource().getServer();
                            RematchSavedData data = RematchManager.data(server);
                            if (data.state == RematchState.IDLE) {
                                ctx.getSource().sendFailure(RematchMessages.prefix()
                                        .append(RematchMessages.text("No active rematch.", RematchMessages.CRIMSON)));
                                return 0;
                            }
                            RematchManager.cancelAndRestoreAll(server, "Rematch canceled by operator — players restored.");
                            return 1;
                        }))
                .then(Commands.literal("toggle")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            MinecraftServer server = ctx.getSource().getServer();
                            RematchSavedData data = RematchManager.data(server);
                            data.enabled = !data.enabled;
                            data.setDirty();

                            boolean on = data.enabled;
                            ctx.getSource().sendSuccess(() -> RematchMessages.prefix()
                                    .append(RematchMessages.text(on ? "Enabled." : "Disabled.",
                                            on ? RematchMessages.SAGE : RematchMessages.CRIMSON)), true);
                            return 1;
                        }))
                .then(Commands.literal("status")
                        .requires(src -> src.hasPermission(2))
                        .executes(ctx -> {
                            RematchSavedData data = RematchManager.data(ctx.getSource().getServer());
                            ctx.getSource().sendSuccess(() -> RematchMessages.prefix()
                                    .append(RematchMessages.text(data.enabled ? "on" : "off",
                                            data.enabled ? RematchMessages.SAGE : RematchMessages.CRIMSON))
                                    .append(RematchMessages.text("  ·  ", RematchMessages.DARK))
                                    .append(RematchMessages.text(data.state.name().toLowerCase(), RematchMessages.GOLD))
                                    .append(RematchMessages.text("  ·  ", RematchMessages.DARK))
                                    .append(RematchMessages.text(
                                            !data.arenaSet ? "no arena"
                                                    : (data.useColosseum
                                                            ? "End Colosseum (" + data.colosseumCenter.toShortString() + ")"
                                                            : data.arenaPos1.toShortString() + " / " + data.arenaPos2.toShortString()),
                                            RematchMessages.SLATE)), false);
                            return 1;
                        }))
        );
    }
}
