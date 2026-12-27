package com.ayush.deathrematch;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.saveddata.SavedData;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Persistent server state for Death Rematch. Stored in the overworld's DimensionDataStorage
 * so held items, player snapshots, and arena config survive restarts and crashes.
 */
public class RematchSavedData extends SavedData {
    public static final String DATA_NAME = "deathrematch_data";

    // Configuration
    public boolean enabled = true;
    public boolean arenaSet = false;
    public ResourceKey<Level> arenaDimension = Level.OVERWORLD;
    public BlockPos arenaPos1 = BlockPos.ZERO;
    public BlockPos arenaPos2 = BlockPos.ZERO;
    public boolean useColosseum = false;
    public BlockPos colosseumCenter = ColosseumBuilder.DEFAULT_CENTER;

    // Active duel state
    public RematchState state = RematchState.IDLE;
    @Nullable public UUID victimId;
    public String victimName = "";
    @Nullable public UUID killerId;
    public String killerName = "";

    public ResourceKey<Level> deathDimension = Level.OVERWORLD;
    public double deathX;
    public double deathY;
    public double deathZ;

    public int victimPreKillDeaths = 0;
    public Map<String, Integer> victimPreKillScoreboardDeaths = new HashMap<>();
    public boolean keepInventoryAtKill = false;
    public boolean victimRespawned = false;

    public int offerTicksRemaining = 0;
    public int promptTicksRemaining = 0;
    public int countdownTicksRemaining = 0;
    public int fightTicksRemaining = 0;

    public List<ItemStack> heldVictimDrops = new ArrayList<>();
    @Nullable public PlayerSnapshot victimSnapshot;
    @Nullable public PlayerSnapshot killerSnapshot;

    // Pending offline restorations (for disconnects or server crash/restart)
    public Map<UUID, PendingRestore> pendingRestores = new HashMap<>();

    public static class PendingRestore {
        public PlayerSnapshot snapshot;
        public List<ItemStack> overrideItems; // non-null if we restore specific items (e.g. victim's held drops)
        public boolean keepSnapshotItems;
        public boolean restoreDeathCounter;
        public int preKillDeaths;
        public Map<String, Integer> preKillScoreboardDeaths = new HashMap<>();
        public String message = "";

        public CompoundTag save() {
            CompoundTag tag = new CompoundTag();
            tag.put("Snapshot", snapshot.save());
            tag.putBoolean("KeepSnapshotItems", keepSnapshotItems);
            tag.putBoolean("RestoreDeathCounter", restoreDeathCounter);
            tag.putInt("PreKillDeaths", preKillDeaths);
            tag.putString("Message", message);

            CompoundTag sbTag = new CompoundTag();
            for (Map.Entry<String, Integer> entry : preKillScoreboardDeaths.entrySet()) {
                sbTag.putInt(entry.getKey(), entry.getValue());
            }
            tag.put("PreKillScoreboardDeaths", sbTag);

            if (overrideItems != null) {
                ListTag itemsList = new ListTag();
                for (ItemStack stack : overrideItems) {
                    if (!stack.isEmpty()) {
                        itemsList.add(stack.save(new CompoundTag()));
                    }
                }
                tag.put("OverrideItems", itemsList);
            }
            return tag;
        }

        public static PendingRestore load(CompoundTag tag) {
            PendingRestore pr = new PendingRestore();
            pr.snapshot = PlayerSnapshot.load(tag.getCompound("Snapshot"));
            pr.keepSnapshotItems = tag.getBoolean("KeepSnapshotItems");
            pr.restoreDeathCounter = tag.getBoolean("RestoreDeathCounter");
            pr.preKillDeaths = tag.getInt("PreKillDeaths");
            pr.message = tag.getString("Message");

            if (tag.contains("PreKillScoreboardDeaths", Tag.TAG_COMPOUND)) {
                CompoundTag sbTag = tag.getCompound("PreKillScoreboardDeaths");
                for (String key : sbTag.getAllKeys()) {
                    pr.preKillScoreboardDeaths.put(key, sbTag.getInt(key));
                }
            }

            if (tag.contains("OverrideItems", Tag.TAG_LIST)) {
                ListTag itemsList = tag.getList("OverrideItems", Tag.TAG_COMPOUND);
                pr.overrideItems = new ArrayList<>();
                for (int i = 0; i < itemsList.size(); i++) {
                    ItemStack stack = ItemStack.of(itemsList.getCompound(i));
                    if (!stack.isEmpty()) {
                        pr.overrideItems.add(stack);
                    }
                }
            }
            return pr;
        }
    }

    public static RematchSavedData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(
                RematchSavedData::load,
                RematchSavedData::new,
                DATA_NAME
        );
    }

    public double getArenaRadius() {
        if (useColosseum) {
            return ColosseumBuilder.ARENA_EXCLUSION_RADIUS;
        }
        double dist = Math.sqrt(arenaPos1.distSqr(arenaPos2));
        return Math.max(18.0, Math.min(64.0, (dist * 0.5) + 12.0));
    }

    public double getArenaCenterX() {
        return (arenaPos1.getX() + arenaPos2.getX()) * 0.5 + 0.5;
    }

    public double getArenaCenterY() {
        return (arenaPos1.getY() + arenaPos2.getY()) * 0.5;
    }

    public double getArenaCenterZ() {
        return (arenaPos1.getZ() + arenaPos2.getZ()) * 0.5 + 0.5;
    }

    public void clearDuelState() {
        state = RematchState.IDLE;
        victimId = null;
        victimName = "";
        killerId = null;
        killerName = "";
        victimPreKillDeaths = 0;
        victimPreKillScoreboardDeaths.clear();
        keepInventoryAtKill = false;
        victimRespawned = false;
        offerTicksRemaining = 0;
        promptTicksRemaining = 0;
        countdownTicksRemaining = 0;
        fightTicksRemaining = 0;
        heldVictimDrops.clear();
        victimSnapshot = null;
        killerSnapshot = null;
        setDirty();
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        tag.putBoolean("Enabled", enabled);
        tag.putBoolean("ArenaSet", arenaSet);
        tag.putString("ArenaDimension", arenaDimension.location().toString());
        tag.put("ArenaPos1", NbtUtils.writeBlockPos(arenaPos1));
        tag.put("ArenaPos2", NbtUtils.writeBlockPos(arenaPos2));
        tag.putBoolean("UseColosseum", useColosseum);
        tag.put("ColosseumCenter", NbtUtils.writeBlockPos(colosseumCenter));

        tag.putString("State", state.name());
        if (victimId != null) {
            tag.putUUID("VictimId", victimId);
        }
        tag.putString("VictimName", victimName);
        if (killerId != null) {
            tag.putUUID("KillerId", killerId);
        }
        tag.putString("KillerName", killerName);

        tag.putString("DeathDimension", deathDimension.location().toString());
        tag.putDouble("DeathX", deathX);
        tag.putDouble("DeathY", deathY);
        tag.putDouble("DeathZ", deathZ);

        tag.putInt("VictimPreKillDeaths", victimPreKillDeaths);
        CompoundTag sbTag = new CompoundTag();
        for (Map.Entry<String, Integer> entry : victimPreKillScoreboardDeaths.entrySet()) {
            sbTag.putInt(entry.getKey(), entry.getValue());
        }
        tag.put("VictimPreKillScoreboardDeaths", sbTag);

        tag.putBoolean("KeepInventoryAtKill", keepInventoryAtKill);
        tag.putBoolean("VictimRespawned", victimRespawned);

        tag.putInt("OfferTicks", offerTicksRemaining);
        tag.putInt("PromptTicks", promptTicksRemaining);
        tag.putInt("CountdownTicks", countdownTicksRemaining);
        tag.putInt("FightTicks", fightTicksRemaining);

        ListTag dropsList = new ListTag();
        for (ItemStack stack : heldVictimDrops) {
            if (!stack.isEmpty()) {
                dropsList.add(stack.save(new CompoundTag()));
            }
        }
        tag.put("HeldVictimDrops", dropsList);

        if (victimSnapshot != null) {
            tag.put("VictimSnapshot", victimSnapshot.save());
        }
        if (killerSnapshot != null) {
            tag.put("KillerSnapshot", killerSnapshot.save());
        }

        CompoundTag pendingTag = new CompoundTag();
        for (Map.Entry<UUID, PendingRestore> entry : pendingRestores.entrySet()) {
            pendingTag.put(entry.getKey().toString(), entry.getValue().save());
        }
        tag.put("PendingRestores", pendingTag);

        return tag;
    }

    public static RematchSavedData load(CompoundTag tag) {
        RematchSavedData data = new RematchSavedData();
        data.enabled = !tag.contains("Enabled") || tag.getBoolean("Enabled");
        data.arenaSet = tag.getBoolean("ArenaSet");
        if (tag.contains("ArenaDimension")) {
            ResourceLocation loc = ResourceLocation.tryParse(tag.getString("ArenaDimension"));
            if (loc != null) {
                data.arenaDimension = ResourceKey.create(Registries.DIMENSION, loc);
            }
        }
        if (tag.contains("ArenaPos1", Tag.TAG_COMPOUND)) {
            data.arenaPos1 = NbtUtils.readBlockPos(tag.getCompound("ArenaPos1"));
        }
        if (tag.contains("ArenaPos2", Tag.TAG_COMPOUND)) {
            data.arenaPos2 = NbtUtils.readBlockPos(tag.getCompound("ArenaPos2"));
        }
        data.useColosseum = tag.getBoolean("UseColosseum");
        if (tag.contains("ColosseumCenter", Tag.TAG_COMPOUND)) {
            data.colosseumCenter = NbtUtils.readBlockPos(tag.getCompound("ColosseumCenter"));
        }

        data.state = RematchState.fromName(tag.getString("State"));
        if (tag.hasUUID("VictimId")) {
            data.victimId = tag.getUUID("VictimId");
        }
        data.victimName = tag.getString("VictimName");
        if (tag.hasUUID("KillerId")) {
            data.killerId = tag.getUUID("KillerId");
        }
        data.killerName = tag.getString("KillerName");

        if (tag.contains("DeathDimension")) {
            ResourceLocation loc = ResourceLocation.tryParse(tag.getString("DeathDimension"));
            if (loc != null) {
                data.deathDimension = ResourceKey.create(Registries.DIMENSION, loc);
            }
        }
        data.deathX = tag.getDouble("DeathX");
        data.deathY = tag.getDouble("DeathY");
        data.deathZ = tag.getDouble("DeathZ");

        data.victimPreKillDeaths = tag.getInt("VictimPreKillDeaths");
        if (tag.contains("VictimPreKillScoreboardDeaths", Tag.TAG_COMPOUND)) {
            CompoundTag sbTag = tag.getCompound("VictimPreKillScoreboardDeaths");
            for (String key : sbTag.getAllKeys()) {
                data.victimPreKillScoreboardDeaths.put(key, sbTag.getInt(key));
            }
        }

        data.keepInventoryAtKill = tag.getBoolean("KeepInventoryAtKill");
        data.victimRespawned = tag.getBoolean("VictimRespawned");

        data.offerTicksRemaining = tag.getInt("OfferTicks");
        data.promptTicksRemaining = tag.getInt("PromptTicks");
        data.countdownTicksRemaining = tag.getInt("CountdownTicks");
        data.fightTicksRemaining = tag.getInt("FightTicks");

        ListTag dropsList = tag.getList("HeldVictimDrops", Tag.TAG_COMPOUND);
        for (int i = 0; i < dropsList.size(); i++) {
            ItemStack stack = ItemStack.of(dropsList.getCompound(i));
            if (!stack.isEmpty()) {
                data.heldVictimDrops.add(stack);
            }
        }

        if (tag.contains("VictimSnapshot", Tag.TAG_COMPOUND)) {
            data.victimSnapshot = PlayerSnapshot.load(tag.getCompound("VictimSnapshot"));
        }
        if (tag.contains("KillerSnapshot", Tag.TAG_COMPOUND)) {
            data.killerSnapshot = PlayerSnapshot.load(tag.getCompound("KillerSnapshot"));
        }

        if (tag.contains("PendingRestores", Tag.TAG_COMPOUND)) {
            CompoundTag pendingTag = tag.getCompound("PendingRestores");
            for (String key : pendingTag.getAllKeys()) {
                try {
                    UUID uuid = UUID.fromString(key);
                    data.pendingRestores.put(uuid, PendingRestore.load(pendingTag.getCompound(key)));
                } catch (IllegalArgumentException ignored) {
                    // skip malformed entry
                }
            }
        }

        return data;
    }
}
