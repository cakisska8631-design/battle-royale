package kr.br;

import net.fabricmc.fabric.api.itemgroup.v1.FabricItemGroup;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.SpawnGroup;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.*;
import net.minecraft.item.tooltip.TooltipType;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.Hand;
import net.minecraft.util.TypedActionResult;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ModContent {
    public static final Map<String, Item> ITEMS = new LinkedHashMap<>();
    public static EntityType<BotEntity> BOT;
    public static final SoundEvent SKILL = sound("skill"), START = sound("start"), WIN = sound("win");

    private static SoundEvent sound(String n) {
        return Registry.register(Registries.SOUND_EVENT, BrMod.id(n), SoundEvent.of(BrMod.id(n)));
    }

    static void add(String name, Item item) {
        ITEMS.put(name, Registry.register(Registries.ITEM, BrMod.id(name), item));
    }

    private static void tip(List<Text> t, String name) {
        t.add(Text.translatable("tip.botroyale." + name).formatted(Formatting.GRAY));
    }

    static class Weapon extends SwordItem {
        final String name;
        Weapon(String name, int damage, float speed) {
            super(ToolMaterials.IRON, new Item.Settings().attributeModifiers(
                SwordItem.createAttributeModifiers(ToolMaterials.IRON, damage, speed)));
            this.name = name;
        }
        @Override
        public void appendTooltip(ItemStack s, TooltipContext c, List<Text> t, TooltipType type) { tip(t, name); }
    }

    static class Shooter extends Item {
        final String name; final int delay;
        Shooter(String name, int delay) { super(new Item.Settings().maxCount(1)); this.name = name; this.delay = delay; }
        @Override
        public TypedActionResult<ItemStack> use(World w, PlayerEntity p, Hand h) {
            if (!w.isClient) Game.shoot(p, 0f);
            p.getItemCooldownManager().set(this, delay);
            return TypedActionResult.success(p.getStackInHand(h), w.isClient);
        }
        @Override
        public void appendTooltip(ItemStack s, TooltipContext c, List<Text> t, TooltipType type) { tip(t, name); }
    }

    static class Gadget extends Item {
        final String name;
        Gadget(String name) { super(new Item.Settings().maxCount(16)); this.name = name; }
        @Override
        public TypedActionResult<ItemStack> use(World w, PlayerEntity p, Hand h) {
            ItemStack stack = p.getStackInHand(h);
            if (w instanceof ServerWorld sw) {
                useGadget(sw, p, name);
                if (!p.isCreative()) stack.decrement(1);
            }
            p.getItemCooldownManager().set(this, 20);
            return TypedActionResult.success(stack, w.isClient);
        }
        @Override
        public void appendTooltip(ItemStack s, TooltipContext c, List<Text> t, TooltipType type) { tip(t, name); }
    }

    static void useGadget(ServerWorld w, LivingEntity e, String name) {
        switch (name) {
            default -> Game.gadget(w, e, name);
            case "bandage" -> e.heal(Game.kitOf(e) == Kit.MEDIC ? 12 : 6);
            case "energy_drink" -> e.addStatusEffect(new StatusEffectInstance(StatusEffects.SPEED, 200, 1));
            case "smoke_bomb" -> {
                e.addStatusEffect(new StatusEffectInstance(StatusEffects.INVISIBILITY, 100));
                w.spawnParticles(ParticleTypes.LARGE_SMOKE, e.getX(), e.getY() + 1, e.getZ(), 150, 2, 1, 2, 0.02);
            }
            case "jump_pad" -> {
                var look = e.getRotationVector();
                e.setVelocity(look.x * 1.2, 1.1, look.z * 1.2);
                e.velocityModified = true;
                e.addStatusEffect(new StatusEffectInstance(StatusEffects.SLOW_FALLING, 80));
            }
        }
        w.spawnParticles(ParticleTypes.HAPPY_VILLAGER, e.getX(), e.getY() + 1, e.getZ(), 10, .4, .5, .4, 0);
        w.playSound(null, e.getBlockPos(), SKILL, SoundCategory.PLAYERS, 1f, 1.4f);
    }

    public static void register() {
        add("bounty_crossbow", new Shooter("bounty_crossbow", 22));
        add("dagger", new Weapon("dagger", 2, -1.6f));
        add("great_shield", new Weapon("great_shield", 1, -2.8f));
        add("grapple_hook", new Weapon("grapple_hook", 2, -2.2f));
        add("arena_sword", new Weapon("arena_sword", 3, -2.4f));
        add("war_hammer", new Weapon("war_hammer", 6, -3.2f));
        add("long_spear", new Weapon("long_spear", 3, -2.6f));
        add("long_bow", new Shooter("long_bow", 18));
        add("great_sword", new Weapon("great_sword", 5, -3.0f));
        for (String g : new String[]{"bandage", "energy_drink", "smoke_bomb", "jump_pad"}) add(g, new Gadget(g));

        Gear.register();

        BOT = Registry.register(Registries.ENTITY_TYPE, BrMod.id("bot"),
            EntityType.Builder.create(BotEntity::new, SpawnGroup.MISC).dimensions(0.6f, 1.8f).maxTrackingRange(12).build("bot"));
        FabricDefaultAttributeRegistry.register(BOT, BotEntity.attributes());
        add("bot_spawn_egg", new SpawnEggItem(BOT, 0xFFFFFF, 0xFFFFFF, new Item.Settings()) {
            @Override
            public void appendTooltip(ItemStack s, TooltipContext c, List<Text> t, TooltipType type) {
                for (int i = 1; i <= 4; i++) tip(t, "bot" + i);
            }
        });

        Registry.register(Registries.ITEM_GROUP, BrMod.id("tab"), FabricItemGroup.builder()
            .displayName(Text.translatable("itemGroup.botroyale"))
            .icon(() -> new ItemStack(ITEMS.get("great_sword")))
            .entries((ctx, entries) -> new ArrayList<>(ITEMS.values()).forEach(entries::add))
            .build());
    }
}
