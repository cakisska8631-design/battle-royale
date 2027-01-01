package kr.br;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.entity.ChestBlockEntity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;

import java.util.*;

public class MapBuilder {
    private static final String[] NAMES = {"초원 마을", "사막 유적", "설원 기지", "화산섬"};
    private static final Block[] TOP = {Blocks.GRASS_BLOCK, Blocks.SANDSTONE, Blocks.SNOW_BLOCK, Blocks.BLACKSTONE};
    private static final Block[] WALL = {Blocks.OAK_PLANKS, Blocks.CUT_SANDSTONE, Blocks.SPRUCE_PLANKS, Blocks.POLISHED_BLACKSTONE_BRICKS};
    private static final Block[] POLE = {Blocks.OAK_LOG, Blocks.CHISELED_SANDSTONE, Blocks.PACKED_ICE, Blocks.BASALT};
    private static final Block[] CROWN = {Blocks.OAK_LEAVES, Blocks.SANDSTONE_SLAB, Blocks.BLUE_ICE, Blocks.MAGMA_BLOCK};

    final int cx, cz, radius, theme, y = 200;
    final List<BlockPos> chests = new ArrayList<>();
    final Set<BlockPos> unopened = new HashSet<>();
    private final ServerWorld world;
    private final Random r = new Random();
    private int index, features;

    MapBuilder(ServerWorld world, int cx, int cz, int radius, int theme) {
        this.world = world; this.cx = cx; this.cz = cz; this.radius = radius; this.theme = theme;
    }

    String name() { return NAMES[theme]; }
    float progress() { return Math.min(1f, index / (float) ((radius * 2 + 1) * (radius * 2 + 1))); }

    void force(boolean on) {
        for (int x = (cx - radius) >> 4; x <= (cx + radius) >> 4; x++)
            for (int z = (cz - radius) >> 4; z <= (cz + radius) >> 4; z++) world.setChunkForced(x, z, on);
    }

    private void set(int x, int yy, int z, BlockState s) { world.setBlockState(new BlockPos(x, yy, z), s, Block.NOTIFY_LISTENERS); }

    boolean step(int budget) {
        int size = radius * 2 + 1;
        while (budget-- > 0 && index < size * size) {
            int x = cx - radius + index % size, z = cz - radius + index / size;
            index++;
            for (int d = 0; d < 3; d++) set(x, y - d - 1, z, (d == 0 ? TOP[theme] : Blocks.STONE).getDefaultState());
            if (Math.abs(x - cx) == radius || Math.abs(z - cz) == radius)
                for (int h = 0; h < 12; h++) set(x, y + h, z, Blocks.BARRIER.getDefaultState());
        }
        if (index < size * size) return false;
        int total = radius * radius / 110;
        for (int i = 0; i < 3 && features < total; i++, features++) {
            int x = cx + r.nextInt(radius * 2 - 20) - radius + 7, z = cz + r.nextInt(radius * 2 - 20) - radius + 7;
            if (features % 3 == 0) house(x, z, features % 12 == 0);
            else if (features % 3 == 1) pole(x, z);
            else cover(x, z);
        }
        return features >= total;
    }

    private void house(int x, int z, boolean rare) {
        int w = 3 + r.nextInt(2);
        for (int dx = -w; dx <= w; dx++) for (int dz = -w; dz <= w; dz++) {
            set(x + dx, y - 1, z + dz, WALL[theme].getDefaultState());
            set(x + dx, y + 4, z + dz, WALL[theme].getDefaultState());
            boolean edge = Math.abs(dx) == w || Math.abs(dz) == w;
            for (int h = 0; h < 4; h++) {
                boolean door = Math.abs(dx) <= 1 && h < 3 || Math.abs(dz) <= 1 && h < 3;
                set(x + dx, y + h, z + dz, (edge && !door ? WALL[theme] : Blocks.AIR).getDefaultState());
            }
        }
        chest(new BlockPos(x + w - 1, y, z + w - 1), rare);
    }

    private void pole(int x, int z) {
        for (int h = 0; h < 5; h++) set(x, y + h, z, POLE[theme].getDefaultState());
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++)
            if (Math.abs(dx) + Math.abs(dz) < 4) set(x + dx, y + 5, z + dz, CROWN[theme].getDefaultState());
    }

    private void cover(int x, int z) {
        for (int d = -3; d <= 3; d++) {
            set(x + d, y, z, WALL[theme].getDefaultState());
            if (d % 2 == 0) set(x + d, y + 1, z, WALL[theme].getDefaultState());
        }
        if (theme == 3) for (int a = 0; a < 2; a++) for (int b = 3; b < 5; b++) set(x + a, y - 1, z + b, Blocks.LAVA.getDefaultState());
        if (r.nextInt(3) == 0) chest(new BlockPos(x, y, z + 2), false);
    }

    ItemStack loot(boolean rare) {
        Item[] common = {Items.STONE_SWORD, Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.CHAINMAIL_LEGGINGS,
            Items.CHAINMAIL_BOOTS, Items.BREAD, Items.COOKED_BEEF, Items.OAK_PLANKS,
            ModContent.ITEMS.get("bandage"), ModContent.ITEMS.get("energy_drink")};
        Item[] good = {Items.IRON_SWORD, Items.DIAMOND_SWORD, Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS,
            Items.IRON_BOOTS, Items.GOLDEN_APPLE, ModContent.ITEMS.get("smoke_bomb"), ModContent.ITEMS.get("jump_pad")};
        Item item = rare ? good[r.nextInt(good.length)] : common[r.nextInt(common.length)];
        ItemStack s = new ItemStack(item);
        if (s.getMaxCount() > 1) s.setCount(item == Items.OAK_PLANKS ? 16 : 1 + r.nextInt(3));
        return s;
    }

    private void chest(BlockPos pos, boolean rare) {
        world.setBlockState(pos, (rare ? Blocks.TRAPPED_CHEST : Blocks.CHEST).getDefaultState(), Block.NOTIFY_LISTENERS);
        if (world.getBlockEntity(pos) instanceof ChestBlockEntity c) {
            for (int i = 0; i < (rare ? 6 : 4); i++) c.setStack(r.nextInt(c.size()), loot(rare));
            chests.add(pos); unopened.add(pos);
        }
    }

    void supplyDrop() {
        BlockPos p = spawn();
        chest(p, true);
        world.spawnParticles(net.minecraft.particle.ParticleTypes.END_ROD, p.getX() + .5, p.getY() + 10, p.getZ() + .5, 200, .1, 6, .1, 0);
        world.playSound(null, p, ModContent.START, net.minecraft.sound.SoundCategory.BLOCKS, 4f, 1.3f);
    }

    BlockPos spawn() {
        BlockPos p = new BlockPos(cx, y + 6, cz);
        for (int t = 0; t < 40; t++) {
            p = new BlockPos(cx + r.nextInt(radius * 2 - 6) - radius + 3, y, cz + r.nextInt(radius * 2 - 6) - radius + 3);
            if (world.getBlockState(p).isAir() && world.getBlockState(p.up()).isAir() && world.getBlockState(p.down()).isOpaque()) break;
        }
        return p;
    }
}
