package kr.br;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.component.type.PotionContentsComponent;
import net.minecraft.enchantment.Enchantment;
import net.minecraft.enchantment.Enchantments;
import net.minecraft.item.*;
import net.minecraft.potion.Potions;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.*;

public class MapBuilder {
    private static final String[] NAMES = {"초원 마을", "사막 유적", "설원 기지", "화산섬", "정글 사원", "항구 도시", "버섯 숲", "중세 성"};
    private static final Block[] TOP = {Blocks.GRASS_BLOCK, Blocks.SANDSTONE, Blocks.SNOW_BLOCK, Blocks.BLACKSTONE,
        Blocks.MOSS_BLOCK, Blocks.STONE_BRICKS, Blocks.MYCELIUM, Blocks.GRASS_BLOCK};
    private static final Block[] WALL = {Blocks.OAK_PLANKS, Blocks.CUT_SANDSTONE, Blocks.SPRUCE_PLANKS, Blocks.POLISHED_BLACKSTONE_BRICKS,
        Blocks.MOSSY_COBBLESTONE, Blocks.BRICKS, Blocks.MUSHROOM_STEM, Blocks.COBBLESTONE};
    private static final Block[] POLE = {Blocks.OAK_LOG, Blocks.CHISELED_SANDSTONE, Blocks.PACKED_ICE, Blocks.BASALT,
        Blocks.JUNGLE_LOG, Blocks.DARK_OAK_LOG, Blocks.MUSHROOM_STEM, Blocks.STONE_BRICKS};
    private static final Block[] CROWN = {Blocks.OAK_LEAVES, Blocks.SMOOTH_SANDSTONE, Blocks.BLUE_ICE, Blocks.MAGMA_BLOCK,
        Blocks.JUNGLE_LEAVES, Blocks.DARK_PRISMARINE, Blocks.RED_MUSHROOM_BLOCK, Blocks.MOSSY_STONE_BRICKS};

    final int cx, cz, radius, theme, y = 200;
    final List<BlockPos> chests = new ArrayList<>();
    final Set<BlockPos> unopened = new HashSet<>();
    private final ServerWorld world;
    private final Random r = new Random();
    private final int side;
    private int index;

    MapBuilder(ServerWorld world, int cx, int cz, int radius, int theme) {
        this.world = world; this.cx = cx; this.cz = cz; this.radius = radius; this.theme = theme;
        this.side = radius * 2 / 16;
    }

    String name() { return NAMES[theme]; }
    float progress() { return index / (float) (side * side); }

    private void set(int x, int yy, int z, BlockState s) { world.setBlockState(new BlockPos(x, yy, z), s, Block.NOTIFY_LISTENERS); }

    boolean step() {
        long end = System.currentTimeMillis() + 35;
        while (index < side * side && System.currentTimeMillis() < end) {
            chunk(index % side, index / side);
            index++;
        }
        return index >= side * side;
    }

    private void chunk(int i, int j) {
        int x0 = cx - side * 8 + i * 16, z0 = cz - side * 8 + j * 16;
        for (int dx = 0; dx < 16; dx++) for (int dz = 0; dz < 16; dz++) {
            for (int d = 0; d < 2; d++) set(x0 + dx, y - d - 1, z0 + dz, (d == 0 ? TOP[theme] : Blocks.STONE).getDefaultState());
            if (i == 0 && dx == 0 || i == side - 1 && dx == 15 || j == 0 && dz == 0 || j == side - 1 && dz == 15)
                for (int h = 0; h < 14; h++) set(x0 + dx, y + h, z0 + dz, Blocks.BARRIER.getDefaultState());
        }
        int x = x0 + 8, z = z0 + 8, kind = r.nextInt(12);
        if (i % 6 == 3 && j % 6 == 3) tower(x, z);
        else if (kind < 4) house(x, z, r.nextInt(6) == 0);
        else if (kind < 7) pole(x, z);
        else if (kind < 9) cover(x, z);
        else if (kind == 9) cave(x, z);
    }

    private void house(int x, int z, boolean rare) {
        int w = 3 + r.nextInt(3);
        for (int dx = -w; dx <= w; dx++) for (int dz = -w; dz <= w; dz++) {
            set(x + dx, y - 1, z + dz, WALL[theme].getDefaultState());
            set(x + dx, y + 4, z + dz, WALL[theme].getDefaultState());
            boolean edge = Math.abs(dx) == w || Math.abs(dz) == w;
            for (int h = 0; h < 4; h++) {
                boolean door = (Math.abs(dx) <= 1 || Math.abs(dz) <= 1) && h < 3;
                set(x + dx, y + h, z + dz, (edge && !door ? WALL[theme] : Blocks.AIR).getDefaultState());
            }
        }
        chest(new BlockPos(x + w - 1, y, z + w - 1), rare);
        if (r.nextBoolean()) chest(new BlockPos(x - w + 1, y, z - w + 1), false);
    }

    private void tower(int x, int z) {
        for (int h = 0; h < 12; h++) for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3;
            boolean door = dx == 0 && h < 3 && h >= 0;
            if (edge && !door) set(x + dx, y + h, z + dz, WALL[theme].getDefaultState());
            else if (h == 6) set(x + dx, y + h, z + dz, (dx == 2 && dz == 2 ? Blocks.AIR : WALL[theme]).getDefaultState());
        }
        for (int h = 0; h < 8; h++) set(x + 2, y + h, z + 2, Blocks.SCAFFOLDING.getDefaultState());
        chest(new BlockPos(x - 2, y + 7, z - 2), true);
        chest(new BlockPos(x - 2, y, z - 2), true);
    }

    private void cave(int x, int z) {
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) {
            int h = 5 - (Math.abs(dx) + Math.abs(dz)) / 2;
            for (int yy = 0; yy < h; yy++)
                if (!(Math.abs(dx) <= 1 && yy < 3)) set(x + dx, y + yy, z + dz, Blocks.STONE.getDefaultState());
        }
        chest(new BlockPos(x, y, z), true);
    }

    private void pole(int x, int z) {
        int height = 4 + r.nextInt(4);
        for (int h = 0; h < height; h++) set(x, y + h, z, POLE[theme].getDefaultState());
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
            if (Math.abs(dx) + Math.abs(dz) < 4) set(x + dx, y + height, z + dz, CROWN[theme].getDefaultState());
    }

    private void cover(int x, int z) {
        for (int d = -3; d <= 3; d++) {
            set(x + d, y, z, WALL[theme].getDefaultState());
            if (d % 2 == 0) set(x + d, y + 1, z, WALL[theme].getDefaultState());
        }
        if (theme == 3) for (int a = 0; a < 2; a++) for (int b = 3; b < 5; b++) set(x + a, y - 1, z + b, Blocks.LAVA.getDefaultState());
        if (theme == 5) for (int a = -4; a < 5; a++) for (int b = 3; b < 6; b++) set(x + a, y - 1, z + b, Blocks.WATER.getDefaultState());
        chest(new BlockPos(x, y, z - 2), false);
    }

    private Item mod(String n) { return ModContent.ITEMS.get(n); }

    private Item pick(Item... a) { return a[r.nextInt(a.length)]; }

    private void enchant(ItemStack s, RegistryKey<Enchantment> key, int level) {
        world.getRegistryManager().get(RegistryKeys.ENCHANTMENT).getEntry(key).ifPresent(e -> s.addEnchantment(e, level));
    }

    ItemStack loot(boolean rare) {
        int cat = r.nextInt(9);
        Item item = switch (cat) {
            case 0 -> rare ? pick(Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.NETHERITE_SWORD, Items.DIAMOND_AXE, Items.NETHERITE_AXE, Items.TRIDENT, Items.MACE)
                : pick(Items.WOODEN_SWORD, Items.STONE_SWORD, Items.GOLDEN_SWORD, Items.IRON_SWORD, Items.WOODEN_AXE, Items.STONE_AXE, Items.IRON_AXE, Items.GOLDEN_AXE, Items.BOW, Items.CROSSBOW);
            case 1 -> rare ? pick(Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.ELYTRA, Items.SHIELD)
                : pick(Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS, Items.GOLDEN_HELMET, Items.GOLDEN_CHESTPLATE, Items.CHAINMAIL_CHESTPLATE, Items.CHAINMAIL_LEGGINGS, Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS, Items.SHIELD);
            case 2 -> pick(Items.BREAD, Items.COOKED_BEEF, Items.COOKED_PORKCHOP, Items.COOKED_CHICKEN, Items.GOLDEN_CARROT, Items.APPLE,
                rare ? Items.GOLDEN_APPLE : Items.BAKED_POTATO, rare && r.nextInt(8) == 0 ? Items.ENCHANTED_GOLDEN_APPLE : Items.PUMPKIN_PIE);
            case 3 -> pick(Items.ARROW, Items.ARROW, Items.TIPPED_ARROW, Items.POTION, Items.SPLASH_POTION);
            case 4 -> pick(Items.IRON_PICKAXE, Items.OAK_PLANKS, Items.COBBLESTONE, Items.WATER_BUCKET, Items.LAVA_BUCKET, Items.TNT,
                Items.FLINT_AND_STEEL, Items.COBWEB, Items.SNOWBALL, Items.FISHING_ROD, Items.ENDER_PEARL, rare && r.nextInt(5) == 0 ? Items.TOTEM_OF_UNDYING : Items.ARROW);
            case 5 -> mod(r.nextInt(4) == 0 ? "bandage" : Gear.GADGETS[r.nextInt(Gear.GADGETS.length)]);
            case 6 -> mod(pick4());
            case 7 -> rare ? mod(Gear.WEAPONS[r.nextInt(Gear.WEAPONS.length)]) : mod("bandage");
            default -> rare ? mod(r.nextInt(8) == 0 ? "revive_charm" : Gear.EQUIPMENT.get(r.nextInt(Gear.EQUIPMENT.size()))) : Items.ARROW;
        };
        ItemStack s = new ItemStack(item);
        if (item == Items.POTION || item == Items.SPLASH_POTION)
            s = PotionContentsComponent.createStack(item, r.nextBoolean() ? Potions.HEALING : r.nextBoolean() ? Potions.REGENERATION : item == Items.SPLASH_POTION ? Potions.HARMING : Potions.SWIFTNESS);
        if (item == Items.TIPPED_ARROW)
            s = PotionContentsComponent.createStack(item, r.nextBoolean() ? Potions.POISON : r.nextBoolean() ? Potions.SLOWNESS : Potions.HEALING);
        if (item == Items.ARROW || item == Items.TIPPED_ARROW) s.setCount(8 + r.nextInt(9));
        else if (item == Items.OAK_PLANKS || item == Items.COBBLESTONE || item == Items.SNOWBALL) s.setCount(16);
        else if (s.getMaxCount() > 1) s.setCount(1 + r.nextInt(3));
        if (rare && r.nextBoolean()) {
            if (item instanceof SwordItem) enchant(s, Enchantments.SHARPNESS, 1 + r.nextInt(3));
            if (item instanceof ArmorItem) enchant(s, Enchantments.PROTECTION, 1 + r.nextInt(3));
            if (item == Items.BOW) enchant(s, Enchantments.POWER, 1 + r.nextInt(3));
        }
        return s;
    }

    private String pick4() {
        String[] a = {"energy_drink", "smoke_bomb", "jump_pad", "medkit", "grenade"};
        return a[r.nextInt(a.length)];
    }

    private void chest(BlockPos pos, boolean rare) {
        world.setBlockState(pos, (rare ? Blocks.TRAPPED_CHEST : Blocks.CHEST).getDefaultState(), Block.NOTIFY_LISTENERS);
        if (world.getBlockEntity(pos) instanceof ChestBlockEntity c) {
            List<Integer> slots = new ArrayList<>();
            for (int i = 0; i < c.size(); i++) slots.add(i);
            Collections.shuffle(slots, r);
            int n = rare ? 18 + r.nextInt(5) : 12 + r.nextInt(5);
            for (int i = 0; i < n; i++) c.setStack(slots.get(i), loot(rare));
            chests.add(pos); unopened.add(pos);
        }
    }

    void drop(BlockPos p) {
        chest(p, true);
        world.spawnParticles(net.minecraft.particle.ParticleTypes.END_ROD, p.getX() + .5, p.getY() + 10, p.getZ() + .5, 200, .1, 6, .1, 0);
        world.playSound(null, p, ModContent.START, net.minecraft.sound.SoundCategory.BLOCKS, 4f, 1.3f);
    }

    void supplyDrop() { drop(spawn()); }

    BlockPos spawn() {
        BlockPos p = new BlockPos(cx, y + 14, cz);
        int range = side * 16 - 8;
        for (int t = 0; t < 30; t++) {
            p = new BlockPos(cx - range / 2 + r.nextInt(range), y, cz - range / 2 + r.nextInt(range));
            if (world.getBlockState(p).isAir() && world.getBlockState(p.up()).isAir() && world.getBlockState(p.down()).isOpaque()) break;
        }
        return p;
    }
}
