package cz.mei.plugin;

import org.bukkit.Material;
import org.bukkit.generator.LimitedRegion;

/** Cesta od 100000 100000 na sever: hora s chodbami, biom s cestou, dalsi hora... */
final class Halls {
    private static final int Y = -492, HEIGHT = 34, SIZE = 32;
    static final int X0 = 100000, Z0 = 100000;
    /** delka jednoho useku, delka bludiste v hore, pocet useku */
    private static final int PERIOD = 1920, DEPTH = 512, COUNT = 10;
    /** vzdalenost (na sever) jizni steny cerne mistnosti za desatym dungeonem */
    private static final int LAST = (COUNT - 1) * PERIOD + DEPTH + 24;

    static int voidWallZ() { return Z0 - LAST; }

    static boolean inside(int x, int z) {
        return Math.abs(x - X0) < 352 && z <= Z0 + 64 && z > Z0 - LAST - 96;
    }

    /** Lezi bunka (i, j) v bludisti uvnitr nektere hory? */
    static boolean inGrid(int i, int j) {
        int ci = i - X0 / SIZE, north = Z0 / SIZE - 1 - j;
        return ci >= -10 && ci <= 9 && north >= 0 && north < COUNT * PERIOD / SIZE
                && north % (PERIOD / SIZE) < DEPTH / SIZE;
    }

    private static int hash(long seed, int i, int j, int salt) {
        long h = seed ^ (i * 341873128712L) ^ (j * 132897987541L) ^ (salt * 42317861L);
        h = (h ^ (h >>> 31)) * 0x7FB5D329728EA185L;
        return (int) ((h >>> 33) & 0x7FFFFFFF);
    }

    /** V kazde hore cesta na sever nebo zapad, na okraji jen tim druhym smerem: vse je propojene. */
    private static boolean openWest(long seed, int i, int j) {
        if (!inGrid(i, j) || !inGrid(i - 1, j)) return false;
        return !inGrid(i, j - 1) || (hash(seed, i, j, 1) & 1) == 1 || hash(seed, i, j, 2) % 5 == 0;
    }

    private static boolean openNorth(long seed, int i, int j) {
        if (!inGrid(i, j) || !inGrid(i, j - 1)) return false;
        return !inGrid(i - 1, j) || (hash(seed, i, j, 1) & 1) == 0 || hash(seed, i, j, 3) % 5 == 0;
    }

    static boolean hasKeepers(long seed, int i, int j) {
        return inGrid(i, j) && hash(seed, i, j, 4) % 6 == 0;
    }

    private static boolean doorWest(long seed, int i, int j) {
        return openWest(seed, i, j) && hash(seed, i, j, 5) % 4 == 0;
    }

    private static boolean doorNorth(long seed, int i, int j) {
        return openNorth(seed, i, j) && hash(seed, i, j, 6) % 4 == 0;
    }

    static void build(LimitedRegion g, long seed, int cx, int cz) {
        for (int x = cx * 16; x < cx * 16 + 16; x++) {
            for (int z = cz * 16; z < cz * 16 + 16; z++) {
                set(g, x, -512, z, Material.BEDROCK);
                for (int y = -511; y < Y; y++) set(g, x, y, z, Material.DEEPSLATE);
                int north = Z0 - z; // jak daleko od zacatku
                int m = Math.floorMod(north + 24, PERIOD) - 24; // -24 .. PERIOD-24
                if (north >= LAST) voidRoom(g, x - X0, z, north - LAST);
                else if (north >= -24 && m < DEPTH + 24) mountain(g, seed, x, z, m);
                else biome(g, seed, x, z, north, m);
            }
        }
    }

    /** m = vzdalenost od jizni steny bludiste; hora saha od -24 do DEPTH+23. */
    private static void mountain(LimitedRegion g, long seed, int x, int z, int m) {
        int i = Math.floorDiv(x, SIZE), j = Math.floorDiv(z, SIZE);
        int lx = Math.floorMod(x, SIZE), lz = Math.floorMod(z, SIZE);
        int theme = hash(seed, i, j, 7) % 8;
        int dx = x - X0;
        boolean grid = inGrid(i, j);
        boolean room = grid && lx >= 3 && lx <= 28 && lz >= 3 && lz <= 28;
        boolean midX = lx >= 12 && lx <= 19, midZ = lz >= 12 && lz <= 19;
        boolean passage = grid && ((midZ && lx < 3 && openWest(seed, i, j)) || (midZ && lx > 28 && openWest(seed, i + 1, j))
                || (midX && lz < 3 && openNorth(seed, i, j)) || (midX && lz > 28 && openNorth(seed, i, j + 1)));
        // tunel od vnejsich dveri do bludiste
        boolean tunnel = dx >= 12 && dx <= 19 && (m < 4 || m >= DEPTH - 4);
        boolean door = dx >= 12 && dx <= 19 && (m == -20 || m == DEPTH + 19);
        boolean gold = dx == 16 && (m == -22 || m == -18 || m == DEPTH + 17 || m == DEPTH + 21);
        int edge = Math.max(0, Math.abs(dx) - 330);
        int height = Math.max(44, 92 - edge / 2 - Math.max(0, Math.abs(m - DEPTH / 2) - (DEPTH / 2 - 28))) + Math.floorMod(x * 13 + z * 7 + x * z, 4);
        boolean front = (m <= -19 || m >= DEPTH + 18) && dx >= 6 && dx <= 25; // zdobene pruceli
        set(g, x, Y, z, gold ? Material.GOLD_BLOCK : floor(theme, x, z));
        for (int y = 1; y <= height; y++) {
            Material block;
            if (door && y <= 32) block = Material.REINFORCED_DEEPSLATE;
            else if ((tunnel && y <= 32) || (room && y <= HEIGHT) || (passage && y <= 32)) block = Material.AIR;
            else if (front && y <= 42) block = (dx == 10 || dx == 21) && y > 6 && y < 30 ? Material.VERDANT_FROGLIGHT
                    : Material.POLISHED_BLACKSTONE_BRICKS;
            else block = wall(x, y, z);
            set(g, x, Y + y, z, block);
        }
        if (grid) {
            boolean inner = (lx == 0 && midZ && openWest(seed, i, j) && hash(seed, i, j, 5) % 4 == 0)
                    || (lz == 0 && midX && openNorth(seed, i, j) && hash(seed, i, j, 6) % 4 == 0);
            if (inner) for (int y = 1; y <= 32; y++) set(g, x, Y + y, z, Material.REINFORCED_DEEPSLATE);
            boolean innerGold = (lz == 15 && lx == 2 && openWest(seed, i, j) && hash(seed, i, j, 5) % 4 == 0)
                    || (lz == 15 && lx == 30 && openWest(seed, i + 1, j) && hash(seed, i + 1, j, 5) % 4 == 0)
                    || (lx == 15 && lz == 2 && openNorth(seed, i, j) && hash(seed, i, j, 6) % 4 == 0)
                    || (lx == 15 && lz == 30 && openNorth(seed, i, j + 1) && hash(seed, i, j + 1, 6) % 4 == 0);
            if (innerGold) set(g, x, Y, z, Material.GOLD_BLOCK);
            if (room) decorate(g, seed, theme, i, j, x, z, lx, lz);
        }
    }

    /** Cerna mistnost 32x34x32 za poslednimi dvermi, kolem ni skala. */
    private static void voidRoom(LimitedRegion g, int dx, int z, int d) {
        int x = X0 + dx;
        for (int y = 0; y <= 60; y++) {
            boolean box = dx >= -1 && dx <= 32 && d <= 33 && y <= 35;
            boolean inner = dx >= 0 && dx < 32 && d >= 1 && d <= 32 && y >= 1 && y <= 34;
            boolean opening = d == 0 && dx >= 12 && dx <= 19 && y >= 1 && y <= 32;
            set(g, x, Y + y, z, inner || opening ? Material.AIR : box ? Material.BLACK_CONCRETE : Material.DEEPSLATE);
        }
    }

    /** Volna krajina s cestou pres 1000 bloku k dalsim dverim. */
    private static void biome(LimitedRegion g, long seed, int x, int z, int north, int m) {
        int kind = north < 0 ? 4 : Math.floorMod((north - DEPTH) / PERIOD, 5);
        double fade = north < 0 ? 0 : Math.max(0, Math.min(1, Math.min(m - DEPTH - 24, PERIOD - 24 - m) / 150.0));
        int road = X0 + 16 + (int) (Math.sin(north / 80.0) * 50 * fade);
        int off = Math.abs(x - road);
        int hill = off < 10 ? 0 : (int) Math.min(18, (off - 10) / 6.0 * (1 + Math.sin(x / 17.0) * Math.cos(z / 23.0)));
        Material ground = switch (kind) {
            case 0 -> Material.SNOW_BLOCK;
            case 1 -> Material.SMOOTH_BASALT;
            case 2 -> Math.sin(x / 9.0) + Math.cos(z / 11.0) > 1.2 && off > 12 ? Material.LAVA : Material.BLACKSTONE;
            case 3 -> Material.SOUL_SOIL;
            default -> Material.TUFF;
        };
        for (int y = 0; y < hill; y++) set(g, x, Y + y, z, Material.DEEPSLATE);
        set(g, x, Y + hill, z, off <= 3 ? Material.GRAVEL : ground);
        for (int y = hill + 1; y <= 45; y++) set(g, x, Y + y, z, Material.AIR);
        if (off == 5 && Math.floorMod(z, 24) == 0) {
            for (int y = 1; y <= 4; y++) set(g, x, Y + y, z, Material.POLISHED_BLACKSTONE_WALL);
            set(g, x, Y + 5, z, Material.SOUL_LANTERN);
            return;
        }
        if (off < 12) return;
        int cx = Math.floorDiv(x, 12), cz = Math.floorDiv(z, 12);
        int h = hash(seed, cx, cz, 9);
        if (h % 3 != 0) return;
        int ax = Math.abs(x - (cx * 12 + 5)), az = Math.abs(z - (cz * 12 + 5)), d = ax + az;
        int tall = 8 + h / 7 % 12, base = Y + hill;
        switch (kind) {
            case 0 -> {
                if (d == 0) for (int y = 1; y <= tall; y++) set(g, x, base + y, z, Material.SPRUCE_LOG);
                else for (int y = 4; y < tall; y += 3) if (d <= (tall - y) / 3 + 1) set(g, x, base + y, z, Material.SNOW_BLOCK);
            }
            case 1 -> { if (d <= 3) for (int y = 1; y <= tall - d * 3; y++) set(g, x, base + y, z, Material.LIME_STAINED_GLASS); }
            case 2 -> { if (d <= 1) for (int y = 1; y <= tall - d * 4; y++) set(g, x, base + y, z, Material.BASALT); }
            case 3 -> {
                if (az == 0 && ax == 4) for (int y = 1; y <= tall; y++) set(g, x, base + y, z, Material.BONE_BLOCK);
                else if (az == 0 && ax < 4) set(g, x, base + tall + 1, z, Material.BONE_BLOCK);
            }
            default -> {
                if (d == 0) {
                    set(g, x, base + 1, z, Material.CHISELED_DEEPSLATE);
                    set(g, x, base + 2, z, Material.SKELETON_SKULL);
                } else if (h % 5 == 0 && ax == 3 && az == 0) {
                    for (int y = 1; y <= tall; y++) set(g, x, base + y, z, Material.CRACKED_DEEPSLATE_BRICKS);
                }
            }
        }
    }

    private static Material wall(int x, int y, int z) {
        if (y % 11 == 0) return Material.POLISHED_BLACKSTONE_BRICKS;
        int n = Math.floorMod(x * 31 + y * 17 + z * 7 + x * z, 7);
        return n < 3 ? Material.DEEPSLATE_BRICKS : n < 5 ? Material.DEEPSLATE_TILES : n < 6 ? Material.CRACKED_DEEPSLATE_BRICKS : Material.TUFF_BRICKS;
    }

    private static Material floor(int theme, int x, int z) {
        boolean n = Math.floorMod(x * 13 + z * 29 + x * z, 5) < 2;
        return switch (theme) {
            case 1 -> n ? Material.MOSS_BLOCK : Material.SMOOTH_BASALT;
            case 2 -> Material.SNOW_BLOCK;
            case 3 -> n ? Material.MAGMA_BLOCK : Material.BLACKSTONE;
            case 6 -> n ? Material.SOUL_SAND : Material.SOUL_SOIL;
            default -> n ? Material.POLISHED_DEEPSLATE : Material.DEEPSLATE_TILES;
        };
    }

    /** Ozdoby stoji v rozich, stred mistnosti a pruchody zustavaji volne. */
    private static void decorate(LimitedRegion g, long seed, int theme, int i, int j, int x, int z, int lx, int lz) {
        int ax = lx < 16 ? lx - 7 : lx - 24, az = lz < 16 ? lz - 7 : lz - 24; // od stredu rohu
        if (lx % 25 == 3 && lz % 25 == 3) {
            for (int y = 1; y <= HEIGHT; y++) set(g, x, Y + y, z, y % 11 == 6 ? Material.SOUL_LANTERN : Material.POLISHED_DEEPSLATE);
        }
        int d = Math.max(Math.abs(ax), Math.abs(az));
        if (d > 3) return;
        switch (theme) {
            case 0 -> statue(g, x, z, ax, az);
            case 1 -> {
                int h = 14 - (Math.abs(ax) + Math.abs(az)) * 3 + hash(seed, x, z, 8) % 4;
                for (int y = 1; y <= h; y++) set(g, x, Y + y, z, y == 2 ? Material.VERDANT_FROGLIGHT : Material.LIME_STAINED_GLASS);
            }
            case 2 -> {
                if (ax == 0 && az == 0) for (int y = 1; y <= 18; y++) set(g, x, Y + y, z, Material.SPRUCE_LOG);
                else for (int y = 6; y <= 16; y += 3) if (d <= (18 - y) / 4) set(g, x, Y + y, z, Material.SNOW_BLOCK);
            }
            case 3 -> { if (d <= 2) set(g, x, Y, z, Material.LAVA); }
            case 4 -> {
                if (ax % 2 == 0 && az == 0) {
                    set(g, x, Y + 1, z, Material.CHISELED_DEEPSLATE);
                    set(g, x, Y + 2, z, Material.SKELETON_SKULL);
                }
            }
            case 5 -> { if (d <= 1) for (int y = 1; y <= 9; y++) set(g, x, Y + y, z, y % 3 == 0 ? Material.DARK_OAK_PLANKS : Material.BOOKSHELF); }
            case 6 -> {
                if (Math.abs(ax) == 3) for (int y = 1; y <= 9; y++) set(g, x, Y + y, z, Material.BONE_BLOCK);
                else if (az == 0) set(g, x, Y + 10, z, Material.BONE_BLOCK);
            }
            default -> { if (ax == 0 && az == 0) set(g, x, Y + 1, z, Material.SOUL_LANTERN); }
        }
    }

    private static void statue(LimitedRegion g, int x, int z, int ax, int az) {
        int a = Math.abs(ax), b = Math.abs(az);
        for (int y = 1; y <= 26; y++) {
            boolean solid = y <= 3 ? true                                   // podstavec
                    : y <= 11 ? a >= 1 && a <= 2 && b <= 1                  // nohy
                    : y <= 20 ? a <= 3 && b <= 1                            // trup a ramena
                    : y <= 24 ? a <= 1 && b <= 1 : a == 1 && b == 0;        // hlava a rohy
            if (solid) set(g, x, Y + y, z, y <= 3 ? Material.POLISHED_BLACKSTONE_BRICKS : Material.BLACKSTONE);
        }
    }

    private static void set(LimitedRegion g, int x, int y, int z, Material m) {
        if (g.isInRegion(x, y, z)) g.setType(x, y, z, m);
    }
}
