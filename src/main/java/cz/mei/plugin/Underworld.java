package cz.mei.plugin;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.noise.SimplexOctaveGenerator;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Underworld je primo v Netheru, v prazdnem prostoru pod bedrockem (y -512 az 0). */
final class Underworld extends BlockPopulator implements Listener {
    private static final int FLOOR = -512;
    private final Main plugin;
    private final NamespacedKey forced;

    Underworld(Main plugin) {
        this.plugin = plugin;
        this.forced = new NamespacedKey(plugin, "forced_adventure");
    }

    void start() {
        World nether = Bukkit.getWorlds().stream()
                .filter(w -> w.getEnvironment() == World.Environment.NETHER).findFirst().orElse(null);
        if (nether == null) {
            plugin.getLogger().warning("Nether neni povoleny, Underworld nepojede.");
            return;
        }
        if (nether.getMinHeight() > FLOOR) {
            installDatapack();
            Bukkit.getScheduler().runTaskTimer(plugin, this::rescue, 5L, 5L);
            return;
        }
        plugin.getLogger().info("Underworld aktivni, Nether saha do y=" + nether.getMinHeight());
        nether.getPopulators().add(this);
        Bukkit.getScheduler().runTaskTimer(plugin, this::modes, 10L, 10L);
    }

    /** Dokud Nether neni prodlouzeny, nikoho nenecha spadnout do voidu. */
    private void rescue() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().getEnvironment() != World.Environment.NETHER || p.getLocation().getY() > -20) continue;
            p.setFallDistance(0);
            p.teleport(Bukkit.getWorlds().get(0).getSpawnLocation());
            p.sendMessage("[MeiPlugin] Underworld NENI aktivni. " + status);
        }
    }

    private String status = "neznamy duvod";

    /** Hlavni slozka sveta (s level.dat). Od 26.1 je slozka overworldu o par urovni niz. */
    private static Path levelFolder() {
        Path start = Bukkit.getWorlds().get(0).getWorldFolder().toPath().toAbsolutePath().normalize();
        for (Path p = start; p != null; p = p.getParent()) {
            if (Files.exists(p.resolve("level.dat"))) return p;
        }
        return start;
    }

    /** Vanilla data lezi v jaru serveru; zkusi vic zpusobu, jak se k nim dostat. */
    private InputStream vanilla(String path) throws IOException {
        InputStream in = Bukkit.getServer().getClass().getResourceAsStream("/" + path);
        if (in != null) return in;
        try {
            return Class.forName("net.minecraft.server.MinecraftServer").getResourceAsStream("/" + path);
        } catch (ClassNotFoundException e) {
            return null;
        }
    }

    /** Vezme vanilla nastaveni Netheru primo ze serveru a jen ho prodlouzi dolu. */
    private void installDatapack() {
        String path = "data/minecraft/dimension_type/the_nether.json";
        Path target = levelFolder().resolve("datapacks/meiplugin_underworld");
        boolean existed = Files.exists(target.resolve("pack.mcmeta"));
        try (InputStream in = vanilla(path)) {
            if (in == null) throw new IOException("vanilla soubor nenalezen");
            JsonObject json = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            json.addProperty("min_y", FLOOR);
            json.addProperty("height", 768);
            json.addProperty("logical_height", 640);
            Path pack = levelFolder().resolve("datapacks/meiplugin_underworld");
            Files.createDirectories(pack.resolve(path).getParent());
            Files.writeString(pack.resolve(path), new GsonBuilder().setPrettyPrinting().create().toJson(json));
            Files.writeString(pack.resolve("pack.mcmeta"),
                    "{\"pack\":{\"description\":\"MeiPlugin Underworld\",\"min_format\":94,\"max_format\":999}}");
            status = existed
                    ? "Datapack uz existoval, ale server ho nenacetl: " + pack.toAbsolutePath()
                    : "Datapack vytvoren v " + pack.toAbsolutePath() + " - ted restartuj.";
            plugin.getLogger().warning("UNDERWORLD: " + status);
        } catch (IOException e) {
            status = "Datapack se nepodarilo vytvorit: " + e;
            plugin.getLogger().severe(status);
        }
    }

    // ---------- kdo muze stavet ----------
    boolean canBuild(UUID id) {
        return plugin.getConfig().getStringList("underworld-builders").contains(id.toString());
    }

    void toggleBuilder(UUID id) {
        List<String> list = new ArrayList<>(plugin.getConfig().getStringList("underworld-builders"));
        if (!list.remove(id.toString())) list.add(id.toString());
        plugin.getConfig().set("underworld-builders", list);
        plugin.saveConfig();
    }

    private final Set<UUID> hidden = new HashSet<>();
    private boolean warned;

    /** Skryje / vrati souradnice v F3 jen jednomu hraci (udalost 22 / 23 ze serveru). */
    private void debugInfo(Player p, boolean full) {
        try {
            Object handle = p.getClass().getMethod("getHandle").invoke(p);
            Class<?> entity = Class.forName("net.minecraft.world.entity.Entity");
            Class<?> packetType = Class.forName("net.minecraft.network.protocol.Packet");
            Object packet = Class.forName("net.minecraft.network.protocol.game.ClientboundEntityEventPacket")
                    .getConstructor(entity, byte.class).newInstance(handle, (byte) (full ? 23 : 22));
            Object connection = handle.getClass().getField("connection").get(handle);
            connection.getClass().getMethod("send", packetType).invoke(connection, packet);
        } catch (ReflectiveOperationException e) {
            if (!warned) plugin.getLogger().warning("Souradnice v F3 nejde skryt: " + e);
            warned = true;
        }
    }

    private void modes() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            boolean under = p.getWorld().getEnvironment() == World.Environment.NETHER && p.getLocation().getY() < 0;
            boolean block = under && !p.isOp() && !canBuild(p.getUniqueId());
            if (under) {
                if (hidden.add(p.getUniqueId()) || Bukkit.getCurrentTick() % 40 < 10) debugInfo(p, false);
            } else if (hidden.remove(p.getUniqueId())) {
                debugInfo(p, true);
            }
            if (under) {
                p.sendActionBar(net.kyori.adventure.text.Component.text("X: ")
                        .append(net.kyori.adventure.text.Component.text("88888").decorate(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED))
                        .append(net.kyori.adventure.text.Component.text("  Y: "))
                        .append(net.kyori.adventure.text.Component.text("888").decorate(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED))
                        .append(net.kyori.adventure.text.Component.text("  Z: "))
                        .append(net.kyori.adventure.text.Component.text("88888").decorate(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED)));
            }
            var data = p.getPersistentDataContainer();
            if (block && p.getGameMode() == GameMode.SURVIVAL) {
                data.set(forced, PersistentDataType.BYTE, (byte) 1);
                p.setGameMode(GameMode.ADVENTURE);
            } else if (!block && data.has(forced)) {
                data.remove(forced);
                if (p.getGameMode() == GameMode.ADVENTURE) p.setGameMode(GameMode.SURVIVAL);
            }
        }
    }

    /** Pad z Netheru dolu (stovky bloku) nezabiji. Bezne pady v Underworldu zranuji dal. */
    @EventHandler
    public void fall(EntityDamageEvent e) {
        if (e.getCause() == EntityDamageEvent.DamageCause.FALL && e.getDamage() > 200
                && e.getEntity() instanceof Player p
                && p.getWorld().getEnvironment() == World.Environment.NETHER && p.getLocation().getY() < 0) {
            e.setCancelled(true);
        }
    }

    // ---------- generovani ----------
    private enum Zone { DEAD_FOREST, CRYSTALS, FROZEN, ASHLANDS, SOUL_VALLEY }

    private static SimplexOctaveGenerator noise(long seed, int octaves, double scale) {
        SimplexOctaveGenerator n = new SimplexOctaveGenerator(seed, octaves);
        n.setScale(scale);
        return n;
    }

    private static int height(long seed, int x, int z) {
        return -492 + (int) Math.round(noise(seed, 4, 0.012).noise(x, z, 0.5, 0.5, true) * 14);
    }

    private static Zone zone(long seed, int x, int z) {
        double a = noise(seed + 11, 2, 0.0035).noise(x, z, 0.5, 0.5, true);
        double b = noise(seed + 23, 2, 0.0035).noise(x, z, 0.5, 0.5, true);
        if (Math.abs(a) < 0.15 && Math.abs(b) < 0.15) return Zone.DEAD_FOREST;
        if (a > 0) return b > 0 ? Zone.FROZEN : Zone.CRYSTALS;
        return b > 0 ? Zone.ASHLANDS : Zone.SOUL_VALLEY;
    }

    @Override
    public void populate(WorldInfo info, Random r, int cx, int cz, LimitedRegion g) {
        long seed = info.getSeed();
        if (Saga.inside(cx * 16, cz * 16)) {
            Saga.build(g, cx, cz);
            return;
        }
        if (Finale.inside(cx * 16, cz * 16)) {
            Finale.build(g, cx, cz);
            return;
        }
        if (Halls.inside(cx * 16, cz * 16)) {
            Halls.build(g, seed, cx, cz);
            return;
        }
        SimplexOctaveGenerator detail = noise(seed + 7, 2, 0.04);
        for (int x = cx * 16; x < cx * 16 + 16; x++) {
            for (int z = cz * 16; z < cz * 16 + 16; z++) {
                Landmarks.Site site = Landmarks.at(seed, x, z);
                int h = site != null ? Landmarks.Y : height(seed, x, z);
                double d = detail.noise(x, z, 0.5, 0.5, true);
                Zone zone = zone(seed, x, z);
                set(g, x, FLOOR, z, Material.BEDROCK);
                for (int y = FLOOR + 1; y < h; y++) set(g, x, y, z, Material.DEEPSLATE);
                Material top = switch (zone) {
                    case DEAD_FOREST -> d > 0.2 ? Material.COARSE_DIRT : d < -0.3 ? Material.GRAVEL : Material.TUFF;
                    case CRYSTALS -> d > 0.3 ? Material.MOSS_BLOCK : Material.SMOOTH_BASALT;
                    case FROZEN -> d > 0.4 ? Material.PACKED_ICE : Material.SNOW_BLOCK;
                    case ASHLANDS -> d < -0.35 ? Material.LAVA : d > 0.25 ? Material.BASALT : Material.BLACKSTONE;
                    case SOUL_VALLEY -> d > 0.2 ? Material.SOUL_SAND : Material.SOUL_SOIL;
                };
                set(g, x, h, z, site != null ? Landmarks.ground(site.type(), x, z) : top);
            }
        }
        Landmarks.Site site = Landmarks.cell(seed, Math.floorDiv(cx * 16, Landmarks.CELL), Math.floorDiv(cz * 16, Landmarks.CELL));
        if (site != null && Math.hypot(cx * 16 + 8 - site.x(), cz * 16 + 8 - site.z()) < Landmarks.RADIUS + 24) {
            Landmarks.build(new Landmarks.Brush(g, cx, cz, site), site.type());
            if (Math.hypot(cx * 16 + 8 - site.x(), cz * 16 + 8 - site.z()) < Landmarks.RADIUS + 16) return;
        }
        int x = cx * 16 + 6 + r.nextInt(4), z = cz * 16 + 6 + r.nextInt(4);
        int y = height(seed, x, z) + 1;
        Zone zone = zone(seed, x, z);
        int roll = r.nextInt(1000);
        if (roll < 1) keeperTower(g, r, x, y, z);
        else if (roll < 2) castle(g, r, x, y, z);
        else if (roll < 6) arch(g, x, y, z);
        else if (roll < 9) altar(g, x, y, z);
        else if (roll < 400) {
            switch (zone) {
                case DEAD_FOREST -> tree(g, r, x, y, z);
                case CRYSTALS -> crystal(g, r, x, y, z);
                case FROZEN -> frozenBody(g, r, x, y, z);
                case ASHLANDS -> spike(g, r, x, y, z);
                case SOUL_VALLEY -> ribs(g, r, x, y, z);
            }
        }
    }

    private static void set(LimitedRegion g, int x, int y, int z, Material m) {
        if (g.isInRegion(x, y, z)) g.setType(x, y, z, m);
    }

    private static void box(LimitedRegion g, int x1, int y1, int z1, int x2, int y2, int z2, Material m) {
        for (int x = x1; x <= x2; x++)
            for (int y = y1; y <= y2; y++)
                for (int z = z1; z <= z2; z++) set(g, x, y, z, m);
    }

    private static Material dark(Random r) {
        int i = r.nextInt(10);
        return i < 6 ? Material.DEEPSLATE_TILES : i < 8 ? Material.CRACKED_DEEPSLATE_TILES : Material.POLISHED_BLACKSTONE_BRICKS;
    }

    private static void tree(LimitedRegion g, Random r, int x, int y, int z) {
        int h = 7 + r.nextInt(8);
        box(g, x, y - 3, z, x, y + h, z, Material.DARK_OAK_WOOD);
        for (int[] d : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            int at = y + 3 + r.nextInt(h - 3);
            for (int i = 1; i <= 3; i++) set(g, x + d[0] * i, at + i / 2, z + d[1] * i, i < 3 ? Material.DARK_OAK_WOOD : Material.DARK_OAK_FENCE);
        }
    }

    private static void crystal(LimitedRegion g, Random r, int x, int y, int z) {
        for (int k = 0; k < 6; k++) {
            int dx = r.nextInt(7) - 3, dz = r.nextInt(7) - 3, h = 3 + r.nextInt(k == 0 ? 16 : 7);
            box(g, x + dx, y - 3, z + dz, x + dx, y + h, z + dz, Material.LIME_STAINED_GLASS);
            set(g, x + dx, y + 1, z + dz, Material.VERDANT_FROGLIGHT);
        }
    }

    private static void frozenBody(LimitedRegion g, Random r, int x, int y, int z) {
        box(g, x, y, z, x, y + 1, z, Material.BLUE_ICE);
        set(g, x, y + 2, z, Material.SKELETON_SKULL);
        for (int k = 0; k < 3; k++) {
            int dx = r.nextInt(7) - 3, dz = r.nextInt(7) - 3;
            box(g, x + dx, y - 2, z + dz, x + dx, y + r.nextInt(5), z + dz, Material.PACKED_ICE);
        }
    }

    private static void spike(LimitedRegion g, Random r, int x, int y, int z) {
        int h = 6 + r.nextInt(14);
        for (int i = -3; i < h; i++) {
            int w = i < h / 3 ? 1 : 0;
            box(g, x - w, y + i, z - w, x + w, y + i, z + w, r.nextInt(6) == 0 ? Material.MAGMA_BLOCK : Material.BLACKSTONE);
        }
    }

    private static void ribs(LimitedRegion g, Random r, int x, int y, int z) {
        for (int k = -6; k <= 6; k += 3) {
            for (int side : new int[]{-4, 4}) box(g, x + side, y - 2, z + k, x + side, y + 4, z + k, Material.BONE_BLOCK);
            box(g, x - 3, y + 5, z + k, x + 3, y + 5, z + k, Material.BONE_BLOCK);
        }
        box(g, x, y + 6, z - 6, x, y + 6, z + 6, Material.BONE_BLOCK);
        set(g, x + r.nextInt(3) - 1, y - 1, z, Material.SOUL_SOIL);
        set(g, x, y - 1, z, Material.SOUL_SOIL);
        set(g, x, y, z, Material.SOUL_FIRE);
    }

    /** Vysoka vez Soul Keeperu se stenou z redstone lamp. */
    private static void keeperTower(LimitedRegion g, Random r, int x, int y, int z) {
        for (int i = -6; i <= 45; i++) {
            for (int dx = -5; dx <= 5; dx++) {
                for (int dz = -5; dz <= 5; dz++) {
                    boolean wall = Math.abs(dx) == 5 || Math.abs(dz) == 5;
                    boolean floor = i % 10 == 0 || i < 0;
                    boolean door = dz == 5 && Math.abs(dx) <= 1 && i >= 1 && i <= 4;
                    boolean hole = dx == 3 && dz == -3 && i > 0;
                    Material m = Material.AIR;
                    if (!door && !hole && (wall || floor)) m = dark(r);
                    set(g, x + dx, y + i, z + dz, m);
                }
            }
        }
        box(g, x + 3, y + 1, z - 4, x + 3, y + 40, z - 4, Material.DEEPSLATE_BRICKS);
        var ladder = Bukkit.createBlockData("minecraft:ladder[facing=south]");
        for (int i = 1; i <= 40; i++) if (g.isInRegion(x + 3, y + i, z - 3)) g.setBlockData(x + 3, y + i, z - 3, ladder);
        box(g, x - 3, y + 32, z + 5, x + 3, y + 37, z + 5, Material.REDSTONE_LAMP);
        for (int dx = -5; dx <= 5; dx += 10)
            for (int dz = -5; dz <= 5; dz += 10) {
                box(g, x + dx, y + 46, z + dz, x + dx, y + 50, z + dz, Material.POLISHED_BLACKSTONE_BRICKS);
                set(g, x + dx, y + 51, z + dz, Material.SOUL_LANTERN);
            }
        set(g, x, y + 41, z, Material.CHEST);
        set(g, x, y + 1, z, Material.CHEST);
        set(g, x - 4, y + 1, z - 4, Material.SOUL_LANTERN);
    }

    private static void castle(LimitedRegion g, Random r, int x, int y, int z) {
        for (int dx = -13; dx <= 13; dx++) {
            for (int dz = -13; dz <= 13; dz++) {
                for (int i = -6; i < 0; i++) set(g, x + dx, y + i, z + dz, Material.DEEPSLATE_BRICKS);
                boolean wall = Math.abs(dx) == 13 || Math.abs(dz) == 13;
                boolean corner = Math.abs(dx) >= 10 && Math.abs(dz) >= 10;
                int h = corner ? 16 : wall ? 8 + ((dx + dz) & 1) : 0;
                if (dz == 13 && Math.abs(dx) <= 2) h = 0;
                for (int i = 0; i < 18; i++) set(g, x + dx, y + i, z + dz, i < h ? dark(r) : Material.AIR);
            }
        }
        box(g, x - 3, y, z - 13, x + 3, y, z - 8, Material.CRYING_OBSIDIAN);
        set(g, x, y + 1, z - 11, Material.CHEST);
        set(g, x - 4, y, z + 12, Material.SOUL_LANTERN);
        set(g, x + 4, y, z + 12, Material.SOUL_LANTERN);
    }

    private static void arch(LimitedRegion g, int x, int y, int z) {
        box(g, x - 4, y - 4, z, x - 3, y + 8, z, Material.POLISHED_BLACKSTONE_BRICKS);
        box(g, x + 3, y - 4, z, x + 4, y + 8, z, Material.POLISHED_BLACKSTONE_BRICKS);
        box(g, x - 2, y + 9, z, x + 2, y + 9, z, Material.POLISHED_BLACKSTONE_BRICKS);
        set(g, x, y + 8, z, Material.SOUL_LANTERN);
    }

    private static void altar(LimitedRegion g, int x, int y, int z) {
        box(g, x - 3, y - 4, z - 3, x + 3, y - 1, z + 3, Material.DEEPSLATE_TILES);
        set(g, x, y, z, Material.CRYING_OBSIDIAN);
        set(g, x, y + 1, z, Material.CHEST);
        for (int dx = -3; dx <= 3; dx += 6)
            for (int dz = -3; dz <= 3; dz += 6) {
                box(g, x + dx, y, z + dz, x + dx, y + 3, z + dz, Material.POLISHED_BLACKSTONE_BRICKS);
                set(g, x + dx, y + 4, z + dz, Material.SOUL_LANTERN);
            }
    }
}
