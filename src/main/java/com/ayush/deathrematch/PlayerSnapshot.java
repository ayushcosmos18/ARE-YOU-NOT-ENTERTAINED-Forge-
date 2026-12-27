package com.ayush.deathrematch;

import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

import java.util.ArrayList;
import java.util.List;

/**
 * Serializable snapshot of a player's full state prior to entering the rematch arena.
 */
public class PlayerSnapshot {
    public List<ItemStack> mainInventory = new ArrayList<>();
    public List<ItemStack> armor = new ArrayList<>();
    public ItemStack offhand = ItemStack.EMPTY;

    public int experienceLevel;
    public float experienceProgress;
    public int totalExperience;

    public ResourceKey<Level> dimension = Level.OVERWORLD;
    public double x;
    public double y;
    public double z;
    public float yRot;
    public float xRot;

    public float health = 20.0f;
    public int foodLevel = 20;
    public float saturationLevel = 5.0f;
    public float exhaustionLevel = 0.0f;

    public List<MobEffectInstance> effects = new ArrayList<>();
    public GameType gameMode = GameType.SURVIVAL;

    public static PlayerSnapshot capture(ServerPlayer player) {
        PlayerSnapshot snap = new PlayerSnapshot();

        for (int i = 0; i < player.getInventory().items.size(); i++) {
            snap.mainInventory.add(player.getInventory().items.get(i).copy());
        }
        for (int i = 0; i < player.getInventory().armor.size(); i++) {
            snap.armor.add(player.getInventory().armor.get(i).copy());
        }
        snap.offhand = player.getInventory().offhand.get(0).copy();

        snap.experienceLevel = player.experienceLevel;
        snap.experienceProgress = player.experienceProgress;
        snap.totalExperience = player.totalExperience;

        snap.dimension = player.level().dimension();
        snap.x = player.getX();
        snap.y = player.getY();
        snap.z = player.getZ();
        snap.yRot = player.getYRot();
        snap.xRot = player.getXRot();

        snap.health = player.getHealth();
        snap.foodLevel = player.getFoodData().getFoodLevel();
        snap.saturationLevel = player.getFoodData().getSaturationLevel();
        snap.exhaustionLevel = player.getFoodData().getExhaustionLevel();

        for (MobEffectInstance effect : player.getActiveEffects()) {
            snap.effects.add(new MobEffectInstance(effect));
        }

        snap.gameMode = player.gameMode.getGameModeForPlayer();
        return snap;
    }

    /**
     * Collects all non-empty items from this snapshot (for reward crate placement).
     */
    public List<ItemStack> collectAllItems() {
        List<ItemStack> out = new ArrayList<>();
        for (ItemStack stack : mainInventory) {
            if (!stack.isEmpty()) {
                out.add(stack.copy());
            }
        }
        for (ItemStack stack : armor) {
            if (!stack.isEmpty()) {
                out.add(stack.copy());
            }
        }
        if (!offhand.isEmpty()) {
            out.add(offhand.copy());
        }
        return out;
    }

    /**
     * Clears only the item fields (e.g. for a player who lost and keeps nothing).
     */
    public void clearItems() {
        mainInventory.clear();
        armor.clear();
        offhand = ItemStack.EMPTY;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();

        ListTag mainList = new ListTag();
        for (int i = 0; i < mainInventory.size(); i++) {
            ItemStack stack = mainInventory.get(i);
            if (!stack.isEmpty()) {
                CompoundTag itemTag = new CompoundTag();
                itemTag.putInt("Slot", i);
                stack.save(itemTag);
                mainList.add(itemTag);
            }
        }
        tag.put("Main", mainList);

        ListTag armorList = new ListTag();
        for (int i = 0; i < armor.size(); i++) {
            ItemStack stack = armor.get(i);
            if (!stack.isEmpty()) {
                CompoundTag itemTag = new CompoundTag();
                itemTag.putInt("Slot", i);
                stack.save(itemTag);
                armorList.add(itemTag);
            }
        }
        tag.put("Armor", armorList);

        if (!offhand.isEmpty()) {
            CompoundTag offTag = new CompoundTag();
            offhand.save(offTag);
            tag.put("Offhand", offTag);
        }

        tag.putInt("XpLevel", experienceLevel);
        tag.putFloat("XpProgress", experienceProgress);
        tag.putInt("XpTotal", totalExperience);

        tag.putString("Dimension", dimension.location().toString());
        tag.putDouble("X", x);
        tag.putDouble("Y", y);
        tag.putDouble("Z", z);
        tag.putFloat("YRot", yRot);
        tag.putFloat("XRot", xRot);

        tag.putFloat("Health", health);
        tag.putInt("Food", foodLevel);
        tag.putFloat("Saturation", saturationLevel);
        tag.putFloat("Exhaustion", exhaustionLevel);

        ListTag effectList = new ListTag();
        for (MobEffectInstance effect : effects) {
            effectList.add(effect.save(new CompoundTag()));
        }
        tag.put("Effects", effectList);

        tag.putString("GameMode", gameMode.getName());
        return tag;
    }

    public static PlayerSnapshot load(CompoundTag tag) {
        PlayerSnapshot snap = new PlayerSnapshot();

        // Initialize fixed-size lists with ItemStack.EMPTY
        for (int i = 0; i < 36; i++) {
            snap.mainInventory.add(ItemStack.EMPTY);
        }
        for (int i = 0; i < 4; i++) {
            snap.armor.add(ItemStack.EMPTY);
        }

        ListTag mainList = tag.getList("Main", Tag.TAG_COMPOUND);
        for (int i = 0; i < mainList.size(); i++) {
            CompoundTag itemTag = mainList.getCompound(i);
            int slot = itemTag.getInt("Slot");
            ItemStack stack = ItemStack.of(itemTag);
            if (slot >= 0 && slot < snap.mainInventory.size()) {
                snap.mainInventory.set(slot, stack);
            }
        }

        ListTag armorList = tag.getList("Armor", Tag.TAG_COMPOUND);
        for (int i = 0; i < armorList.size(); i++) {
            CompoundTag itemTag = armorList.getCompound(i);
            int slot = itemTag.getInt("Slot");
            ItemStack stack = ItemStack.of(itemTag);
            if (slot >= 0 && slot < snap.armor.size()) {
                snap.armor.set(slot, stack);
            }
        }

        if (tag.contains("Offhand", Tag.TAG_COMPOUND)) {
            snap.offhand = ItemStack.of(tag.getCompound("Offhand"));
        }

        snap.experienceLevel = tag.getInt("XpLevel");
        snap.experienceProgress = tag.getFloat("XpProgress");
        snap.totalExperience = tag.getInt("XpTotal");

        if (tag.contains("Dimension")) {
            ResourceLocation loc = ResourceLocation.tryParse(tag.getString("Dimension"));
            if (loc != null) {
                snap.dimension = ResourceKey.create(Registries.DIMENSION, loc);
            }
        }
        snap.x = tag.getDouble("X");
        snap.y = tag.getDouble("Y");
        snap.z = tag.getDouble("Z");
        snap.yRot = tag.getFloat("YRot");
        snap.xRot = tag.getFloat("XRot");

        snap.health = tag.contains("Health") ? tag.getFloat("Health") : 20.0f;
        snap.foodLevel = tag.contains("Food") ? tag.getInt("Food") : 20;
        snap.saturationLevel = tag.contains("Saturation") ? tag.getFloat("Saturation") : 5.0f;
        snap.exhaustionLevel = tag.getFloat("Exhaustion");

        ListTag effectList = tag.getList("Effects", Tag.TAG_COMPOUND);
        for (int i = 0; i < effectList.size(); i++) {
            MobEffectInstance effect = MobEffectInstance.load(effectList.getCompound(i));
            if (effect != null) {
                snap.effects.add(effect);
            }
        }

        if (tag.contains("GameMode")) {
            GameType parsed = GameType.byName(tag.getString("GameMode"), GameType.SURVIVAL);
            snap.gameMode = parsed;
        }
        return snap;
    }
}
