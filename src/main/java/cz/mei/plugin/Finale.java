package cz.mei.plugin;

import net.kyori.adventure.text.Component;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Cesta k Halastairovi: cerna mistnost, ostrov s drakem, sin soch, wormhole a konec. */
final class Finale implements Listener {
    private static final int Y = -492, ISLAND_Y = -440;
    private static final int EX = 500000, EZ = 500000;   // ostrov
    private static final int HX = 700000, HZ = 700000;   // sin soch
    private static final int FX = 700000, FZ = 701500;   // padaci sachta
    private static final int LX = 700000, LZ = 703000;   // Halastair

    static boolean inside(int x, int z) {
        return (Math.abs(x - EX) < 400 && Math.abs(z - EZ) < 400)
                || (Math.abs(x - HX) < 400 && z > HZ - 600 && z < LZ + 300);
    }

    private final Main plugin;
    private int roomTime = -1, islandTime = -1;
    private Mannequin ghost;
    Mannequin halastair;
    private EnderDragon dragon;
    private final List<EnderCrystal> podium = new ArrayList<>();
    private final Map<UUID, Integer> falling = new HashMap<>();

    Finale(Main plugin) { this.plugin = plugin; }

    // ================= generovani =================
    static void build(LimitedRegion g, int cx, int cz) {
        boolean stored = Math.abs(cx * 16 - EX) < 400 && Math.abs(cz * 16 - EZ) < 400 || cz * 16 < HZ + 400;
        for (int x = cx * 16; x < cx * 16 + 16; x++) {
            for (int z = cz * 16; z < cz * 16 + 16; z++) {
                set(g, x, -512, z, Material.BEDROCK);
                if (stored) continue;
                if (z < FZ + 600) shaft(g, x, x - FX, z, z - FZ);
                else lastRoom(g, x, x - LX, z, z - LZ);
            }
        }
        for (Box b : BOXES.getOrDefault(key(cx, cz), List.of())) {
            for (int x = Math.max(b.x1, cx * 16); x <= Math.min(b.x2, cx * 16 + 15); x++)
                for (int y = b.y1; y <= b.y2; y++)
                    for (int z = Math.max(b.z1, cz * 16); z <= Math.min(b.z2, cz * 16 + 15); z++)
                        if (g.isInRegion(x, y, z)) g.setBlockData(x, y, z, b.data);
        }
    }

    private static void set(LimitedRegion g, int x, int y, int z, Material m) {
        if (g.isInRegion(x, y, z)) g.setType(x, y, z, m);
    }

    private static int towerHeight(int i) { return 22 + (i * 7) % 10 * 3; }

    private record Box(int x1, int y1, int z1, int x2, int y2, int z2, org.bukkit.block.data.BlockData data) {}
    private static final Map<Long, List<Box>> BOXES = new HashMap<>();

    /** Arena a sin soch jsou ulozene v finale.txt jako kvadry, roztridene po chuncich. */
    static void load(Main plugin) {
        BOXES.clear();
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(plugin.getResource("finale.txt"),
                java.nio.charset.StandardCharsets.UTF_8))) {
            Map<String, org.bukkit.block.data.BlockData> cache = new HashMap<>();
            for (String line; (line = reader.readLine()) != null; ) {
                String[] a = line.split(" ");
                int[] n = new int[6];
                for (int i = 0; i < 6; i++) n[i] = Integer.parseInt(a[i]);
                Box b = new Box(n[0], n[1], n[2], n[3], n[4], n[5],
                        cache.computeIfAbsent(a[6], m -> Bukkit.createBlockData("minecraft:" + m)));
                for (int cx = b.x1 >> 4; cx <= b.x2 >> 4; cx++)
                    for (int cz = b.z1 >> 4; cz <= b.z2 >> 4; cz++)
                        BOXES.computeIfAbsent(key(cx, cz), k -> new ArrayList<>()).add(b);
            }
        } catch (java.io.IOException e) {
            plugin.getLogger().severe("finale.txt se nenacetl: " + e.getMessage());
        }
    }

    private static long key(int cx, int cz) { return ((long) cx << 32) ^ (cz & 0xffffffffL); }

    /** Ctyri sachty po 150 blocich: 0 overworld, 1 nether, 2 end, 3 cerny void. */
    private static void shaft(LimitedRegion g, int x, int dx, int z, int fromStart) {
        int kind = Math.floorDiv(fromStart + 75, 150);
        if (kind < 0 || kind > 3) return;
        int dz = fromStart - kind * 150;
        double r = Math.hypot(dx, dz);
        if (r > 58) return;
        if (kind == 3 || r > 54) { // cerne steny, aby bylo videt jen tmu
            if (r > 54) for (int y = -500; y <= -1; y++) set(g, x, y, z, Material.BLACK_CONCRETE);
            return;
        }
        double wave = Math.sin(x / 7.0) + Math.cos(z / 9.0);
        for (int k = 0; k < 6; k++) {
            int y = -420 + k * 68 + (int) Math.round(wave * 3);
            double hole = 14 + 3 * Math.sin(Math.atan2(dz, dx) * 5 + k);
            if (r < hole) continue;
            int noise = Math.floorMod(x * 31 + z * 17 + x * z + k * 7, 101);
            boolean wet = Math.sin(x / 11.0 + k) + Math.cos(z / 8.0 - k) > 1.3;
            for (int i = 1; i <= 7; i++) {
                set(g, x, y - i, z, kind == 0 ? (i < 3 ? Material.DIRT : Material.STONE)
                        : kind == 1 ? Material.NETHERRACK : Material.END_STONE);
            }
            Material top = kind == 0 ? (wet ? Material.WATER : Material.GRASS_BLOCK)
                    : kind == 1 ? (wet ? Material.LAVA : noise < 8 ? Material.SOUL_SAND : Material.NETHERRACK)
                    : Material.END_STONE;
            set(g, x, y, z, top);
            if (wet || noise > 1) {
                if (kind == 1 && noise == 2) for (int i = 1; i <= 3; i++) set(g, x, y - 7 - i, z, Material.GLOWSTONE);
                continue;
            }
            int tall = 5 + Math.floorMod(x + z, 5);
            if (kind == 0) { // strom
                for (int i = 1; i <= tall; i++) set(g, x, y + i, z, Material.OAK_LOG);
                for (int a = -2; a <= 2; a++)
                    for (int b = -2; b <= 2; b++)
                        for (int c = -1; c <= 2; c++)
                            if (Math.abs(a) + Math.abs(b) + Math.abs(c) <= 3 && (a != 0 || b != 0 || c > 0)
                                    && g.isInRegion(x + a, y + tall + c, z + b))
                                g.setBlockData(x + a, y + tall + c, z + b, Bukkit.createBlockData("minecraft:oak_leaves[persistent=true]"));
            } else if (kind == 1) {
                for (int i = 1; i <= tall; i++) set(g, x, y + i, z, Material.CRIMSON_STEM);
                for (int a = -2; a <= 2; a++) for (int b = -2; b <= 2; b++) set(g, x + a, y + tall, z + b, Material.NETHER_WART_BLOCK);
            } else {
                for (int i = 1; i <= tall * 3; i++) set(g, x, y + i, z, Material.OBSIDIAN);
                set(g, x, y + tall * 3 + 1, z, Material.PURPUR_BLOCK);
            }
        }
    }

    private static void lastRoom(LimitedRegion g, int x, int dx, int z, int dz) {
        for (int y = -511; y < Y; y++) set(g, x, y, z, Material.DEEPSLATE);
        set(g, x, Y, z, Math.abs(dx) <= 4 && Math.abs(dz) <= 4 ? Material.SEA_LANTERN : Material.BLACK_CONCRETE);
    }

    // ================= prubeh =================
    private World nether() {
        return Bukkit.getWorlds().stream().filter(w -> w.getEnvironment() == World.Environment.NETHER).findFirst().orElse(null);
    }

    private static Location at(World w, double x, double y, double z) { return new Location(w, x + 0.5, y, z + 0.5); }

    private List<Player> near(Location l, double range) {
        return l.getWorld().getPlayers().stream().filter(p -> p.getGameMode() != GameMode.SPECTATOR
                && p.getLocation().distanceSquared(l) < range * range).toList();
    }

    void tick() {
        World w = nether();
        if (w == null || w.getMinHeight() > -512) return;
        room(w);
        islandScene(w);
        for (Player p : w.getPlayers()) {
            Location l = p.getLocation();
            if (l.getY() > 0) continue;
            double x = l.getX(), z = l.getZ();
            if (falling.containsKey(p.getUniqueId())) fall(p);
            else if (Math.abs(x - HX) < 20 && HZ - z > 322 && HZ - z < 358 && l.getY() < Y - 8) { // skok do viru
                falling.put(p.getUniqueId(), 0);
                move(p, at(w, FX, -20, FZ));
                p.playSound(p.getLocation(), Sound.BLOCK_PORTAL_TRAVEL, 1f, 0.5f);
            } else if (Math.abs(x - HX) < 40 && HZ - z > 310 && HZ - z < 356) { // castice viru
                for (int i = 0; i < 90; i++) {
                    double a = i * 0.35 + l.getWorld().getGameTime() * 0.15, r = i * 0.2;
                    p.spawnParticle(Particle.DUST, HX + Math.cos(a) * r, Y + 1 + i * 0.12, HZ - 338 + Math.sin(a) * r, 1,
                            new Particle.DustOptions(i % 2 == 0 ? Color.TEAL : Color.ORANGE, 3f));
                }
            }
        }
        if (halastair != null && halastair.isValid()) {
            for (Player p : near(halastair.getLocation(), 120)) {
                halastair.setRotation(halastair.getLocation().setDirection(p.getEyeLocation().toVector()
                        .subtract(halastair.getEyeLocation().toVector())).getYaw(), 0);
                break;
            }
        }
    }

    private void move(Player p, Location to) {
        p.setFallDistance(0);
        p.teleport(to);
    }

    /** Velke dvere v sini: kridla se rozevrou na 20 s. */
    void hallDoor(Player p) {
        Location l = p.getLocation();
        if (l.getY() > 0 || Math.abs(l.getX() - HX) > 10 || Math.abs(HZ - l.getZ() - 300) > 8) return;
        World w = p.getWorld();
        Map<Block, org.bukkit.block.data.BlockData> saved = new HashMap<>();
        for (int x = -6; x <= 5; x++) {
            for (int y = 1; y <= 40; y++) {
                Block b = w.getBlockAt(HX + x, Y + y, HZ - 301);
                if (b.isEmpty()) continue;
                saved.put(b, b.getBlockData());
                b.setType(Material.AIR, false);
            }
        }
        if (!saved.isEmpty()) Bukkit.getScheduler().runTaskLater(plugin, () -> saved.forEach((b, d) -> b.setBlockData(d, false)), 400L);
    }

    // ---------- cerna mistnost ----------
    private void room(World w) {
        int zs = Halls.voidWallZ();
        Location center = at(w, Halls.X0 + 15, Y + 2, zs - 16);
        if (!w.isChunkLoaded(center.getBlockX() >> 4, center.getBlockZ() >> 4)) return;
        List<Player> in = near(center, 40).stream().filter(p -> p.getLocation().getZ() < zs - 1).toList();
        if (roomTime < 0) {
            if (in.stream().noneMatch(p -> p.getLocation().getZ() < zs - 4)) return;
            roomTime = 0;
            opening(w, zs, Material.BLACK_CONCRETE);
            w.playSound(center, Sound.ENTITY_WARDEN_AMBIENT, 4f, 0.5f);
            w.playSound(center, Sound.AMBIENT_SOUL_SAND_VALLEY_MOOD, 4f, 0.5f);
            return;
        }
        roomTime++;
        if (in.isEmpty()) { // vsichni odesli: mistnost se vrati
            for (int y = 35; y >= 0; y--) layer(w, zs, y, Material.BLACK_CONCRETE, false);
            portalFrame(w, zs, false);
            opening(w, zs, Material.AIR);
            roomTime = -1;
            return;
        }
        if (roomTime >= 400 && roomTime <= 505 && roomTime % 3 == 0) {
            layer(w, zs, 35 - (roomTime - 400) / 3, Material.WHITE_CONCRETE, true);
            w.playSound(center, Sound.BLOCK_AMETHYST_BLOCK_CHIME, 2f, 1.4f);
        }
        if (roomTime == 610) portalFrame(w, zs, true);
        if (roomTime > 610) {
            for (Player p : in) {
                if (p.getLocation().getBlock().getType() == Material.NETHER_PORTAL) move(p, at(w, EX, ISLAND_Y + 1, EZ + 30));
            }
        }
    }

    private void layer(World w, int zs, int y, Material m, boolean particles) {
        if (y < 0) return;
        for (int x = Halls.X0 - 1; x <= Halls.X0 + 32; x++) {
            for (int z = zs - 33; z <= zs; z++) {
                boolean shell = x == Halls.X0 - 1 || x == Halls.X0 + 32 || z == zs - 33 || z == zs || y == 0 || y == 35;
                if (!shell) continue;
                w.getBlockAt(x, Y + y, z).setType(m, false);
                if (particles && (x + z) % 3 == 0) w.spawnParticle(Particle.END_ROD, x + 0.5, Y + y + 0.5, z + 0.5, 1, 0.4, 0.4, 0.4, 0);
            }
        }
    }

    private void opening(World w, int zs, Material m) {
        for (int x = 12; x <= 19; x++) for (int y = 1; y <= 32; y++) w.getBlockAt(Halls.X0 + x, Y + y, zs).setType(m, false);
    }

    private void portalFrame(World w, int zs, boolean open) {
        var inner = Bukkit.createBlockData("minecraft:nether_portal[axis=x]");
        for (int x = 14; x <= 17; x++) {
            for (int y = 0; y <= 4; y++) {
                Block b = w.getBlockAt(Halls.X0 + x, Y + y, zs - 31);
                if (!open) b.setType(y == 0 ? Material.BLACK_CONCRETE : Material.AIR, false);
                else if (x == 14 || x == 17 || y == 0 || y == 4) b.setType(Material.OBSIDIAN, false);
                else b.setBlockData(inner, false);
            }
        }
    }

    // ---------- ostrov a drak ----------
    private void islandScene(World w) {
        Location center = at(w, EX, ISLAND_Y + 1, EZ);
        if (!w.isChunkLoaded(EX >> 4, EZ >> 4)) return;
        List<Player> here = near(center, 150);
        if (here.isEmpty()) {
            if (islandTime > 0) resetIsland(w);
            return;
        }
        for (Player p : here) if (p.getLocation().getY() < ISLAND_Y - 45) move(p, at(w, EX, ISLAND_Y + 2, EZ + 30));
        if (islandTime == -2) return; // drak uz byl porazen
        islandTime++;
        int t = islandTime;
        if (t == 100) {
            ghost = w.spawn(at(w, EX + 14, ISLAND_Y + 1, EZ + 14), Mannequin.class, m -> {
                m.setPersistent(false);
                m.setInvulnerable(true);
                m.setInvisible(true);
                m.setDescription(null);
                m.getEquipment().setItemInMainHand(new ItemStack(Material.END_CRYSTAL));
            });
        }
        int[][] spots = {{4, 0}, {0, 4}, {-4, 0}, {0, -4}};
        if (t > 100 && t < 340 && ghost != null && ghost.isValid()) {
            int i = Math.min(3, (t - 101) / 60);
            Location goal = at(w, EX + spots[i][0] * 2, ISLAND_Y + 1, EZ + spots[i][1] * 2);
            Vector d = goal.toVector().subtract(ghost.getLocation().toVector()).setY(0);
            if (d.length() > 0.7) {
                ghost.setRotation(ghost.getLocation().setDirection(d).getYaw(), 10);
                ghost.setVelocity(d.normalize().multiply(0.216).setY(ghost.isOnGround() && t % 15 == 0 ? 0.42 : -0.1));
            }
            if ((t - 100) % 60 == 55) {
                ghost.swingMainHand();
                EnderCrystal c = w.spawn(at(w, EX + spots[i][0], ISLAND_Y + 2, EZ + spots[i][1]), EnderCrystal.class, e -> {
                    e.setPersistent(false);
                    e.setShowingBottom(false);
                    e.setInvulnerable(true);
                });
                podium.add(c);
                w.playSound(c.getLocation(), Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 1.6f);
            }
        }
        if (t >= 360 && t < 660 && (t - 360) % 30 == 0) { // veze dostavaji krystaly
            int i = (t - 360) / 30;
            double a = i * Math.PI / 5;
            Location top = at(w, EX + (int) Math.round(Math.cos(a) * 43), ISLAND_Y + towerHeight(i) + 2, EZ + (int) Math.round(Math.sin(a) * 43));
            podium.forEach(c -> c.setBeamTarget(top));
            w.spawnParticle(Particle.EXPLOSION_EMITTER, top, 1);
            w.playSound(center, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.8f);
            w.spawn(top, EnderCrystal.class, e -> {
                e.setPersistent(false);
                e.setShowingBottom(false);
                e.getPersistentDataContainer().set(new NamespacedKey(plugin, "tower"), org.bukkit.persistence.PersistentDataType.BYTE, (byte) 1);
            });
        }
        if (t == 680) {
            podium.forEach(Entity::remove);
            podium.clear();
            w.playSound(center, Sound.ENTITY_ENDER_DRAGON_AMBIENT, 6f, 0.7f);
            dragon = w.spawn(center.clone().add(0, 30, 0), EnderDragon.class, e -> {
                e.setPersistent(false);
                e.setPodium(center);
                e.setPhase(EnderDragon.Phase.HOVER);
            });
            if (ghost != null) ghost.getEquipment().setItemInMainHand(new ItemStack(Material.FISHING_ROD));
        }
        if (t == 720 && ghost != null) {
            ghost.swingMainHand();
            w.playSound(ghost.getLocation(), Sound.ENTITY_FISHING_BOBBER_RETRIEVE, 2f, 1f);
        }
        if (t == 730 && ghost != null) ghost.remove();
        if (dragon != null && dragon.isValid() && !dragon.isDead()) Saga.steer(dragon, center, t, here);
    }

    private void resetIsland(World w) {
        if (ghost != null) ghost.remove();
        if (dragon != null) dragon.remove();
        for (EnderCrystal c : w.getEntitiesByClass(EnderCrystal.class)) {
            if (Math.abs(c.getLocation().getX() - EX) < 80 && Math.abs(c.getLocation().getZ() - EZ) < 80) c.remove();
        }
        podium.clear();
        endPortal(w, Material.AIR);
        islandTime = -1;
    }

    private void endPortal(World w, Material m) {
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                if ((x == 0 && z == 0) || x * x + z * z > 11) continue;
                w.getBlockAt(EX + x, ISLAND_Y + 1, EZ + z).setType(m, false);
            }
        }
    }

    @EventHandler
    public void dragonDeath(EntityDeathEvent e) {
        if (dragon == null || !e.getEntity().equals(dragon)) return;
        islandTime = -2;
        World w = dragon.getWorld();
        Bukkit.getScheduler().runTaskLater(plugin, () -> endPortal(w, Material.END_PORTAL), 220L);
    }

    @EventHandler
    public void portal(PlayerPortalEvent e) {
        Location from = e.getFrom();
        if (from.getY() > 0 || from.getWorld().getEnvironment() != World.Environment.NETHER) return;
        boolean island = Math.abs(from.getX() - EX) < 100 && Math.abs(from.getZ() - EZ) < 100;
        boolean room = Math.abs(from.getX() - Halls.X0) < 80 && Math.abs(from.getZ() - Halls.voidWallZ()) < 80;
        if (!island && !room && !inside(from.getBlockX(), from.getBlockZ())) return;
        e.setCancelled(true);
        World w = from.getWorld();
        if (island) Bukkit.getScheduler().runTask(plugin, () -> move(e.getPlayer(), at(w, HX, Y + 2, HZ + 2)));
    }

    // ---------- padani a konec ----------
    void spawnHalastair(World w) {
        if (halastair != null && halastair.isValid()) return;
        halastair = w.spawn(at(w, LX, Y + 1, LZ - 30), Mannequin.class, m -> {
            m.setPersistent(false);
            m.setInvulnerable(true);
            m.setImmovable(true);
            m.setDescription(null);
            m.customName(Component.text("Halastair"));
            m.setCustomNameVisible(true);
            m.setProfile(io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile()
                    .skinPatch(patch -> patch.body(net.kyori.adventure.key.Key.key("minecraft", "block/black_concrete"))).build());
        });
    }

    private void fall(Player p) {
        World w = p.getWorld();
        int t = falling.merge(p.getUniqueId(), 1, Integer::sum);
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location l = p.getLocation();
        // overworld, void, nether, void, end, void
        int[] ends = {600, 800, 1400, 1600, 2200, 2400};
        int[] columns = {0, 3, 1, 3, 2, 3};
        int phase = 0;
        while (phase < 5 && t >= ends[phase]) phase++;
        int columnZ = FZ + columns[phase] * 150;
        if (t < 2400 && Math.abs(l.getZ() - columnZ) > 75) { // dalsi usek
            p.setFallDistance(0);
            p.teleport(new Location(w, FX + 0.5, -20, columnZ + 0.5, l.getYaw(), l.getPitch()));
            p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.6f, 0.4f);
            return;
        }
        if (t >= 2400) {
            falling.remove(p.getUniqueId());
            move(p, at(w, LX, Y + 25, LZ));
            spawnHalastair(w);
            return;
        }
        Vector pull = new Vector((FX + 0.5 - l.getX()) * 0.05, -1.6, (columnZ + 0.5 - l.getZ()) * 0.05);
        if (l.getY() < -460) {
            p.setFallDistance(0);
            p.teleport(new Location(w, l.getX(), -20, l.getZ(), l.getYaw(), l.getPitch()));
        }
        p.setVelocity(pull);
        if (t % 7 == 0) {
            if (columns[phase] != 3) p.spawnParticle(r.nextBoolean() ? Particle.PORTAL : Particle.CRIMSON_SPORE, l, 200, 6, 6, 6, 0.2);
            p.sendActionBar(Component.text("##@@%%$$??!!##").decorate(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED));
        }
        if (t % 45 == 0) {
            Sound[] sounds = {Sound.AMBIENT_NETHER_WASTES_MOOD, Sound.AMBIENT_CAVE, Sound.BLOCK_PORTAL_AMBIENT, Sound.ENTITY_ENDERMAN_STARE};
            p.playSound(l, sounds[r.nextInt(sounds.length)], 1f, 0.4f + r.nextFloat());
        }
    }

    @EventHandler
    public void noFallDamage(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL && e.getCause() != EntityDamageEvent.DamageCause.FLY_INTO_WALL) return;
        Location l = e.getEntity().getLocation();
        if (e.getEntity() instanceof Player && l.getY() < 0 && inside(l.getBlockX(), l.getBlockZ())) e.setCancelled(true);
    }
}
