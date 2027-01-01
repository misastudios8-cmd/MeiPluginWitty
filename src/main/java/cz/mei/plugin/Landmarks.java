package cz.mei.plugin;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.generator.LimitedRegion;
import java.util.*;

/** Vzacna pojmenovana mista. Kazda bunka 1000x1000 ma nejvys jedno. */
final class Landmarks {
    static final int CELL = 1000, RADIUS = 120, Y = -492;

    enum Type {
        CITADEL(Material.BOOKSHELF), RESPITE(Material.SOUL_LANTERN), FOREST(Material.SPRUCE_SAPLING),
        TOMB(Material.SKELETON_SKULL), VOID(Material.BLACK_CONCRETE), ASHPIT(Material.MAGMA_BLOCK),
        RUIN(Material.CRACKED_DEEPSLATE_BRICKS), QUARRY(Material.IRON_PICKAXE),
        SHRINE(Material.GOLD_BLOCK), SKULL(Material.BONE_BLOCK),
        HANDS(Material.BLACK_CONCRETE), CAGES(Material.IRON_BARS),
        CHODBY(Material.REINFORCED_DEEPSLATE);
        final Material icon;
        Type(Material icon) { this.icon = icon; }
    }

    record Site(Type type, int x, int z) {}

    /** Nekonecne chodby jsou jen na 100000 100000 (stavi je Halls). */
    static final Site HALLS_SITE = new Site(Type.CHODBY, 100000, 100000);

    static Site cell(long seed, int i, int j) {
        if ((i == 99 || i == 100) && (j == 99 || j == 100)) return HALLS_SITE;
        Random r = new Random(seed ^ (i * 341873128712L + j * 132897987541L));
        r.nextInt();
        int roll = r.nextInt(16);
        if (roll >= Type.values().length - 1) return null;
        return new Site(Type.values()[roll], i * CELL + 250 + r.nextInt(500), j * CELL + 250 + r.nextInt(500));
    }

    static Site at(long seed, int x, int z) {
        Site s = cell(seed, Math.floorDiv(x, CELL), Math.floorDiv(z, CELL));
        if (s == null || Math.hypot(x - s.x, z - s.z) > RADIUS) return null;
        return s;
    }

    static Site nearest(long seed, Type type, int x, int z) {
        if (type == Type.CHODBY) return HALLS_SITE;
        Site best = null;
        double bestDist = Double.MAX_VALUE;
        int ci = Math.floorDiv(x, CELL), cj = Math.floorDiv(z, CELL);
        for (int i = ci - 25; i <= ci + 25; i++) {
            for (int j = cj - 25; j <= cj + 25; j++) {
                Site s = cell(seed, i, j);
                if (s == null || s.type != type) continue;
                double d = Math.hypot(x - s.x, z - s.z);
                if (d < bestDist) { best = s; bestDist = d; }
            }
        }
        return best;
    }

    static Material ground(Type t, int x, int z) {
        int n = Math.floorMod(x * 31 + z * 17 + x * z, 11);
        return switch (t) {
            case CITADEL -> n < 3 ? Material.POLISHED_DEEPSLATE : Material.DEEPSLATE_TILES;
            case RESPITE -> n < 3 ? Material.GRAVEL : Material.COBBLED_DEEPSLATE;
            case FOREST -> n == 0 ? Material.POWDER_SNOW : Material.SNOW_BLOCK;
            case TOMB -> n < 4 ? Material.SOUL_SOIL : Material.TUFF;
            case VOID -> n < 2 ? Material.OBSIDIAN : Material.BLACK_CONCRETE;
            case ASHPIT -> n == 0 ? Material.MAGMA_BLOCK : n < 6 ? Material.GRAY_CONCRETE_POWDER : Material.BASALT;
            case RUIN -> n < 4 ? Material.MOSSY_COBBLESTONE : Material.TUFF;
            case QUARRY -> n < 3 ? Material.ANDESITE : Material.STONE;
            case SHRINE -> n < 3 ? Material.DEEPSLATE_TILES : Material.TUFF;
            case SKULL -> n < 3 ? Material.TUFF : Material.COBBLED_DEEPSLATE;
            case HANDS -> Material.BLACK_CONCRETE;
            case CAGES -> n < 3 ? Material.GRAVEL : Material.DEEPSLATE;
            case CHODBY -> n < 3 ? Material.TUFF : Material.DEEPSLATE;
        };
    }

    /** Zapisuje jen do aktualniho chunku, takze stavby muzou byt libovolne velke. */
    static final class Brush {
        final LimitedRegion g;
        final int cx, cz, ox, oz;
        final Random r;
        Brush(LimitedRegion g, int cx, int cz, Site s) {
            this.g = g; this.cx = cx; this.cz = cz; this.ox = s.x(); this.oz = s.z();
            this.r = new Random(s.x() * 31L + s.z());
        }
        boolean mine(int x, int y, int z) { return (x >> 4) == cx && (z >> 4) == cz && g.isInRegion(x, y, z); }
        void set(int dx, int dy, int dz, Material m) {
            int x = ox + dx, y = Y + dy, z = oz + dz;
            if (mine(x, y, z)) g.setType(x, y, z, m);
        }
        void data(int dx, int dy, int dz, String data) {
            int x = ox + dx, y = Y + dy, z = oz + dz;
            if (mine(x, y, z)) g.setBlockData(x, y, z, Bukkit.createBlockData(data));
        }
        void box(int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
            int minX = Math.max(x1, cx * 16 - ox), maxX = Math.min(x2, cx * 16 + 15 - ox);
            int minZ = Math.max(z1, cz * 16 - oz), maxZ = Math.min(z2, cz * 16 + 15 - oz);
            for (int x = minX; x <= maxX; x++)
                for (int y = y1; y <= y2; y++)
                    for (int z = minZ; z <= maxZ; z++) set(x, y, z, m);
        }
        /** Duta budova s dvermi na jih. */
        void house(int x1, int z1, int x2, int z2, int h, Material wall, Material roof) {
            box(x1, 1, z1, x2, h, z2, wall);
            box(x1 + 1, 1, z1 + 1, x2 - 1, h - 1, z2 - 1, Material.AIR);
            box(x1, h + 1, z1, x2, h + 1, z2, roof);
            int mid = (x1 + x2) / 2;
            box(mid - 1, 1, z2, mid + 1, 3, z2, Material.AIR);
            set(mid, h - 1, (z1 + z2) / 2, Material.SOUL_LANTERN);
        }
    }

    static void build(Brush b, Type type) {
        switch (type) {
            case RESPITE -> respite(b);
            case CITADEL -> citadel(b);
            case FOREST -> forest(b);
            case TOMB -> tomb(b);
            case VOID -> voidPit(b);
            case ASHPIT -> ashpit(b);
            case RUIN -> ruin(b);
            case QUARRY -> quarry(b);
            case SHRINE -> shrine(b);
            case SKULL -> skull(b);
            case HANDS -> hands(b);
            case CAGES -> cages(b);
            case CHODBY -> {}
        }
    }

    private static void shrine(Brush b) {
        b.box(-9, 1, -9, 9, 1, 9, Material.TUFF_BRICKS);
        b.box(-7, 2, -7, 7, 2, 7, Material.EMERALD_BLOCK);
        b.box(-6, 2, -6, 6, 2, 6, Material.TUFF_BRICKS);
        b.box(-3, 2, -3, 3, 2, 3, Material.AIR);
        b.box(-2, 1, -2, 2, 1, 2, Material.OCHRE_FROGLIGHT);
        b.set(0, 2, 0, Material.GOLD_BLOCK);
        for (int x : new int[]{-12, 12}) {
            for (int z : new int[]{-12, 12}) {
                b.box(x, 1, z, x, 6, z, Material.POLISHED_DEEPSLATE);
                b.set(x, 7, z, Material.SEA_LANTERN);
            }
        }
    }

    private static void skull(Brush b) {
        for (int x = -18; x <= 18; x++) {
            for (int y = -18; y <= 18; y++) {
                for (int z = -18; z <= 18; z++) {
                    double d = Math.sqrt(x * x + y * y + z * z);
                    if (d <= 18 && d > 16) b.set(x, y + 28, z, Material.TUFF);
                }
            }
        }
        for (int x : new int[]{-7, 7}) { // oci
            b.box(x - 3, 27, 12, x + 3, 32, 18, Material.AIR);
            b.box(x - 1, 28, 14, x + 1, 30, 14, Material.SEA_LANTERN);
        }
        for (int x = -10; x <= 10; x += 4) b.box(x, 1, 10, x + 2, 12, 13, Material.BONE_BLOCK); // zuby
    }

    private static void hands(Brush b) {
        for (int k = 0; k < 24; k++) {
            int x = b.r.nextInt(150) - 75, z = b.r.nextInt(150) - 75, h = 10 + b.r.nextInt(22);
            Material m = b.r.nextBoolean() ? Material.BLACK_CONCRETE : Material.BLACKSTONE;
            b.box(x - 2, 1, z - 1, x + 2, h, z + 1, m);       // paze
            b.box(x - 5, h + 1, z - 1, x + 5, h + 7, z + 1, m); // dlan
            for (int f = -5; f <= 4; f += 3) b.box(x + f, h + 8, z, x + f + 1, h + 14 + b.r.nextInt(5), z, m);
            b.box(x + 6, h + 3, z, x + 9, h + 4, z, m);       // palec
        }
    }

    private static void cages(Brush b) {
        for (int x : new int[]{-24, 0, 24}) {
            for (int z : new int[]{-12, 12}) {
                b.box(x - 3, 14, z - 3, x + 3, 19, z + 3, Material.IRON_BARS);
                b.box(x - 2, 15, z - 2, x + 2, 18, z + 2, Material.AIR);
                b.box(x - 3, 14, z - 3, x + 3, 14, z + 3, Material.DEEPSLATE_TILES);
                b.box(x, 20, z, x, 39, z, Material.IRON_BARS);
            }
        }
        for (int z : new int[]{-12, 12}) b.box(-32, 40, z, 32, 41, z, Material.DARK_OAK_LOG);
        for (int x : new int[]{-32, 32}) for (int z : new int[]{-12, 12}) b.box(x, 1, z, x + 1, 39, z + 1, Material.DARK_OAK_LOG);
    }

    private static void respite(Brush b) {
        // trunni sin
        b.house(-9, -32, 9, 10, 11, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_TILES);
        b.box(-1, 0, -24, 1, 0, 9, Material.RED_NETHER_BRICKS);
        b.box(-3, 1, -31, 3, 1, -25, Material.POLISHED_BLACKSTONE);
        b.box(-1, 2, -29, 1, 6, -29, Material.GILDED_BLACKSTONE);
        for (int z = -28; z <= 6; z += 6) {
            for (int x : new int[]{-7, 7}) {
                b.box(x, 1, z, x, 9, z, Material.POLISHED_BLACKSTONE_BRICKS);
                b.set(x, 4, z + 1, Material.SOUL_LANTERN);
            }
        }
        for (int z = -4; z <= 4; z += 4) {
            b.set(-8, 1, z, Material.CHEST);
            b.set(8, 1, z, Material.CHEST);
        }
        // domy mesta
        for (int x : new int[]{-38, -24, 17, 31}) {
            for (int z : new int[]{-30, -6, 20}) {
                b.house(x, z, x + 7, z + 7, 5, Material.DARK_OAK_PLANKS, Material.DEEPSLATE_TILES);
                b.set(x + 1, 1, z + 1, Material.CHEST);
            }
        }
    }

    private static void citadel(Brush b) {
        b.house(-20, -20, 20, 14, 14, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_TILES);
        for (int x = -16; x <= 16; x += 8) {
            if (x != 0) b.box(x, 1, -17, x, 5, 8, Material.BOOKSHELF);
        }
        for (int x : new int[]{-21, 21}) {
            for (int z : new int[]{-21, 15}) {
                b.box(x - 2, 1, z - 2, x + 2, 28, z + 2, Material.POLISHED_BLACKSTONE_BRICKS);
                b.box(x - 1, 29, z - 1, x + 1, 31, z + 1, Material.CRYING_OBSIDIAN);
                b.set(x, 32, z, Material.SOUL_LANTERN);
            }
        }
        b.set(0, 1, -16, Material.LECTERN);
        b.set(0, 1, -12, Material.ANVIL);
        for (int x = -4; x <= 4; x += 4) b.set(x, 1, -18, Material.CHEST);
    }

    private static void forest(Brush b) {
        for (int x = -100; x <= 100; x++) { // zasnezene kopce
            for (int z = -100; z <= 100; z++) {
                double fade = Math.max(0, Math.min(1, (100 - Math.hypot(x, z)) / 30));
                int h = (int) (fade * 8 * Math.max(0, Math.sin(x / 19.0) + Math.cos(z / 23.0)));
                if (Math.abs(x) < 6 && z > 55) h = 0;
                if (h > 0) b.box(x, 1, z, x, h, z, Material.SNOW_BLOCK);
            }
        }
        for (int k = 0; k < 90; k++) { // obri stromy
            int x = b.r.nextInt(180) - 90, z = b.r.nextInt(180) - 90, h = 28 + b.r.nextInt(20);
            if (Math.abs(x) < 9 && z > 50) continue;
            b.box(x, 1, z, x + 1, h, z + 1, Material.SPRUCE_LOG);
            for (int y = 12; y <= h + 3; y += 3) {
                int w = Math.max(1, (h + 5 - y) / 5 + 1);
                for (int dx = -w; dx <= w + 1; dx++) {
                    for (int dz = -w; dz <= w + 1; dz++) {
                        boolean trunk = (dx == 0 || dx == 1) && (dz == 0 || dz == 1) && y <= h;
                        if (trunk || Math.abs(dx) + Math.abs(dz) > w + 2) continue;
                        b.data(x + dx, y, z + dz, "minecraft:spruce_leaves[persistent=true]");
                        b.set(x + dx, y + 1, z + dz, Material.SNOW_BLOCK);
                    }
                }
            }
        }
    }

    private static void tomb(Brush b) {
        b.house(-18, -40, 18, 12, 12, Material.POLISHED_BLACKSTONE_BRICKS, Material.BLACKSTONE);
        for (int x = -14; x <= 14; x += 4) {
            if (Math.abs(x) < 3) continue;
            for (int z = -34; z <= 2; z += 6) {
                b.box(x, 1, z, x, 1, z + 1, Material.SOUL_SOIL);
                b.set(x, 1, z - 1, Material.CHISELED_DEEPSLATE);
                b.set(x, 2, z - 1, Material.SKELETON_SKULL);
            }
        }
        for (int i = 0; i < 6; i++) b.box(-4, 1, -33 - i, 4, 1 + i, -33 - i, Material.DEEPSLATE_TILES);
        b.set(0, 7, -38, Material.CHEST);
    }

    private static void voidPit(Brush b) {
        for (int x = -30; x <= 30; x++) {
            for (int z = -30; z <= 30; z++) {
                double d = Math.hypot(x, z);
                if (d < 30) b.box(x, -18, z, x, 0, z, Material.AIR);
                if (d < 30) b.set(x, -19, z, Material.BLACK_CONCRETE);
                else if (d < 32) b.set(x, 1, z, Material.CRYING_OBSIDIAN);
            }
        }
        for (int y = -18; y <= 0; y++) b.data(0, y, 29, "minecraft:ladder[facing=north]");
        b.box(0, -18, 30, 0, 0, 30, Material.OBSIDIAN);
    }

    private static void ashpit(Brush b) {
        for (int x = -35; x <= 35; x++) {
            for (int z = -35; z <= 35; z++) {
                double d = Math.hypot(x, z);
                if (d >= 35) continue;
                int depth = (int) ((35 - d) / 5);
                b.box(x, -depth + 1, z, x, 0, z, Material.AIR);
                b.set(x, -depth, z, d < 12 ? Material.LAVA : Material.BASALT);
                b.set(x, -depth - 1, z, Material.BLACKSTONE);
            }
        }
    }

    private static void ruin(Brush b) {
        for (int x = -30; x <= 30; x += 10) {
            for (int z = -30; z <= 30; z += 10) {
                int h = b.r.nextInt(12);
                b.box(x, 1, z, x + 1, h, z + 1, Material.CRACKED_DEEPSLATE_BRICKS);
                if (b.r.nextInt(4) == 0) b.box(x, 1, z + 3, x + 7, 2, z + 3, Material.DEEPSLATE_BRICKS);
            }
        }
        b.set(0, 1, 0, Material.CHEST);
    }

    private static void quarry(Brush b) {
        for (int step = 0; step < 6; step++) {
            int w = 26 - step * 4;
            b.box(-w, -step * 2 - 1, -w, w, -step * 2, w, Material.AIR);
            b.box(-w, -step * 2 - 2, -w, w, -step * 2 - 2, w, Material.STONE);
        }
        for (int k = 0; k < 40; k++) b.set(b.r.nextInt(12) - 6, -12, b.r.nextInt(12) - 6, Material.ANCIENT_DEBRIS);
        for (int x : new int[]{-27, 27}) b.box(x, 1, -2, x, 8, -2, Material.DARK_OAK_LOG);
        b.box(-27, 9, -2, 27, 9, -2, Material.DARK_OAK_PLANKS);
        b.set(3, -11, 3, Material.CHEST);
    }
}
