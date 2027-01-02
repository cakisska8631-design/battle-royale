package kr.br;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.ai.pathing.PathNodeType;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.item.*;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;

import java.util.*;

public class BotEntity extends PathAwareEntity {
    private final Set<BlockPos> looted = new HashSet<>();
    private final List<ItemStack> bag = new ArrayList<>();
    private ItemStack melee = ItemStack.EMPTY, bow = ItemStack.EMPTY;
    private int attackWait, healWait, gadgetWait = 100;
    private boolean fleeing;
    public int decoyLife = -1;
    public UUID owner;

    public BotEntity(EntityType<? extends BotEntity> type, World world) {
        super(type, world);
        setPersistent();
        setPathfindingPenalty(PathNodeType.LAVA, -1f);
        setPathfindingPenalty(PathNodeType.DAMAGE_FIRE, -1f);
        setPathfindingPenalty(PathNodeType.DANGER_FIRE, 16f);
    }

    public static DefaultAttributeContainer.Builder attributes() {
        return MobEntity.createMobAttributes()
            .add(EntityAttributes.GENERIC_MAX_HEALTH, 20)
            .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.29)
            .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 2)
            .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 48);
    }

    @Override
    protected void initGoals() { goalSelector.add(0, new SwimGoal(this)); }

    @Override
    public boolean canImmediatelyDespawn(double distance) { return false; }

    private static double power(ItemStack s) {
        if (s.isEmpty()) return 0;
        Item i = s.getItem();
        if (i == Items.NETHERITE_SWORD || i == Items.NETHERITE_AXE || i == Items.MACE) return 9;
        if (i == Items.DIAMOND_SWORD || i == Items.DIAMOND_AXE || i == Items.TRIDENT) return 8;
        if (i instanceof ModContent.Weapon) return 7;
        if (i == Items.IRON_SWORD || i == Items.IRON_AXE) return 6;
        if (i == Items.STONE_SWORD || i == Items.STONE_AXE) return 5;
        return 4;
    }

    /** 상자에서 쓸 만한 것을 챙긴다. 챙겼으면 true */
    public boolean take(ItemStack stack) {
        Item i = stack.getItem();
        if (i instanceof ArmorItem a) {
            ItemStack now = getEquippedStack(a.getSlotType());
            if (now.isEmpty() || now.getItem() instanceof ArmorItem old && a.getProtection() > old.getProtection()) {
                equipStack(a.getSlotType(), stack.copy());
                return true;
            }
            return false;
        }
        if (i instanceof SwordItem || i instanceof AxeItem || i == Items.MACE || i == Items.TRIDENT) {
            if (power(stack) <= power(melee.isEmpty() ? getMainHandStack() : melee)) return false;
            melee = stack.copy();
            equipStack(EquipmentSlot.MAINHAND, melee);
            return true;
        }
        if (i == Items.BOW || i == Items.CROSSBOW) { if (!bow.isEmpty()) return false; bow = stack.copy(); return true; }
        if (i == Items.SHIELD || i == ModContent.ITEMS.get("counter_shield") || i == ModContent.ITEMS.get("reflect_shield")) {
            if (!getOffHandStack().isEmpty()) return false;
            equipStack(EquipmentSlot.OFFHAND, stack.copy());
            return true;
        }
        boolean useful = i instanceof ModContent.Gadget || i == ModContent.ITEMS.get("revive_charm") || i == Items.GOLDEN_APPLE
            || i == Items.ENCHANTED_GOLDEN_APPLE || i == Items.COOKED_BEEF || i == Items.BREAD || i == Items.COBBLESTONE;
        if (!useful || bag.size() >= 12) return false;
        bag.add(stack.copy());
        return true;
    }

    public boolean takeFromBag(Item item) {
        for (ItemStack s : bag) if (s.isOf(item)) {
            s.decrement(1);
            bag.removeIf(ItemStack::isEmpty);
            return true;
        }
        return false;
    }

    private boolean healUp(ServerWorld world) {
        for (String n : new String[]{"medkit", "bandage", "heal_totem", "heal_drone"})
            if (takeFromBag(ModContent.ITEMS.get(n))) { ModContent.useGadget(world, this, n); return true; }
        if (takeFromBag(Items.ENCHANTED_GOLDEN_APPLE) || takeFromBag(Items.GOLDEN_APPLE)) { heal(10); return true; }
        if (takeFromBag(Items.COOKED_BEEF) || takeFromBag(Items.BREAD)) { heal(4); return true; }
        return false;
    }

    private void useAttackGadget(ServerWorld world, double d) {
        if (d > 20 || gadgetWait > 0) return;
        for (ItemStack s : bag) {
            if (s.getItem() instanceof ModContent.Gadget g && !Set.of("medkit", "bandage", "heal_totem", "heal_drone",
                    "smoke_bomb", "tp_dice", "exit_portal", "escape_rod").contains(g.name)
                    && !(d < 5 && (g.name.contains("grenade") || g.name.contains("bomb")))) {
                String n = g.name;
                takeFromBag(g);
                ModContent.useGadget(world, this, n);
                gadgetWait = 120 - Game.level() * 30;
                return;
            }
        }
    }

    private void walk(Vec3d to, double speed) {
        Vec3d d = to.subtract(getPos());
        if (d.length() > 16) d = d.normalize().multiply(16);
        getNavigation().startMovingTo(getX() + d.x, getY() + d.y, getZ() + d.z, speed);
    }

    @Override
    public void tick() {
        super.tick();
        if (!(getWorld() instanceof ServerWorld world)) return;
        if (decoyLife > 0 && --decoyLife == 0) { discard(); return; }
        if (decoyLife >= 0) return;
        if (attackWait > 0) attackWait--;
        if (healWait > 0) healWait--;
        if (gadgetWait > 0) gadgetWait--;

        for (Game.Danger danger : Game.dangers) {
            if (Game.level() > 0 && getPos().distanceTo(danger.pos()) < danger.radius()) {
                Vec3d away = getPos().subtract(danger.pos()).multiply(1, 0, 1).normalize().multiply(7);
                getNavigation().startMovingTo(getX() + away.x, getY(), getZ() + away.z, 1.4);
                return;
            }
        }
        {
            int every = world.getClosestPlayer(this, 64) != null ? 5 : 30;
            if ((age + getId()) % every != 0) return;
        }
        setSneaking(false);

        if (Game.active() && Math.hypot(getX() - Game.centerX(), getZ() - Game.centerZ()) > Game.zone() * 0.9) {
            walk(new Vec3d(Game.centerX(), getY(), Game.centerZ()), 1.3);
            return;
        }
        LivingEntity target = Game.nearestEnemy(this, 32);
        setTarget(target);
        float hp = getHealth() / getMaxHealth();
        if (hp < 0.35f && Game.aliveCount() > 3) fleeing = true;
        if (hp > 0.7f) fleeing = false;
        if (hp < 0.6f && healWait == 0 && healUp(world)) healWait = 60;

        if (fleeing && target != null) {
            Vec3d away = getPos().subtract(target.getPos()).multiply(1, 0, 1).normalize();
            if (distanceTo(target) < 10 && gadgetWait == 0) {
                if (takeFromBag(Items.COBBLESTONE)) {
                    Game.wallAt(getBlockPos(), Direction.getFacing(-away.x, 0, -away.z).getHorizontal(), 2);
                    gadgetWait = 80;
                } else if (takeFromBag(ModContent.ITEMS.get("smoke_bomb"))) {
                    ModContent.useGadget(world, this, "smoke_bomb");
                    gadgetWait = 80;
                }
            }
            if (getNavigation().startMovingTo(getX() + away.x * 12, getY(), getZ() + away.z * 12, 1.35)) return;
            fleeing = false;
        }

        BlockPos chest = Game.nearestChest(getBlockPos(), looted);
        if (chest != null && (target == null || distanceTo(target) > 14) && chest.isWithinDistance(getBlockPos(), 40)) {
            if (chest.isWithinDistance(getBlockPos(), 2.8)) {
                looted.add(chest);
                Game.botLoot(this, chest);
            } else if (!getNavigation().startMovingTo(chest.getX() + .5, chest.getY(), chest.getZ() + .5, 1.15)) looted.add(chest);
            return;
        }
        if (target == null) target = Game.nearestEnemy(this, 800);
        if (target == null) {
            if (random.nextInt(8) == 0) { setSneaking(true); setYaw(random.nextInt(360)); setHeadYaw(getYaw()); }
            if (random.nextInt(12) == 0) getJumpControl().setActive();
            return;
        }
        double d = distanceTo(target);
        getLookControl().lookAt(target, 60, 60);
        Kit kit = Game.kitOf(this);
        if (kit != null && kit.cooldown > 0 && d < 12) Game.useSkill(this, target);
        if (canSee(target)) useAttackGadget(world, d);
        boolean ranged = (!bow.isEmpty() || kit == Kit.ARCHER || kit == Kit.BOUNTY) && d > 8 && d < 28 && canSee(target);
        if (ranged) {
            if (!bow.isEmpty() && !getMainHandStack().isOf(bow.getItem())) equipStack(EquipmentSlot.MAINHAND, bow);
            getNavigation().stop();
            lookAtEntity(target, 360, 360);
            getMoveControl().strafeTo(0, random.nextBoolean() ? 0.6f : -0.6f);
            if (attackWait == 0) { Game.shootAt(this, target); attackWait = 36 - Game.level() * 8; }
            return;
        }
        if (!melee.isEmpty() && !getMainHandStack().isOf(melee.getItem())) equipStack(EquipmentSlot.MAINHAND, melee);
        if (getOffHandStack().isOf(Items.SHIELD)) {
            if (target.getMainHandStack().isOf(Items.BOW) && d > 4) setCurrentHand(Hand.OFF_HAND);
            else clearActiveItem();
        }
        if (d < 3.5 && Game.level() > 0) {
            getMoveControl().strafeTo(attackWait > 10 ? -0.4f : 0.3f, random.nextBoolean() ? 0.5f : -0.5f);
            if (isOnGround() && attackWait < 8) getJumpControl().setActive();
        } else walk(target.getPos(), 1.25);
    }

    @Override
    public void tickMovement() {
        tickHandSwing();
        super.tickMovement();
        if (getWorld().isClient || decoyLife >= 0 || attackWait > 0) return;
        LivingEntity target = Game.nearestEnemy(this, 3);
        if (target != null && canSee(target)) {
            lookAtEntity(target, 360, 360);
            swingHand(Hand.MAIN_HAND);
            tryAttack(target);
            attackWait = 22 - Game.level() * 5;
        }
    }
}
