package kr.br;

import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.*;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.recipe.Ingredient;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundEvents;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public class Gear {
    public static final String[] GADGETS = {"grenade", "medkit", "molotov", "escape_rod", "frost_bomb", "wall_builder",
        "xray_goggles", "heal_totem", "lightning_bomb", "tp_dice", "blackhole_grenade", "sleep_bomb", "swap_orb",
        "auto_turret", "mine", "strike_flare", "speed_syringe", "drone", "trap_box", "ice_mine", "rescue_rope",
        "reset_potion", "gravity_bomb", "decoy_doll", "fortress", "heal_drone", "flash_bang", "sticky_bomb",
        "summon_whistle", "exit_portal", "supply_ticket", "rage_potion"};
    public static final String[] WEAPONS = {"whip", "boomerang", "twin_blades", "flamethrower", "scatter_crossbow",
        "twin_spear", "chainsaw", "ice_bow", "blast_crossbow"};
    public static final List<String> EQUIPMENT = new ArrayList<>();

    static class Armor extends ArmorItem {
        final String name;
        Armor(String name, RegistryEntry<ArmorMaterial> m, ArmorItem.Type type) {
            super(m, type, new Item.Settings().maxDamage(type.getMaxDamage(20)));
            this.name = name;
        }
        @Override
        public void appendTooltip(ItemStack s, TooltipContext c, List<Text> t, TooltipType tt) {
            t.add(Text.translatable("tip.botroyale." + name).formatted(Formatting.GRAY));
        }
    }

    static class Info extends Item {
        final String name;
        Info(String name) { super(new Item.Settings().maxCount(1)); this.name = name; }
        @Override
        public void appendTooltip(ItemStack s, TooltipContext c, List<Text> t, TooltipType tt) {
            t.add(Text.translatable("tip.botroyale." + name).formatted(Formatting.GRAY));
        }
    }

    static class Ranged extends Info {
        final int delay;
        Ranged(String name, int delay) { super(name); this.delay = delay; }
        @Override
        public TypedActionResult<ItemStack> use(World w, PlayerEntity p, Hand h) {
            if (w instanceof ServerWorld sw) Game.weapon(sw, p, name);
            p.getItemCooldownManager().set(this, delay);
            return TypedActionResult.success(p.getStackInHand(h), w.isClient);
        }
    }

    private static void armor(String name, ArmorItem.Type type, int defense) {
        Map<ArmorItem.Type, Integer> map = new EnumMap<>(ArmorItem.Type.class);
        map.put(type, defense);
        RegistryEntry<ArmorMaterial> m = Registry.registerReference(Registries.ARMOR_MATERIAL, BrMod.id(name),
            new ArmorMaterial(map, 10, SoundEvents.ITEM_ARMOR_EQUIP_IRON, () -> Ingredient.ofItems(Items.IRON_INGOT),
                List.of(new ArmorMaterial.Layer(BrMod.id(name))), 1f, 0f));
        ModContent.add(name, new Armor(name, m, type));
        EQUIPMENT.add(name);
    }

    static void register() {
        for (String g : GADGETS) ModContent.add(g, new ModContent.Gadget(g));
        ModContent.add("revive_charm", new Info("revive_charm"));
        ModContent.add("tracking_compass", new Ranged("tracking_compass", 20));
        ModContent.add("whip", new Ranged("whip", 16));
        ModContent.add("boomerang", new Ranged("boomerang", 24));
        ModContent.add("twin_blades", new ModContent.Weapon("twin_blades", 2, -1.2f));
        ModContent.add("flamethrower", new Ranged("flamethrower", 8));
        ModContent.add("scatter_crossbow", new Ranged("scatter_crossbow", 35));
        ModContent.add("twin_spear", new ModContent.Weapon("twin_spear", 4, -2.5f));
        ModContent.add("chainsaw", new ModContent.Weapon("chainsaw", 1, 0f));
        ModContent.add("ice_bow", new Ranged("ice_bow", 24));
        ModContent.add("blast_crossbow", new Ranged("blast_crossbow", 50));
        armor("double_jump_boots", ArmorItem.Type.BOOTS, 2);
        armor("lava_boots", ArmorItem.Type.BOOTS, 2);
        armor("dash_boots", ArmorItem.Type.BOOTS, 2);
        armor("gale_boots", ArmorItem.Type.BOOTS, 1);
        armor("glide_cape", ArmorItem.Type.CHESTPLATE, 3);
        armor("thorn_armor", ArmorItem.Type.CHESTPLATE, 6);
        armor("cloak", ArmorItem.Type.CHESTPLATE, 3);
        armor("jetpack", ArmorItem.Type.CHESTPLATE, 4);
        armor("giant_armor", ArmorItem.Type.CHESTPLATE, 7);
        armor("blast_armor", ArmorItem.Type.CHESTPLATE, 6);
        armor("hunter_cape", ArmorItem.Type.CHESTPLATE, 3);
        armor("night_helmet", ArmorItem.Type.HELMET, 3);
        armor("dive_helmet", ArmorItem.Type.HELMET, 3);
        for (String n : new String[]{"magnet_glove", "vamp_ring", "counter_shield", "reflect_shield"}) {
            ModContent.add(n, new Info(n));
            EQUIPMENT.add(n);
        }
    }

    static boolean has(LivingEntity e, String name) {
        Item item = ModContent.ITEMS.get(name);
        for (ItemStack s : e.getArmorItems()) if (s.isOf(item)) return true;
        if (e.getOffHandStack().isOf(item)) return true;
        if (e instanceof PlayerEntity p && (name.equals("magnet_glove") || name.equals("vamp_ring") || name.equals("revive_charm")))
            for (ItemStack s : p.getInventory().main) if (s.isOf(item)) return true;
        return false;
    }
}
