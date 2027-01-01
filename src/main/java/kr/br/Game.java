package kr.br;

import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.entity.EquipmentSlot;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.attribute.EntityAttribute;
import net.minecraft.entity.attribute.EntityAttributeModifier;
import net.minecraft.entity.attribute.EntityAttributes;
import net.minecraft.entity.boss.BossBar;
import net.minecraft.entity.boss.ServerBossBar;
import net.minecraft.entity.damage.DamageSource;
import net.minecraft.entity.effect.StatusEffect;
import net.minecraft.entity.effect.StatusEffectInstance;
import net.minecraft.entity.effect.StatusEffects;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.entity.projectile.ArrowEntity;
import net.minecraft.entity.projectile.PersistentProjectileEntity;
import net.minecraft.item.ArmorItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.item.SwordItem;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtList;
import net.minecraft.network.packet.s2c.play.SubtitleS2CPacket;
import net.minecraft.network.packet.s2c.play.TitleS2CPacket;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.entry.RegistryEntry;
import net.minecraft.registry.tag.DamageTypeTags;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.sound.SoundCategory;
import net.minecraft.text.Text;
import net.minecraft.util.WorldSavePath;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.GameMode;
import net.minecraft.world.GameRules;
import net.minecraft.world.World;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class Game {
    static class Fighter {
        final LivingEntity e; final Kit kit;
        long ready; int kills, stacks; boolean revived; long reflectUntil; UUID mark;
        Fighter(LivingEntity e, Kit kit) { this.e = e; this.kit = kit; }
    }
    record Trap(BlockPos pos, UUID owner) {}
    record Delayed(long at, Runnable run) {}

    private static final Map<UUID, Fighter> fighters = new LinkedHashMap<>();
    private static final List<Trap> traps = new ArrayList<>();
    private static final List<Delayed> delayed = new ArrayList<>();
    private static final Random rand = new Random();
    private static ServerWorld world;
    private static ServerPlayerEntity player;
    private static MapBuilder map;
    private static ServerBossBar bar;
    private static int level, count;
    private static long time;
    private static boolean running, mobSpawning;
    private static double zone;

    public static boolean active() { return running; }
    public static int level() { return level; }
    public static double centerX() { return map.cx; }
    public static double centerZ() { return map.cz; }
    public static boolean isPlayer(ServerPlayerEntity p) { return player != null && p.getUuid().equals(player.getUuid()); }
    public static int aliveCount() { return fighters.size(); }
    public static Kit kitOf(LivingEntity e) { Fighter f = fighters.get(e.getUuid()); return f == null ? null : f.kit; }

    private static Path file(MinecraftServer s) { return s.getSavePath(WorldSavePath.ROOT).resolve("botroyale.nbt"); }
    private static Path counter(MinecraftServer s) { return s.getSavePath(WorldSavePath.ROOT).resolve("botroyale_count.txt"); }

    public static void start(ServerPlayerEntity p, int total, int lv) {
        if (player != null) { p.sendMessage(Text.literal("이미 게임 중이에요")); return; }
        if (p.getServerWorld().getRegistryKey() != World.OVERWORLD) { p.sendMessage(Text.literal("오버월드에서 시작해 주세요")); return; }
        int matchNo = 0;
        try {
            if (Files.exists(counter(p.server))) matchNo = Integer.parseInt(Files.readString(counter(p.server)).trim());
            Files.writeString(counter(p.server), String.valueOf(matchNo + 1));
            NbtCompound n = new NbtCompound();
            n.put("inv", p.getInventory().writeNbt(new NbtList()));
            n.putDouble("x", p.getX()); n.putDouble("y", p.getY()); n.putDouble("z", p.getZ());
            n.putInt("mode", p.interactionManager.getGameMode().getId());
            n.putString("uuid", p.getUuidAsString());
            NbtIo.write(n, file(p.server));
        } catch (Exception ex) {
            p.sendMessage(Text.literal("인벤토리를 저장하지 못해서 시작하지 않았어요"));
            return;
        }
        player = p; world = p.getServerWorld(); count = total; level = lv; time = 0; running = false;
        int radius = Math.min(112, 48 + total);
        map = new MapBuilder(world, 20000 + matchNo * 600, 20000, radius, rand.nextInt(4));
        map.force(true);
        mobSpawning = world.getGameRules().getBoolean(GameRules.DO_MOB_SPAWNING);
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(false, p.server);
        bar = new ServerBossBar(Text.literal("맵 생성 중..."), BossBar.Color.RED, BossBar.Style.PROGRESS);
        bar.addPlayer(p);
    }

    private static void begin() {
        running = true; zone = map.radius * 1.42;
        world.setTimeOfDay(1000);
        player.getInventory().clear();
        player.clearStatusEffects();
        player.changeGameMode(GameMode.SURVIVAL);
        BlockPos s = map.spawn();
        player.teleport(world, s.getX() + .5, s.getY(), s.getZ() + .5, 0, 0);
        player.setHealth(player.getMaxHealth());
        player.getHungerManager().setFoodLevel(20);
        join(player, Kit.values()[rand.nextInt(Kit.values().length)]);
        for (int i = 1; i < count; i++) {
            BotEntity bot = ModContent.BOT.create(world);
            if (bot == null) continue;
            BlockPos pos = map.spawn();
            for (int t = 0; t < 10 && pos.isWithinDistance(s, 20); t++) pos = map.spawn();
            bot.refreshPositionAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, rand.nextInt(360), 0);
            world.spawnEntity(bot);
            Kit k = Kit.values()[rand.nextInt(Kit.values().length)];
            bot.setCustomName(Text.literal("봇" + i + " [" + k.title + "]"));
            join(bot, k);
        }
        Kit k = fighters.get(player.getUuid()).kit;
        title(player, "§6" + k.title, k.desc);
        sound(player, ModContent.START);
    }

    private static void title(ServerPlayerEntity p, String a, String b) {
        p.networkHandler.sendPacket(new SubtitleS2CPacket(Text.literal(b)));
        p.networkHandler.sendPacket(new TitleS2CPacket(Text.literal(a)));
    }

    private static void sound(LivingEntity e, net.minecraft.sound.SoundEvent s) {
        e.getWorld().playSound(null, e.getBlockPos(), s, SoundCategory.PLAYERS, 1f, 1f);
    }

    private static void join(LivingEntity e, Kit k) {
        fighters.put(e.getUuid(), new Fighter(e, k));
        if (k.weapon != null) {
            ItemStack w = new ItemStack(ModContent.ITEMS.get(k.weapon));
            if (e instanceof PlayerEntity p) p.giveItemStack(w); else e.equipStack(EquipmentSlot.MAINHAND, w);
        }
        if (k == Kit.LANCER) modify(e, EntityAttributes.PLAYER_ENTITY_INTERACTION_RANGE, "reach", 1);
    }

    public static void testKit(ServerPlayerEntity p, Kit k) {
        if (player != null) return;
        fighters.put(p.getUuid(), new Fighter(p, k));
        if (k.weapon != null) p.giveItemStack(new ItemStack(ModContent.ITEMS.get(k.weapon)));
        p.sendMessage(Text.literal("연습 키트: " + k.title + " - " + k.desc));
    }

    private static void modify(LivingEntity e, RegistryEntry<EntityAttribute> a, String name, double value) {
        var inst = e.getAttributeInstance(a);
        if (inst == null) return;
        inst.removeModifier(BrMod.id(name));
        if (value != 0) inst.addTemporaryModifier(new EntityAttributeModifier(BrMod.id(name), value, EntityAttributeModifier.Operation.ADD_VALUE));
    }

    private static void effect(LivingEntity e, RegistryEntry<StatusEffect> s, int ticks, int amp) {
        e.addStatusEffect(new StatusEffectInstance(s, ticks, amp));
    }

    private static void fx(ParticleEffect p, Vec3d v, int n, double spread) {
        world.spawnParticles(p, v.x, v.y + 1, v.z, n, spread, .5, spread, .05);
    }

    public static LivingEntity nearestEnemy(LivingEntity self, double range) {
        if (!running) return null;
        LivingEntity best = null; double bd = range * range;
        for (Fighter f : fighters.values()) {
            LivingEntity e = f.e;
            if (e == self || !e.isAlive()) continue;
            double d = e.squaredDistanceTo(self);
            if (e.isInvisible() && d > 9) continue;
            if (d < bd) { bd = d; best = e; }
        }
        for (BotEntity decoy : self.getWorld().getEntitiesByClass(BotEntity.class, self.getBoundingBox().expand(Math.min(range, 24)),
                b -> b != self && b.decoyLife > 0 && !self.getUuid().equals(b.owner))) {
            double d = decoy.squaredDistanceTo(self);
            if (d < bd) { bd = d; best = decoy; }
        }
        return best;
    }

    public static BlockPos nearestChest(BlockPos from, Set<BlockPos> skip) {
        if (!running) return null;
        BlockPos best = null; double bd = Double.MAX_VALUE;
        for (BlockPos c : map.chests) {
            if (skip.contains(c)) continue;
            double d = c.getSquaredDistance(from);
            if (d < bd) { bd = d; best = c; }
        }
        return best;
    }

    public static void botLoot(BotEntity bot, BlockPos pos) {
        if (!(world.getBlockEntity(pos) instanceof ChestBlockEntity chest)) return;
        for (int i = 0; i < chest.size(); i++) {
            ItemStack s = chest.getStack(i);
            if (s.getItem() instanceof ArmorItem a && bot.getEquippedStack(a.getSlotType()).isEmpty()) {
                bot.equipBetter(a.getSlotType(), s); chest.removeStack(i);
            } else if (s.getItem() instanceof SwordItem && bot.getMainHandStack().isEmpty()) {
                bot.equipBetter(EquipmentSlot.MAINHAND, s); chest.removeStack(i);
            }
        }
    }

    public static void onOpen(ServerPlayerEntity p, BlockPos pos) {
        if (!running || !isPlayer(p) || kitOf(p) != Kit.COLLECTOR || !map.unopened.remove(pos)) return;
        p.giveItemStack(map.loot(false));
    }

    public static void shoot(LivingEntity e, float yawOffset) {
        ArrowEntity a = new ArrowEntity(e.getWorld(), e, new ItemStack(Items.ARROW), null);
        a.setVelocity(e, e.getPitch(), e.getYaw() + yawOffset, 0f, 2.8f, 1f);
        a.pickupType = PersistentProjectileEntity.PickupPermission.DISALLOWED;
        e.getWorld().spawnEntity(a);
        sound(e, ModContent.SKILL);
    }

    public static void shootAt(LivingEntity e, LivingEntity t) {
        ArrowEntity a = new ArrowEntity(e.getWorld(), e, new ItemStack(Items.ARROW), null);
        double dx = t.getX() - e.getX(), dz = t.getZ() - e.getZ();
        double dy = t.getBodyY(0.4) - a.getY() + Math.sqrt(dx * dx + dz * dz) * 0.1;
        a.setVelocity(dx, dy, dz, 2.2f, 8f - level * 3f);
        a.pickupType = PersistentProjectileEntity.PickupPermission.DISALLOWED;
        e.getWorld().spawnEntity(a);
    }

    public static void playerSkill(ServerPlayerEntity p) {
        Fighter f = fighters.get(p.getUuid());
        if (f == null || f.kit.cooldown == 0) { p.sendMessage(Text.literal("사용할 스킬이 없어요"), true); return; }
        world = p.getServerWorld();
        long wait = f.ready - p.server.getTicks();
        if (wait > 0) { p.sendMessage(Text.literal("쿨타임 " + (wait / 20 + 1) + "초"), true); return; }
        useSkill(p, null);
    }

    public static void useSkill(LivingEntity e, LivingEntity target) {
        Fighter f = fighters.get(e.getUuid());
        if (f == null || f.kit.cooldown == 0) return;
        long now = world.getServer().getTicks();
        if (f.ready > now) return;
        Vec3d at = e.getPos(), look = e.getRotationVector();
        Vec3d aim = target != null ? target.getPos() : e.raycast(24, 0, false).getPos();
        if (target == null) {
            double bd = 0.9;
            for (LivingEntity o : world.getEntitiesByClass(LivingEntity.class, e.getBoundingBox().expand(16), o -> o != e)) {
                double dot = o.getEyePos().subtract(e.getEyePos()).normalize().dotProduct(look);
                if (dot > bd && e.canSee(o)) { bd = dot; target = o; }
            }
        }
        switch (f.kit) {
            case GAMBLER -> {
                int r = rand.nextInt(6);
                List<RegistryEntry<StatusEffect>> list = List.of(StatusEffects.SPEED, StatusEffects.STRENGTH,
                    StatusEffects.REGENERATION, StatusEffects.RESISTANCE, StatusEffects.SLOWNESS, StatusEffects.WEAKNESS);
                effect(e, list.get(r), 160, 1);
                if (e instanceof PlayerEntity p) p.sendMessage(Text.literal(r < 4 ? "§a대박!" : "§c꽝!"), true);
            }
            case ASSASSIN -> {
                if (target == null) return;
                Vec3d back = target.getPos().subtract(target.getRotationVector().multiply(1, 0, 1).normalize().multiply(1.5));
                if (!world.isSpaceEmpty(e, e.getBoundingBox().offset(back.subtract(at)))) back = target.getPos();
                e.requestTeleport(back.x, back.y, back.z);
            }
            case GRAPPLE, LANCER -> {
                Vec3d v = f.kit == Kit.GRAPPLE ? aim.subtract(at).normalize().multiply(1.8).add(0, .4, 0) : look.multiply(1.8, 0, 1.8).add(0, .25, 0);
                e.setVelocity(v); e.velocityModified = true;
                effect(e, StatusEffects.SLOW_FALLING, 40, 0);
                if (f.kit == Kit.LANCER) area(e, at.add(look.multiply(3)), 3, o -> o.damage(source(e), 6));
            }
            case TRAPPER -> traps.add(new Trap(e.getBlockPos(), e.getUuid()));
            case GLADIATOR -> {
                if (target == null || e.distanceTo(target) > 5) return;
                cage(e.getBlockPos());
            }
            case MEDIC -> {
                for (int i = 0; i < 6; i++) later(i * 20, () -> {
                    fx(ParticleTypes.HEART, at, 12, 2);
                    if (e.isAlive() && e.getPos().distanceTo(at) < 4) e.heal(2);
                });
            }
            case BOMBER -> {
                Vec3d spot = aim;
                fx(ParticleTypes.FLAME, spot, 30, .3);
                later(20, () -> world.createExplosion(e, spot.x, spot.y + .5, spot.z, 3f, World.ExplosionSourceType.NONE));
            }
            case BREAKER -> area(e, at, 5, o -> {
                o.damage(source(e), 5); o.addVelocity(0, .8, 0); o.velocityModified = true;
            });
            case PUPPET -> {
                BotEntity decoy = ModContent.BOT.create(world);
                if (decoy == null) return;
                decoy.decoyLife = 160;
                decoy.owner = e.getUuid();
                decoy.setCustomName(e.getName());
                decoy.refreshPositionAndAngles(e.getX() + look.x * 2, e.getY(), e.getZ() + look.z * 2, e.getYaw(), 0);
                world.spawnEntity(decoy);
                effect(e, StatusEffects.INVISIBILITY, 60, 0);
            }
            case ARCHER -> { for (int i = -2; i <= 2; i++) shoot(e, i * 7f); }
            case COLLECTOR -> {
                BlockPos c = nearestChest(e.getBlockPos(), Set.of());
                if (c == null) return;
                if (e instanceof PlayerEntity p) p.sendMessage(Text.literal("가장 가까운 상자: " + c.toShortString()));
                for (int i = 1; i < 30; i++) fx(ParticleTypes.END_ROD, at.lerp(Vec3d.ofCenter(c), i / 30.0), 1, 0);
            }
            case AVENGER -> f.reflectUntil = now + 80;
            case GHOST -> {
                Vec3d flat = look.multiply(1, 0, 1).normalize();
                boolean moved = false;
                for (double d = 6; d >= 2 && !moved; d -= .5) {
                    Vec3d to = at.add(flat.multiply(d));
                    if (world.isSpaceEmpty(e, e.getBoundingBox().offset(to.subtract(at)))) {
                        e.requestTeleport(to.x, to.y, to.z); moved = true;
                    }
                }
                if (!moved) return;
            }
            default -> {}
        }
        f.ready = now + f.kit.cooldown * 20L;
        fx(ParticleTypes.WITCH, at, 25, .6);
        sound(e, ModContent.SKILL);
    }

    private static DamageSource source(LivingEntity e) {
        return e instanceof PlayerEntity p ? world.getDamageSources().playerAttack(p) : world.getDamageSources().mobAttack(e);
    }

    private static void area(LivingEntity self, Vec3d at, double r, java.util.function.Consumer<LivingEntity> c) {
        fx(ParticleTypes.EXPLOSION, at, 8, r / 2);
        for (LivingEntity o : world.getEntitiesByClass(LivingEntity.class,
                self.getBoundingBox().offset(at.subtract(self.getPos())).expand(r), o -> o != self)) c.accept(o);
    }

    private static void cage(BlockPos center) {
        List<BlockPos> placed = new ArrayList<>();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) {
            if (Math.max(Math.abs(x), Math.abs(z)) != 4) continue;
            for (int y = 0; y < 3; y++) {
                BlockPos p = center.add(x, y, z);
                if (world.getBlockState(p).isAir()) { world.setBlockState(p, Blocks.IRON_BARS.getDefaultState()); placed.add(p); }
            }
        }
        later(160, () -> placed.forEach(p -> world.setBlockState(p, Blocks.AIR.getDefaultState())));
    }

    private static void later(int ticks, Runnable r) { delayed.add(new Delayed(world.getServer().getTicks() + ticks, r)); }

    public static float modifyDamage(LivingEntity victim, DamageSource src, float amount) {
        Fighter v = fighters.get(victim.getUuid());
        Fighter a = src.getAttacker() instanceof LivingEntity l ? fighters.get(l.getUuid()) : null;
        if (v != null && v.kit == Kit.BOMBER && src.isIn(DamageTypeTags.IS_EXPLOSION)) return 0;
        if (a != null && a != v) {
            LivingEntity at = a.e;
            if (a.kit == Kit.REAPER) amount += a.kills;
            if (a.kit == Kit.BOUNTY) amount += a.stacks * 2;
            if (a.kit == Kit.ASSASSIN && victim.getRotationVector().dotProduct(at.getRotationVector()) > 0.4) amount *= 1.5f;
            if (a.kit == Kit.GLADIATOR && fighters.values().stream()
                    .filter(f -> f != a && f.e.squaredDistanceTo(at) < 256).count() <= 1) amount += 2;
            if (a.kit == Kit.AVENGER) amount += Math.min(a.stacks, 6);
            if (!(at instanceof PlayerEntity)) amount *= 0.7f + level * 0.25f;
        }
        if (v != null && v.kit == Kit.GUARD) amount *= 0.85f;
        if (v != null && v.kit == Kit.IMMORTAL && !v.revived && amount >= victim.getHealth()) {
            v.revived = true;
            victim.setHealth(6);
            fx(ParticleTypes.TOTEM_OF_UNDYING, victim.getPos(), 40, .5);
            sound(victim, ModContent.SKILL);
            return 0;
        }
        return amount;
    }

    public static void afterDamage(LivingEntity victim, DamageSource src, float amount) {
        if (!(src.getAttacker() instanceof LivingEntity at) || at == victim) return;
        Fighter v = fighters.get(victim.getUuid()), a = fighters.get(at.getUuid());
        if (a != null && a.kit == Kit.AVENGER) a.stacks = 0;
        if (a != null && a.kit == Kit.BREAKER)
            for (EquipmentSlot s : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET})
                victim.getEquippedStack(s).damage(4, victim, s);
        if (v != null && v.kit == Kit.AVENGER) {
            v.stacks++;
            if (v.reflectUntil > world.getServer().getTicks()) at.damage(world.getDamageSources().magic(), amount);
        }
    }

    public static void onDeath(LivingEntity e, DamageSource src) {
        Fighter dead = fighters.remove(e.getUuid());
        if (dead == null || !running) return;
        Fighter k = src.getAttacker() instanceof LivingEntity l ? fighters.get(l.getUuid()) : null;
        if (k != null) {
            k.kills++;
            if (k.kit == Kit.REAPER) { modify(k.e, EntityAttributes.GENERIC_MAX_HEALTH, "reaper", k.kills * 2); k.e.heal(2); }
            if (k.kit == Kit.PLUNDER) k.e.setHealth(k.e.getMaxHealth());
            if (k.kit == Kit.BOUNTY && e.getUuid().equals(k.mark)) { k.stacks++; k.mark = null; }
        }
        player.sendMessage(Text.literal((k == null ? "자기장/사고" : k.e.getName().getString()) + " → " + e.getName().getString()));
        if (e instanceof BotEntity) for (EquipmentSlot s : EquipmentSlot.values()) {
            ItemStack stack = e.getEquippedStack(s);
            if (!stack.isEmpty()) e.dropStack(stack.copy());
        }
    }

    public static void tick(MinecraftServer server) {
        long now = server.getTicks();
        for (Delayed d : new ArrayList<>(delayed)) if (d.at() <= now) { delayed.remove(d); d.run().run(); }
        if (player == null) return;
        ServerPlayerEntity current = server.getPlayerManager().getPlayer(player.getUuid());
        if (current == null) return;
        player = current;
        if (!running) {
            boolean done = map.step(500);
            bar.setPercent(map.progress());
            if (done) begin();
            return;
        }
        time++;
        fighters.values().removeIf(f -> f.e != player && (f.e.isRemoved()));
        if (fighters.size() <= 1) {
            sound(player, ModContent.WIN);
            title(player, "§e우승!", count + "명 중 1등");
            stop("우승했어요!");
            return;
        }
        if (time > 20 * 60) zone = Math.max(6, zone - 0.02 - map.radius / 20000.0);
        if (time % (20 * 90) == 0) { map.supplyDrop(); player.sendMessage(Text.literal("§b보급 상자가 떨어졌어요!")); }
        for (Fighter f : new ArrayList<>(fighters.values())) {
            LivingEntity e = f.e;
            if (time % 20 == 0) {
                if (Math.hypot(e.getX() - map.cx, e.getZ() - map.cz) > zone) e.damage(world.getDamageSources().outsideBorder(), 2);
                if (e.getY() < map.y - 20) e.damage(world.getDamageSources().outOfWorld(), 1000);
                if (f.kit == Kit.BOUNTY) {
                    Fighter m = f.mark == null ? null : fighters.get(f.mark);
                    if (m == null) {
                        LivingEntity n = nearestEnemy(e, 400);
                        if (n != null) f.mark = n.getUuid();
                    } else if (e == player) effect(m.e, StatusEffects.GLOWING, 30, 0);
                }
                if (f.kit == Kit.TRACKER && e == player)
                    for (Fighter o : fighters.values()) if (o != f && o.e.getHealth() < o.e.getMaxHealth()) fx(ParticleTypes.DAMAGE_INDICATOR, o.e.getPos(), 5, .2);
            }
            if (f.kit == Kit.GHOST && e.isSneaking()) effect(e, StatusEffects.INVISIBILITY, 5, 0);
        }
        if (player == null) return;
        for (Trap t : new ArrayList<>(traps)) for (Fighter f : new ArrayList<>(fighters.values())) {
            if (!f.e.getUuid().equals(t.owner()) && f.e.getBlockPos().isWithinDistance(t.pos(), 1.5)) {
                effect(f.e, StatusEffects.SLOWNESS, 60, 6);
                f.e.damage(world.getDamageSources().magic(), 4);
                fx(ParticleTypes.CRIT, f.e.getPos(), 30, .4);
                sound(f.e, ModContent.SKILL);
                traps.remove(t);
                break;
            }
        }
        if (player == null) return;
        if (time % 10 == 0) {
            for (int i = 0; i < 90; i++) {
                double ang = i * Math.PI / 45, x = map.cx + Math.cos(ang) * zone, z = map.cz + Math.sin(ang) * zone;
                if (player.squaredDistanceTo(x, player.getY(), z) < 900) world.spawnParticles(ParticleTypes.FLAME, x, player.getY() + 1, z, 3, 0, 1, 0, 0);
            }
            Fighter me = fighters.get(player.getUuid());
            if (me == null) return;
            bar.setName(Text.literal(map.name() + " | 생존 " + fighters.size() + "/" + count + " | 처치 " + me.kills
                + " | 자기장 " + (time < 1200 ? (1200 - time) / 20 + "초 뒤" : "반경 " + (int) zone)));
            bar.setPercent(fighters.size() / (float) count);
            long wait = Math.max(0, me.ready - now) / 20;
            player.sendMessage(Text.literal(me.kit.title + (me.kit.cooldown == 0 ? "" : wait > 0 ? " | R " + wait + "초" : " | R 준비")
                + " | 체력 " + (int) Math.ceil(player.getHealth() / 2) + "/" + (int) (player.getMaxHealth() / 2)), true);
        }
    }

    public static void stop(String message) {
        if (player == null) return;
        ServerPlayerEntity p = player;
        running = false;
        for (Fighter f : fighters.values()) if (f.e instanceof BotEntity) f.e.discard();
        modify(p, EntityAttributes.GENERIC_MAX_HEALTH, "reaper", 0);
        modify(p, EntityAttributes.PLAYER_ENTITY_INTERACTION_RANGE, "reach", 0);
        delayed.clear();
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(mobSpawning, p.server);
        map.force(false);
        bar.clearPlayers();
        forget();
        restore(p);
        p.sendMessage(Text.literal(message));
    }

    public static void forget() { player = null; running = false; fighters.clear(); traps.clear(); delayed.clear(); }

    public static void restore(ServerPlayerEntity p) {
        if (player != null) return;
        try {
            Path path = file(p.server);
            if (!Files.exists(path)) return;
            NbtCompound n = NbtIo.read(path);
            if (n == null || !n.getString("uuid").equals(p.getUuidAsString())) return;
            p.clearStatusEffects();
            p.getInventory().clear();
            p.getInventory().readNbt(n.getList("inv", 10));
            p.changeGameMode(GameMode.byId(n.getInt("mode")));
            p.teleport(p.server.getOverworld(), n.getDouble("x"), n.getDouble("y"), n.getDouble("z"), 0, 0);
            p.setHealth(p.getMaxHealth());
            p.setFireTicks(0);
            p.fallDistance = 0;
            Files.delete(path);
        } catch (Exception ex) {
            p.sendMessage(Text.literal("인벤토리 복구에 실패했어요. botroyale.nbt 파일을 지우지 마세요"));
        }
    }
}
