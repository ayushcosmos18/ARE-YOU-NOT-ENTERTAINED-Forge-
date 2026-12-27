package com.ayush.deathrematch;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ArmorStandItem;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.BundleItem;
import net.minecraft.world.item.ChorusFruitItem;
import net.minecraft.world.item.EnderpearlItem;
import net.minecraft.world.item.FireChargeItem;
import net.minecraft.world.item.FlintAndSteelItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemFrameItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.MinecartItem;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.item.ThrowablePotionItem;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityTeleportEvent;
import net.minecraftforge.event.entity.EntityTravelToDimensionEvent;
import net.minecraftforge.event.entity.item.ItemTossEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.living.LivingDropsEvent;
import net.minecraftforge.event.entity.living.LivingHurtEvent;
import net.minecraftforge.event.entity.player.EntityItemPickupEvent;
import net.minecraftforge.event.entity.player.PlayerContainerEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.ArrayList;
import java.util.Locale;
import java.util.UUID;

/**
 * Forge event hooks enforcing:
 * - Original PvP kill detection and drop capture
 * - Strict killer loot-lock during PROMPTED and PREPARING states
 * - Axes-only duel rules, fall damage off, no external interference
 * - No drops/pickups/breaks/places/commands/teleports/portals during duels
 * - Safe login/logout/respawn transitions
 */
public class RematchEvents {

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        MinecraftServer server = event.getServer();
        if (server != null) {
            RematchManager.tick(server);
        }
    }

    // -------------------------------------------------------------------------
    // 1. Death Detection & Drop Capture
    // -------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingDeath(LivingDeathEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        MinecraftServer server = victim.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);

        // If this player is fighting in the arena, cancel death and resolve duel immediately!
        if (RematchManager.isFighterInArena(data, victim.getUUID())) {
            event.setCanceled(true);
            victim.setHealth(1.0f);
            UUID winnerId = victim.getUUID().equals(data.victimId) ? data.killerId : data.victimId;
            if (winnerId != null) {
                RematchManager.resolveDuel(server, winnerId, victim.getUUID(), null);
            }
            return;
        }

        // Prevent a locked killer from dying (e.g. lava/void suicide) to destroy wagered loot
        if (RematchManager.isLockedKiller(data, victim.getUUID())) {
            event.setCanceled(true);
            victim.setHealth(Math.max(1.0f, victim.getHealth()));
            RematchMessages.sendLootLockedNotice(victim);
            return;
        }

        // Only start a new challenge if IDLE, enabled, and arena is set
        if (data.state != RematchState.IDLE || !data.enabled || !data.arenaSet) {
            return;
        }

        Entity killerEntity = event.getSource().getEntity();
        if (killerEntity instanceof ServerPlayer killer && !killer.getUUID().equals(victim.getUUID())) {
            RematchManager.beginOfferFromKill(server, victim, killer);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public void onLivingDrops(LivingDropsEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer victim)) {
            return;
        }
        MinecraftServer server = victim.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);

        // Never drop items during an active arena fight
        if (RematchManager.isFighterInArena(data, victim.getUUID())) {
            event.setCanceled(true);
            return;
        }

        // Capture and hold victim's drops from the original kill
        if (data.state == RematchState.OFFERED && victim.getUUID().equals(data.victimId) && !data.keepInventoryAtKill) {
            RematchManager.captureVictimDrops(server, new ArrayList<>(event.getDrops()));
            event.setCanceled(true);
        }
    }

    // -------------------------------------------------------------------------
    // 2. Combat & Damage Rules
    // -------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onLivingAttack(LivingAttackEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer target)) {
            return;
        }
        MinecraftServer server = target.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);

        // Locked killer cannot take lethal/self-destructive damage while deciding
        if (RematchManager.isLockedKiller(data, target.getUUID())) {
            event.setCanceled(true);
            return;
        }

        if (shouldCancelDuelDamage(data, target, event.getSource())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onLivingHurt(LivingHurtEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer target)) {
            return;
        }
        MinecraftServer server = target.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);

        if (RematchManager.isLockedKiller(data, target.getUUID())) {
            event.setCanceled(true);
            return;
        }

        if (shouldCancelDuelDamage(data, target, event.getSource())) {
            event.setCanceled(true);
            return;
        }

        // Intercept lethal damage BEFORE death screen triggers so the duel resolves cleanly
        if (data.state == RematchState.FIGHTING && RematchManager.isDuelist(data, target.getUUID())) {
            if (target.getHealth() - event.getAmount() <= 0.0f) {
                event.setCanceled(true);
                event.setAmount(0.0f);
                UUID winnerId = target.getUUID().equals(data.victimId) ? data.killerId : data.victimId;
                if (winnerId != null) {
                    RematchManager.resolveDuel(server, winnerId, target.getUUID(), null);
                }
            }
        }
    }

    private boolean shouldCancelDuelDamage(RematchSavedData data, ServerPlayer target, DamageSource source) {
        boolean targetIsDuelist = RematchManager.isFighterInArena(data, target.getUUID());
        Entity attackerEntity = source.getEntity();
        boolean attackerIsDuelist = attackerEntity instanceof ServerPlayer sp
                && RematchManager.isFighterInArena(data, sp.getUUID());

        // Duelist cannot harm anyone outside the duel
        if (attackerIsDuelist && !targetIsDuelist) {
            return true;
        }

        if (!targetIsDuelist) {
            return false;
        }

        // During PREPARING countdown, cancel all damage
        if (data.state == RematchState.PREPARING) {
            return true;
        }

        // During FIGHTING:
        if (source.is(DamageTypes.FALL)) {
            return true;
        }

        // Must be direct melee attack from the other duelist
        Entity direct = source.getDirectEntity();
        if (!(attackerEntity instanceof ServerPlayer attacker) || direct != attacker) {
            return true;
        }
        if (!source.is(DamageTypes.PLAYER_ATTACK)) {
            return true;
        }
        if (!RematchManager.isDuelist(data, attacker.getUUID()) || attacker.getUUID().equals(target.getUUID())) {
            return true;
        }

        // Must be holding an axe in main hand
        if (!(attacker.getMainHandItem().getItem() instanceof AxeItem)) {
            RematchMessages.sendDuelBlockedNotice(attacker, "Axes only!");
            return true;
        }

        return false;
    }

    // -------------------------------------------------------------------------
    // 3. Item Drops, Pickups & Killer Loot-Lock
    // -------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onItemToss(ItemTossEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);

        if (RematchManager.isLockedKiller(data, player.getUUID()) || RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
            ItemStack stack = event.getEntity().getItem().copy();
            if (!stack.isEmpty()) {
                if (!player.getInventory().add(stack)) {
                    // Preserve in carried slot or first empty slot if inventory somehow full
                    player.containerMenu.setCarried(stack);
                }
                player.inventoryMenu.broadcastFullState();
            }
            if (RematchManager.isLockedKiller(data, player.getUUID())) {
                RematchMessages.sendLootLockedNotice(player);
            } else {
                RematchMessages.sendDuelBlockedNotice(player, "You cannot drop items during the duel!");
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onItemPickup(EntityItemPickupEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onContainerOpen(PlayerContainerEvent.Open event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (event.getContainer() instanceof InventoryMenu) {
            return;
        }
        if (RematchManager.isLockedKiller(data, player.getUUID())) {
            player.closeContainer();
            RematchMessages.sendLootLockedNotice(player);
        } else if (RematchManager.isFighterInArena(data, player.getUUID())) {
            player.closeContainer();
            RematchMessages.sendDuelBlockedNotice(player, "Containers are locked during the duel!");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        boolean lockedKiller = RematchManager.isLockedKiller(data, player.getUUID());
        boolean inArena = RematchManager.isFighterInArena(data, player.getUUID());

        if (!lockedKiller && !inArena) {
            return;
        }

        BlockState state = event.getLevel().getBlockState(event.getPos());
        BlockEntity be = event.getLevel().getBlockEntity(event.getPos());

        boolean isStorageOrUtility = be instanceof Container
                || state.is(Blocks.ENDER_CHEST)
                || state.is(Blocks.ANVIL)
                || state.is(Blocks.CHIPPED_ANVIL)
                || state.is(Blocks.DAMAGED_ANVIL)
                || state.is(Blocks.CRAFTING_TABLE)
                || state.is(Blocks.GRINDSTONE)
                || state.is(Blocks.SMITHING_TABLE)
                || state.is(Blocks.LOOM)
                || state.is(Blocks.CARTOGRAPHY_TABLE)
                || state.is(Blocks.STONECUTTER)
                || state.is(Blocks.ENCHANTING_TABLE)
                || state.is(Blocks.RESPAWN_ANCHOR)
                || state.is(Blocks.CAULDRON)
                || state.is(Blocks.LAVA_CAULDRON)
                || state.is(Blocks.COMPOSTER)
                || state.is(Blocks.LECTERN)
                || state.is(Blocks.DECORATED_POT)
                || state.is(Blocks.JUKEBOX);

        if (lockedKiller && (isStorageOrUtility || isRiskyItem(event.getItemStack()))) {
            event.setCanceled(true);
            RematchMessages.sendLootLockedNotice(player);
        } else if (inArena) {
            event.setCanceled(true);
            RematchMessages.sendDuelBlockedNotice(player, "You cannot interact with blocks during the duel!");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isLockedKiller(data, player.getUUID()) && isRiskyItem(event.getItemStack())) {
            event.setCanceled(true);
            player.inventoryMenu.broadcastFullState();
            RematchMessages.sendLootLockedNotice(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isLockedKiller(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendLootLockedNotice(player);
        } else if (RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isLockedKiller(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendLootLockedNotice(player);
        } else if (RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
        }
    }

    private boolean isRiskyItem(ItemStack stack) {
        if (stack.isEmpty()) {
            return false;
        }
        Item item = stack.getItem();
        return item instanceof BundleItem
                || item instanceof BucketItem
                || item instanceof EnderpearlItem
                || item instanceof ChorusFruitItem
                || item instanceof FlintAndSteelItem
                || item instanceof FireChargeItem
                || item instanceof ThrowablePotionItem
                || item instanceof SpawnEggItem
                || item instanceof MinecartItem
                || item instanceof BoatItem
                || item instanceof ArmorStandItem
                || item instanceof ItemFrameItem;
    }

    // -------------------------------------------------------------------------
    // 4. Block Breaking & Placing
    // -------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isLockedKiller(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendLootLockedNotice(player);
        } else if (RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendDuelBlockedNotice(player, "You cannot break blocks during the duel!");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isLockedKiller(data, player.getUUID())) {
            event.setCanceled(true);
            player.inventoryMenu.broadcastFullState();
            RematchMessages.sendLootLockedNotice(player);
        } else if (RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendDuelBlockedNotice(player, "You cannot place blocks during the duel!");
        }
    }

    // -------------------------------------------------------------------------
    // 5. Commands, Teleports & Portals
    // -------------------------------------------------------------------------

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onCommand(CommandEvent event) {
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);

        String raw = event.getParseResults().getReader().getString().trim().toLowerCase(Locale.ROOT);
        if (raw.startsWith("/")) {
            raw = raw.substring(1);
        }

        if (RematchManager.isLockedKiller(data, player.getUUID())) {
            boolean allowed = raw.equals("rematch accept")
                    || raw.equals("rematch decline")
                    || (raw.equals("rematch cancel") && source.hasPermission(2))
                    || (raw.equals("rematch status") && source.hasPermission(2));
            if (!allowed) {
                event.setCanceled(true);
                RematchMessages.sendLootLockedNotice(player);
            }
            return;
        }

        if (RematchManager.isFighterInArena(data, player.getUUID())) {
            boolean allowed = raw.equals("rematch cancel") && source.hasPermission(2);
            if (!allowed) {
                event.setCanceled(true);
                RematchMessages.sendDuelBlockedNotice(player, "Commands are disabled during the duel!");
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onTeleport(EntityTeleportEvent event) {
        if (RematchManager.isInternalTeleport()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendDuelBlockedNotice(player, "Teleporting is disabled during the duel!");
        } else if (RematchManager.isLockedKiller(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendLootLockedNotice(player);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onTravelDimension(EntityTravelToDimensionEvent event) {
        if (RematchManager.isInternalTeleport()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server == null) {
            return;
        }
        RematchSavedData data = RematchManager.data(server);
        if (RematchManager.isFighterInArena(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendDuelBlockedNotice(player, "Portals are disabled during the duel!");
        } else if (RematchManager.isLockedKiller(data, player.getUUID())) {
            event.setCanceled(true);
            RematchMessages.sendLootLockedNotice(player);
        }
    }

    // -------------------------------------------------------------------------
    // 6. Player Lifecycle Transitions
    // -------------------------------------------------------------------------

    @SubscribeEvent
    public void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server != null) {
            RematchManager.onVictimRespawn(server, player);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedOut(PlayerEvent.PlayerLoggedOutEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server != null) {
            RematchManager.handlePlayerDisconnect(server, player);
        }
    }

    @SubscribeEvent
    public void onPlayerLoggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        MinecraftServer server = player.getServer();
        if (server != null) {
            RematchManager.handlePlayerLogin(server, player);
        }
    }
}
