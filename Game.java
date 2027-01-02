package kr.br;

import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.ItemEntity;
import net.minecraft.entity.passive.WolfEntity;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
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
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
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
    record Trap(BlockPos pos, UUID owner, String type) {}
    record Danger(Vec3d pos, double radius, long until) {}
    static final List<Danger> dangers = new ArrayList<>();
    private static final Set<Long> forced = new HashSet<>();
    private static final Map<UUID, Integer> fuel = new HashMap<>();
    private static final Set<UUID> jumped = new HashSet<>();
    private static int spawned;
    private static BlockPos playerSpawn;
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

    public static void start(ServerPlayerEntity p, int total, int lv, int size) {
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
        int radius = new int[]{150, 250, 350}[size];
        if (total >= 150) radius = Math.max(radius, 250);
        map = new MapBuilder(world, 20000 + matchNo * 600, 20000, radius, rand.nextInt(8));
        spawned = 0; fuel.clear(); jumped.clear(); dangers.clear();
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
        playerSpawn = s;
        player.giveItemStack(new ItemStack(ModContent.ITEMS.get("tracking_compass")));
        Kit k = fighters.get(player.getUuid()).kit;
        title(player, "§6" + k.title, k.desc);
        sound(player, ModContent.START);
    }

    private static final String[] NICKS = {"민준", "서연", "도윤", "하늘", "지호", "수아", "예준", "지우", "Alex", "Leo",
        "Mina", "Kai", "태양", "바다", "구름", "초코", "감자", "두부", "Nova", "Finn"};

    private static void spawnBots(int amount) {
        for (int n = 0; n < amount && spawned < count - 1; n++) {
            BotEntity bot = ModContent.BOT.create(world);
            if (bot == null) return;
            BlockPos pos = map.spawn();
            for (int t = 0; t < 10 && pos.isWithinDistance(playerSpawn, 40); t++) pos = map.spawn();
            force(pos);
            bot.refreshPositionAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, rand.nextInt(360), 0);
            spawned++;
            Kit k = Kit.values()[rand.nextInt(Kit.values().length)];
            bot.setCustomName(Text.literal(NICKS[rand.nextInt(NICKS.length)] + spawned + " §7[" + k.title + "]"));
            bot.setCustomNameVisible(true);
            world.spawnEntity(bot);
            join(bot, k);
        }
    }

    private static void force(BlockPos p) {
        long key = ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4);
        if (forced.add(key)) world.setChunkForced(p.getX() >> 4, p.getZ() >> 4, true);
    }

    private static void refreshForced() {
        Set<Long> keep = new HashSet<>();
        for (Fighter f : fighters.values()) {
            BlockPos p = f.e.getBlockPos();
            force(p);
            keep.add(ChunkPos.toLong(p.getX() >> 4, p.getZ() >> 4));
        }
        for (Long key : new ArrayList<>(forced)) if (!keep.contains(key)) {
            world.setChunkForced(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key), false);
            forced.remove(key);
        }
    }

    private static void unforceAll() {
        for (Long key : forced) world.setChunkForced(ChunkPos.getPackedX(key), ChunkPos.getPackedZ(key), false);
        forced.clear();
    }

    public static double zone() { return zone; }

    private static void hurt(LivingEntity owner, LivingEntity victim, float amount) {
        victim.damage(source(owner), amount);
    }

    private static List<LivingEntity> near(LivingEntity self, Vec3d at, double r) {
        return world.getEntitiesByClass(LivingEntity.class, new Box(at, at).expand(r), o -> o != self && o.isAlive());
    }

    private static LivingEntity aimed(LivingEntity e, double range) {
        LivingEntity best = null; double bd = 0.94;
        for (LivingEntity o : near(e, e.getPos(), range)) {
            double dot = o.getEyePos().subtract(e.getEyePos()).normalize().dotProduct(e.getRotationVector());
            if (dot > bd && e.canSee(o)) { bd = dot; best = o; }
        }
        return best;
    }

    private static void bomb(LivingEntity e, Vec3d spot, int delay, double r, ParticleEffect particle, java.util.function.Consumer<LivingEntity> c) {
        dangers.add(new Danger(spot, r + 1, world.getServer().getTicks() + delay));
        fx(particle, spot, 10, .2);
        later(delay, () -> {
            fx(particle, spot, 80, r / 2);
            world.playSound(null, BlockPos.ofFloored(spot), ModContent.SKILL, SoundCategory.PLAYERS, 2f, 0.6f);
            near(e, spot, r).forEach(c);
        });
    }

    private static void line(Vec3d from, Vec3d to, ParticleEffect p) {
        for (int i = 1; i < 16; i++) fx(p, from.lerp(to, i / 16.0), 1, 0);
    }

    public static void weapon(ServerWorld w, LivingEntity e, String name) {
        world = w;
        Vec3d at = e.getPos(), look = e.getRotationVector();
        switch (name) {
            case "tracking_compass" -> {
                LivingEntity t = nearestEnemy(e, 1000);
                if (t != null && e instanceof PlayerEntity p) {
                    line(at, at.add(t.getPos().subtract(at).normalize().multiply(8)), ParticleTypes.END_ROD);
                    p.sendMessage(Text.literal("가장 가까운 적: " + (int) e.distanceTo(t) + "블록, X " + t.getBlockX() + " Z " + t.getBlockZ()));
                }
                return;
            }
            case "whip" -> {
                LivingEntity t = aimed(e, 7);
                if (t != null) {
                    hurt(e, t, 5);
                    t.setVelocity(at.subtract(t.getPos()).normalize().multiply(.9).add(0, .3, 0)); t.velocityModified = true;
                    line(at, t.getPos(), ParticleTypes.CRIT);
                }
            }
            case "boomerang" -> {
                for (int d = 2; d <= 12; d += 2) {
                    Vec3d p = at.add(look.multiply(d));
                    fx(ParticleTypes.SWEEP_ATTACK, p, 1, 0);
                    near(e, p, 1.2).forEach(o -> hurt(e, o, 5));
                }
            }
            case "flamethrower" -> {
                for (int d = 2; d <= 6; d += 2) {
                    Vec3d p = at.add(look.multiply(d));
                    fx(ParticleTypes.FLAME, p, 20, d / 6.0);
                    near(e, p, 1.5).forEach(o -> { o.setOnFireFor(4f); hurt(e, o, 2); });
                }
            }
            case "scatter_crossbow" -> { for (int i = -2; i <= 2; i++) shoot(e, i * 5f); }
            case "ice_bow" -> {
                LivingEntity t = aimed(e, 30);
                line(at, at.add(look.multiply(20)), ParticleTypes.SNOWFLAKE);
                if (t != null) { hurt(e, t, 5); effect(t, StatusEffects.SLOWNESS, 80, 2); }
            }
            case "blast_crossbow" -> {
                Vec3d spot = e.raycast(32, 0, false).getPos();
                line(at, spot, ParticleTypes.SMOKE);
                world.createExplosion(e, spot.x, spot.y + .3, spot.z, 2.5f, World.ExplosionSourceType.NONE);
            }
        }
        sound(e, ModContent.SKILL);
    }

    public static void gadget(ServerWorld w, LivingEntity e, String name) {
        world = w;
        Vec3d at = e.getPos(), look = e.getRotationVector();
        LivingEntity target = e instanceof BotEntity b && b.getTarget() != null ? b.getTarget() : aimed(e, 32);
        Vec3d aim = e instanceof BotEntity && target != null ? target.getPos() : e.raycast(24, 0, false).getPos();
        switch (name) {
            case "grenade" -> bomb(e, aim, 30, 4, ParticleTypes.EXPLOSION, o -> hurt(e, o, 10));
            case "medkit" -> e.heal(20);
            case "molotov" -> bomb(e, aim, 15, 3.5, ParticleTypes.FLAME, o -> { o.setOnFireFor(6f); hurt(e, o, 4); });
            case "escape_rod" -> { e.setVelocity(look.x * -1.5, .9, look.z * -1.5); e.velocityModified = true; effect(e, StatusEffects.SLOW_FALLING, 60, 0); }
            case "frost_bomb" -> bomb(e, aim, 20, 4, ParticleTypes.SNOWFLAKE, o -> effect(o, StatusEffects.SLOWNESS, 100, 3));
            case "wall_builder" -> wall(e, 3);
            case "xray_goggles" -> near(e, at, 48).forEach(o -> effect(o, StatusEffects.GLOWING, 160, 0));
            case "drone" -> { fx(ParticleTypes.END_ROD, at.add(0, 3, 0), 20, .5); for (int i = 0; i < 5; i++) later(i * 40, () -> near(e, e.getPos(), 40).forEach(o -> effect(o, StatusEffects.GLOWING, 40, 0))); }
            case "heal_totem" -> { for (int i = 0; i < 8; i++) later(i * 20, () -> { fx(ParticleTypes.HEART, at, 8, 2); if (e.isAlive() && e.getPos().distanceTo(at) < 5) e.heal(2); }); }
            case "heal_drone" -> { for (int i = 0; i < 6; i++) later(i * 40, () -> { if (e.isAlive()) { e.heal(2); fx(ParticleTypes.HEART, e.getPos().add(0, 1, 0), 3, .3); } }); }
            case "lightning_bomb" -> bomb(e, aim, 20, 4, ParticleTypes.ELECTRIC_SPARK, o -> hurt(e, o, 9));
            case "tp_dice", "exit_portal" -> { BlockPos p = map == null || !running ? e.getBlockPos() : map.spawn(); force(p); e.requestTeleport(p.getX() + .5, p.getY(), p.getZ() + .5); fx(ParticleTypes.PORTAL, at, 60, .5); }
            case "blackhole_grenade", "gravity_bomb" -> bomb(e, aim, 20, 7, ParticleTypes.PORTAL, o -> {
                o.setVelocity(aim.subtract(o.getPos()).multiply(.25).add(0, name.equals("gravity_bomb") ? .9 : .2, 0)); o.velocityModified = true; hurt(e, o, 4); });
            case "sleep_bomb" -> bomb(e, aim, 20, 4, ParticleTypes.CLOUD, o -> { effect(o, StatusEffects.SLOWNESS, 80, 6); effect(o, StatusEffects.WEAKNESS, 80, 2); effect(o, StatusEffects.BLINDNESS, 80, 0); });
            case "flash_bang" -> bomb(e, aim, 15, 6, ParticleTypes.FLASH, o -> { effect(o, StatusEffects.BLINDNESS, 80, 0); effect(o, StatusEffects.SLOWNESS, 60, 1); });
            case "sticky_bomb" -> {
                if (target == null) return;
                LivingEntity t = target;
                effect(t, StatusEffects.GLOWING, 40, 0);
                later(40, () -> { fx(ParticleTypes.EXPLOSION, t.getPos(), 5, 1); hurt(e, t, 11); });
            }
            case "swap_orb" -> {
                if (target == null) return;
                Vec3d other = target.getPos();
                target.requestTeleport(at.x, at.y, at.z);
                e.requestTeleport(other.x, other.y, other.z);
            }
            case "auto_turret" -> { for (int i = 1; i <= 15; i++) later(i * 20, () -> {
                fx(ParticleTypes.SMOKE, at, 3, .1);
                near(e, at, 14).stream().findFirst().ifPresent(o -> { line(at, o.getPos(), ParticleTypes.CRIT); hurt(e, o, 3); }); }); }
            case "mine", "trap_box", "ice_mine" -> traps.add(new Trap(e.getBlockPos(), e.getUuid(), name));
            case "strike_flare" -> { for (int i = 0; i < 5; i++) { Vec3d spot = aim.add(rand.nextInt(9) - 4, 0, rand.nextInt(9) - 4); later(i * 8, () -> bomb(e, spot, 30, 4, ParticleTypes.EXPLOSION, o -> hurt(e, o, 8))); } }
            case "speed_syringe" -> effect(e, StatusEffects.SPEED, 200, 2);
            case "reset_potion" -> { Fighter f = fighters.get(e.getUuid()); if (f != null) f.ready = 0; }
            case "decoy_doll" -> decoy(e);
            case "fortress" -> { for (int side = 0; side < 4; side++) wallAt(e.getBlockPos(), side, 2); }
            case "rescue_rope" -> { e.setVelocity(aim.subtract(at).normalize().multiply(1.8).add(0, .5, 0)); e.velocityModified = true; effect(e, StatusEffects.SLOW_FALLING, 60, 0); }
            case "summon_whistle" -> { for (int i = 0; i < 2; i++) wolf(e); }
            case "supply_ticket" -> { if (running) map.drop(e.getBlockPos().add(2, 0, 0)); }
            case "rage_potion" -> { effect(e, StatusEffects.STRENGTH, 200, 1); effect(e, StatusEffects.SPEED, 200, 0); }
        }
    }

    private static void wall(LivingEntity e, int height) {
        Direction d = e.getHorizontalFacing();
        wallAt(e.getBlockPos(), d.getHorizontal(), height);
    }

    static void wallAt(BlockPos from, int side, int height) {
        Direction d = Direction.fromHorizontal(side);
        for (int i = -1; i <= 1; i++) for (int y = 0; y < height; y++) {
            BlockPos p = from.offset(d, 2).offset(d.rotateYClockwise(), i).up(y);
            if (running && world.getBlockState(p).isAir()) world.setBlockState(p, Blocks.COBBLESTONE.getDefaultState());
        }
    }

    private static void wolf(LivingEntity e) {
        WolfEntity wolf = EntityType.WOLF.create(world);
        if (wolf == null) return;
        wolf.refreshPositionAndAngles(e.getX() + rand.nextInt(3) - 1, e.getY(), e.getZ() + rand.nextInt(3) - 1, 0, 0);
        world.spawnEntity(wolf);
        for (int i = 0; i < 20; i++) later(i * 20, () -> {
            LivingEntity t = nearestEnemy(e, 24);
            if (wolf.isAlive() && t != null) wolf.setTarget(t);
        });
        later(400, wolf::discard);
    }

    private static void decoy(LivingEntity e) {
        BotEntity decoy = ModContent.BOT.create(world);
        if (decoy == null) return;
        Vec3d look = e.getRotationVector();
        decoy.decoyLife = 160;
        decoy.owner = e.getUuid();
        decoy.setCustomName(e.getName());
        decoy.refreshPositionAndAngles(e.getX() + look.x * 2, e.getY(), e.getZ() + look.z * 2, e.getYaw(), 0);
        world.spawnEntity(decoy);
        effect(e, StatusEffects.INVISIBILITY, 60, 0);
    }

    private static void equipment(Fighter f) {
        LivingEntity e = f.e;
        boolean sneakAir = e.isSneaking() && !e.isOnGround();
        if (e.isOnGround()) { jumped.remove(e.getUuid()); fuel.put(e.getUuid(), Math.min(40, fuel.getOrDefault(e.getUuid(), 40) + 2)); }
        if (Gear.has(e, "double_jump_boots") && sneakAir && jumped.add(e.getUuid())) {
            Vec3d look = e.getRotationVector();
            e.setVelocity(look.x * .6, .8, look.z * .6); e.velocityModified = true; fx(ParticleTypes.CLOUD, e.getPos(), 15, .3);
        }
        if (Gear.has(e, "jetpack") && sneakAir && fuel.getOrDefault(e.getUuid(), 40) > 0) {
            Vec3d look = e.getRotationVector();
            e.setVelocity(look.x * .5, .45, look.z * .5); e.velocityModified = true; e.fallDistance = 0;
            fuel.put(e.getUuid(), fuel.getOrDefault(e.getUuid(), 40) - 5);
            fx(ParticleTypes.FLAME, e.getPos().add(0, -1, 0), 6, .1);
        }
        if (Gear.has(e, "glide_cape") && sneakAir) effect(e, StatusEffects.SLOW_FALLING, 10, 0);
        if (Gear.has(e, "cloak") && e.isSneaking()) effect(e, StatusEffects.INVISIBILITY, 10, 0);
        if (Gear.has(e, "dash_boots") && e.isSprinting()) effect(e, StatusEffects.SPEED, 10, 0);
        if (Gear.has(e, "gale_boots")) effect(e, StatusEffects.SPEED, 10, 1);
        if (Gear.has(e, "lava_boots")) {
            effect(e, StatusEffects.FIRE_RESISTANCE, 10, 0);
            if (e.isInLava()) { e.setVelocity(e.getVelocity().x, .3, e.getVelocity().z); e.velocityModified = true; }
        }
        if (Gear.has(e, "night_helmet")) effect(e, StatusEffects.NIGHT_VISION, 260, 0);
        if (Gear.has(e, "dive_helmet")) effect(e, StatusEffects.WATER_BREATHING, 10, 0);
        if (Gear.has(e, "hunter_cape") && e.isSneaking()) near(e, e.getPos(), 24).forEach(o -> effect(o, StatusEffects.GLOWING, 10, 0));
        if (Gear.has(e, "magnet_glove"))
            for (ItemEntity item : world.getEntitiesByClass(ItemEntity.class, e.getBoundingBox().expand(7), i -> true)) {
                item.setVelocity(e.getPos().subtract(item.getPos()).normalize().multiply(.35)); item.velocityModified = true;
            }
        modify(e, EntityAttributes.GENERIC_MAX_HEALTH, "giant", Gear.has(e, "giant_armor") ? 12 : 0);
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
        for (int i = 0; i < chest.size(); i++)
            if (!chest.getStack(i).isEmpty() && bot.take(chest.getStack(i))) chest.removeStack(i);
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
            case TRAPPER -> traps.add(new Trap(e.getBlockPos(), e.getUuid(), "snare"));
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
        if (v != null && src.isIn(DamageTypeTags.IS_EXPLOSION) && Gear.has(victim, "blast_armor")) amount *= 0.2f;
        if (v != null && src.isIn(DamageTypeTags.IS_PROJECTILE) && Gear.has(victim, "reflect_shield")) {
            if (src.getAttacker() instanceof LivingEntity shooter && shooter != victim) shooter.damage(world.getDamageSources().magic(), amount * 0.5f);
            return 0;
        }
        if (a != null && a != v) {
            if (a.e instanceof BotEntity && src.getSource() == a.e && !a.e.isOnGround() && a.e.getVelocity().y < 0) amount *= 1.3f;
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
        if (v != null && amount >= victim.getHealth() && consumeCharm(victim)) {
            victim.setHealth(victim.getMaxHealth() / 2);
            fx(ParticleTypes.TOTEM_OF_UNDYING, victim.getPos(), 40, .5);
            sound(victim, ModContent.SKILL);
            return 0;
        }
        return amount;
    }

    private static boolean consumeCharm(LivingEntity e) {
        Item charm = ModContent.ITEMS.get("revive_charm");
        if (e instanceof BotEntity b) return b.takeFromBag(charm);
        if (e instanceof PlayerEntity p)
            for (int i = 0; i < p.getInventory().size(); i++)
                if (p.getInventory().getStack(i).isOf(charm)) { p.getInventory().getStack(i).decrement(1); return true; }
        return false;
    }

    public static void afterDamage(LivingEntity victim, DamageSource src, float amount) {
        if (!(src.getAttacker() instanceof LivingEntity at) || at == victim) return;
        Fighter v = fighters.get(victim.getUuid()), a = fighters.get(at.getUuid());
        if (a != null && a.kit == Kit.AVENGER) a.stacks = 0;
        if (a != null && src.getSource() == at) {
            if (Gear.has(victim, "thorn_armor")) at.damage(world.getDamageSources().magic(), 2);
            if (Gear.has(victim, "counter_shield")) at.damage(world.getDamageSources().magic(), amount * 0.25f);
        }
        if (a != null && Gear.has(at, "vamp_ring")) at.heal(amount * 0.15f);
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
            boolean done = map.step();
            bar.setPercent(map.progress());
            bar.setName(Text.literal(map.name() + " 맵 생성 중... " + (int) (map.progress() * 100) + "%"));
            if (done) {
                try { begin(); } catch (Exception ex) {
                    ex.printStackTrace();
                    stop("시작 오류: " + ex);
                }
            }
            return;
        }
        time++;
        if (spawned < count - 1) spawnBots(4);
        dangers.removeIf(d -> d.until() < now);
        if (time % 40 == 0) refreshForced();
        fighters.values().removeIf(f -> f.e != player && (f.e.isRemoved()));
        if (spawned >= count - 1 && fighters.size() <= 1) {
            sound(player, ModContent.WIN);
            title(player, "§e우승!", count + "명 중 1등");
            stop("우승했어요!");
            return;
        }
        if (time > 20 * 120) zone = Math.max(6, zone - map.radius * 1.42 / 9600);
        if (time % (20 * 60) == 0) { map.supplyDrop(); player.sendMessage(Text.literal("§b보급 상자가 떨어졌어요!")); }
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
            if (time % 4 == 0) equipment(f);
            if (f.kit == Kit.GHOST && e.isSneaking()) effect(e, StatusEffects.INVISIBILITY, 5, 0);
        }
        if (player == null) return;
        for (Trap t : new ArrayList<>(traps)) for (Fighter f : new ArrayList<>(fighters.values())) {
            if (!f.e.getUuid().equals(t.owner()) && f.e.getBlockPos().isWithinDistance(t.pos(), 1.5)) {
                effect(f.e, StatusEffects.SLOWNESS, t.type().equals("ice_mine") ? 120 : 60, t.type().equals("trap_box") ? 6 : 3);
                f.e.damage(world.getDamageSources().magic(), t.type().equals("mine") ? 14 : 4);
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
                + " | 자기장 " + (time < 2400 ? (2400 - time) / 20 + "초 뒤" : "반경 " + (int) zone)));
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
        modify(p, EntityAttributes.GENERIC_MAX_HEALTH, "giant", 0);
        unforceAll();
        dangers.clear();
        delayed.clear();
        world.getGameRules().get(GameRules.DO_MOB_SPAWNING).set(mobSpawning, p.server);
        bar.clearPlayers();
        forget();
        restore(p);
        p.sendMessage(Text.literal(message));
    }

    public static void forget() { spawned = 0; player = null; running = false; fighters.clear(); traps.clear(); delayed.clear(); }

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
