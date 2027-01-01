package kr.br;

import net.minecraft.entity.EntityType;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.ai.goal.SwimGoal;
import net.minecraft.entity.attribute.DefaultAttributeContainer;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.entity.mob.PathAwareEntity;
import net.minecraft.item.ItemStack;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import java.util.HashSet;
import java.util.Set;

public class BotEntity extends PathAwareEntity {
    private final Set<BlockPos> looted = new HashSet<>();
    private int attackWait, healWait;
    public int decoyLife = -1;
    public java.util.UUID owner;

    public BotEntity(EntityType<? extends BotEntity> type, World world) {
        super(type, world);
        setPersistent();
    }

    public static DefaultAttributeContainer.Builder attributes() {
        return MobEntity.createMobAttributes()
            .add(EntityAttributes.GENERIC_MAX_HEALTH, 20)
            .add(EntityAttributes.GENERIC_MOVEMENT_SPEED, 0.28)
            .add(EntityAttributes.GENERIC_ATTACK_DAMAGE, 2)
            .add(EntityAttributes.GENERIC_FOLLOW_RANGE, 48);
    }

    @Override
    protected void initGoals() { goalSelector.add(0, new SwimGoal(this)); }

    @Override
    public boolean canImmediatelyDespawn(double distance) { return false; }

    @Override
    public void tick() {
        super.tick();
        if (!(getWorld() instanceof ServerWorld world)) return;
        if (decoyLife > 0 && --decoyLife == 0) { discard(); return; }
        if (decoyLife >= 0) return;
        if (attackWait > 0) attackWait--;
        if (healWait > 0) healWait--;
        if (getHealth() < getMaxHealth() * 0.4f && healWait == 0) {
            ModContent.useGadget(world, this, "bandage");
            healWait = 300;
        }
        if ((age + getId()) % 10 != 0) return;

        LivingEntity target = Game.nearestEnemy(this, 24);
        BlockPos chest = Game.nearestChest(getBlockPos(), looted);
        if (target == null && chest != null && chest.isWithinDistance(getBlockPos(), 32)) {
            if (chest.isWithinDistance(getBlockPos(), 2.5)) {
                looted.add(chest);
                Game.botLoot(this, chest);
            } else getNavigation().startMovingTo(chest.getX() + .5, chest.getY(), chest.getZ() + .5, 1.0);
            return;
        }
        if (target == null) target = Game.nearestEnemy(this, 400);
        if (target == null) {
            if (Game.active()) getNavigation().startMovingTo(Game.centerX(), getY(), Game.centerZ(), 1.0);
            return;
        }
        getLookControl().lookAt(target, 60, 60);
        double d = distanceTo(target);
        Kit kit = Game.kitOf(this);
        if (kit != null && kit.cooldown > 0 && d < 12) Game.useSkill(this, target);
        if (kit != null && (kit == Kit.ARCHER || kit == Kit.BOUNTY) && d > 5 && d < 24 && canSee(target)) {
            getNavigation().stop();
            lookAtEntity(target, 360, 360);
            if (attackWait == 0) { Game.shootAt(this, target); attackWait = 40 - Game.level() * 8; }
        } else if (d > 20) {
            var dir = target.getPos().subtract(getPos()).normalize().multiply(16);
            getNavigation().startMovingTo(getX() + dir.x, target.getY(), getZ() + dir.z, 1.1);
        } else getNavigation().startMovingTo(target, 1.15);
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
            attackWait = 24 - Game.level() * 5;
        }
    }

    public void equipBetter(EquipmentSlot slot, ItemStack stack) {
        if (getEquippedStack(slot).isEmpty()) equipStack(slot, stack.copy());
    }
}
