package cz.mei.plugin;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Pokracovani po Halastairovi: pad z nebe, more, drak, hrbitov ozven, Agyl, sachy, most. */
final class Saga implements Listener {
    static final int X = 900000, Y = -492;
    // z-ove zacatky jednotlivych casti
    static final int SKY = 900000, SEA = 901000, FALL = 903000, ISLE = 905000, GRAVE = 907000,
            CHESTS = 909000, CHESS = 911000, HALL = 913000, BRIDGE = 915000, FALL2 = 918000, BLACK = 920000;

    static boolean inside(int x, int z) { return Math.abs(x - X) < 700 && z > 899000 && z < 922000; }

    private static final class Run {
        int stage, t;
        double fallen;
        Run(int stage) { this.stage = stage; }
    }

    private static final class Piece {
        Mannequin body;
        Location goal;
        Piece victim;
    }

    private final Main plugin;
    private final Map<UUID, Run> runs = new HashMap<>();
    private final Map<Integer, Mannequin> echoes = new HashMap<>();
    private final List<String[]> graveNames = new ArrayList<>();
    private final NamespacedKey rodKey;
    private Mannequin ghost;
    private EnderDragon dragon;
    private int isle = 0, ticks, graveDoor, hallDoor, lockTime = -1;
    private Bots.Bot agyl;
    private int agylState, agylTimer, agylTotems, agylHeight;
    private boolean agylGone;
    private Chess chess;
    private Mannequin chessAgyl;
    private final Deque<int[]> presses = new ArrayDeque<>();
    private Chess.Move reply;
    private int pressWait;
    private final Piece[] pieces = new Piece[64];
    private int selected = -1, lavaTime = -1;
    private boolean thinking;
    private int bridgeErased = -1;

    Saga(Main plugin) {
        this.plugin = plugin;
        rodKey = new NamespacedKey(plugin, "lightning");
    }

    // ===================== generovani =====================
    private static void set(LimitedRegion g, int x, int y, int z, Material m) {
        if (g.isInRegion(x, y, z)) g.setType(x, y, z, m);
    }

    static void build(LimitedRegion g, int cx, int cz) {
        for (int x = cx * 16; x < cx * 16 + 16; x++) {
            for (int z = cz * 16; z < cz * 16 + 16; z++) {
                set(g, x, -512, z, Material.BEDROCK);
                int dx = x - X;
                if (z < SEA - 100) continue; // pad z nebe: prazdno
                if (z < SEA + 700) sea(g, x, dx, z, z - SEA);
                else if (z < ISLE - 500) continue;
                else if (z < ISLE + 500) island(g, x, dx, z, z - ISLE);
                else if (z < CHESTS - 300) hallway(g, x, dx, z, GRAVE - z, 500, 100, true);
                else if (z < CHESS - 300) chestRoom(g, x, dx, z, CHESTS - z);
                else if (z < HALL - 300) chessRoom(g, x, dx, z, CHESS - z);
                else if (z < BRIDGE - 100) hallway(g, x, dx, z, HALL - z, 500, 24, false);
                else if (z >= BLACK - 600 && Math.abs(dx) <= 500 && Math.abs(z - BLACK) <= 500) {
                    set(g, x, Y, z, Material.BLACK_CONCRETE);
                    if (Math.abs(dx) == 500 || Math.abs(z - BLACK) == 500)
                        for (int y = 1; y < 90; y++) set(g, x, Y + y, z, Material.BLACK_CONCRETE);
                }
            }
        }
        int z0 = cz * 16;
        if (z0 >= BRIDGE - 16 && z0 <= BRIDGE + 2100 && Math.abs(cx * 16 - X) < 80) {
            for (int z = z0; z < z0 + 16; z++) {
                int d = z - BRIDGE;
                if (d < 0 || d > 2000) continue;
                for (int w = -3; w <= 3; w++) set(g, bridgeX(d) + w, bridgeY(d), z, bridgeBlock(d, w));
            }
        }
    }

    private static int bridgeX(int d) {
        double fade = Math.min(1, Math.min(d, 2000 - d) / 80.0);
        return X + (int) Math.round(Math.sin(d / 70.0) * 22 * Math.max(0, fade));
    }

    private static int bridgeY(int d) {
        double fade = Math.min(1, Math.min(d, 2000 - d) / 80.0);
        return Y + (int) Math.round(Math.sin(d / 110.0) * 14 * Math.max(0, fade));
    }

    private static Material bridgeBlock(int d, int w) {
        if (Math.abs(w) == 3) return Material.PURPLE_STAINED_GLASS;
        return (d / 4 + w + 8) % 3 == 0 ? Material.LIGHT_BLUE_STAINED_GLASS : Material.BLUE_STAINED_GLASS;
    }

    private static final int HOLE = 560;

    private static void sea(LimitedRegion g, int x, int dx, int z, int d) {
        if (Math.abs(dx) > 64 || d < -40 || d > 620) return;
        boolean rim = Math.abs(dx) > 60 || d < -36 || d > 616;
        double r = Math.hypot(dx, d - HOLE);
        if (r <= 30) return; // dira do prazdna
        set(g, x, -511, z, Material.OBSIDIAN);
        for (int y = -510; y <= Y - 50; y++) set(g, x, y, z, Material.OBSIDIAN);
        for (int y = Y - 49; y <= Y; y++) set(g, x, y, z, rim ? Material.OBSIDIAN : Material.WATER);
        // zlate bloky ukazuji cestu
        if (d >= 0 && d <= HOLE - 32 && d % 15 == 0 && dx == (int) Math.round(Math.sin(d / 90.0) * 30 * Math.min(1, (HOLE - d) / 150.0)))
            set(g, x, Y - 50, z, Material.GOLD_BLOCK);
    }

    private static void island(LimitedRegion g, int x, int dx, int z, int dz) {
        set(g, x, -511, z, Material.BLACK_CONCRETE);
        double r = Math.hypot(dx, dz);
        if (r < 60) {
            for (int y = -450 - (int) ((60 - r) / 3); y <= -450; y++) set(g, x, y, z, Material.END_STONE);
            if (r < 58 && Math.floorMod((int) (r / 4) + (int) (Math.atan2(dz, dx) * 8), 3) == 0) set(g, x, -450, z, Material.END_STONE_BRICKS);
        }
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI / 4;
            double d = Math.hypot(dx - Math.cos(a) * 40, dz - Math.sin(a) * 40);
            if (d <= 3.4) for (int y = -449; y <= -425 + i * 2; y++) set(g, x, y, z, y % 7 == 0 ? Material.CRYING_OBSIDIAN : Material.OBSIDIAN);
        }
        if (r <= 4.4) {
            set(g, x, -450, z, Material.BEDROCK);
            if (r > 3.4) set(g, x, -449, z, Material.BEDROCK);
        }
    }

    /** Ozdobena sin: s = vzdalenost od vstupu na sever, half = polovina sirky. */
    private static void hallway(LimitedRegion g, int x, int dx, int z, int s, int length, int half, boolean graves) {
        for (int y = -511; y < Y; y++) set(g, x, y, z, Material.DEEPSLATE);
        int a = Math.abs(dx);
        if (a > half + 4 || s < -16 || s > length + 40) return;
        boolean side = a > half || s < -12;
        set(g, x, Y, z, a <= 5 ? Material.RED_CONCRETE : a == 6 ? Material.GOLD_BLOCK
                : (x / 4 + z / 4) % 2 == 0 ? Material.SMOOTH_SANDSTONE : Material.CUT_SANDSTONE);
        for (int y = 1; y <= 62; y++) {
            Material m = null;
            if (side) m = Math.floorMod(s, 12) < 3 ? Material.QUARTZ_PILLAR : y % 20 == 0 ? Material.GOLD_BLOCK : Material.SMOOTH_SANDSTONE;
            else if (y > 56) m = (Math.floorMod(s, 20) < 2 || Math.floorMod(dx, 20) < 2) ? Material.STRIPPED_BIRCH_WOOD : Material.STRIPPED_SPRUCE_WOOD;
            if (y == 56 && Math.floorMod(s, 20) == 10 && Math.floorMod(dx, 20) == 10) m = Material.SEA_LANTERN;
            if (s >= length && s <= length + 2) { // koncova brana, dvere 12x30
                if (a <= 6 && y <= 30) m = s == length + 1 ? Material.REINFORCED_DEEPSLATE : null;
                else if (a <= 12 && y <= 38) m = a == 8 || y == 33 ? Material.GOLD_BLOCK : Material.QUARTZ_BRICKS;
                else m = Material.SMOOTH_SANDSTONE;
            }
            if (m != null) set(g, x, Y + y, z, m);
        }
        if (!graves && dx == 0 && s == length - 3) set(g, x, Y, z, Material.GOLD_BLOCK);
        if (graves && a >= 12 && a <= 93 && s >= 20 && s <= 492) {
            int lx = (a - 12) % 9, ls = (s - 20) % 21;
            if (lx <= 2 && ls <= 4) set(g, x, Y + 1, z, Material.POLISHED_BLACKSTONE_SLAB);
            if (lx == 1 && ls == 6) {
                set(g, x, Y + 1, z, Material.CHISELED_POLISHED_BLACKSTONE);
                set(g, x, Y + 2, z, Material.POLISHED_BLACKSTONE_WALL);
            }
        }
        if (graves && s == -6 && dx == 9) set(g, x, Y + 1, z, Material.BLACK_SHULKER_BOX);
    }

    private static final int[] CHEST_X = {-12, -6, 0, 6, 12};

    private static void chestRoom(LimitedRegion g, int x, int dx, int z, int s) {
        for (int y = -511; y < Y; y++) set(g, x, y, z, Material.DEEPSLATE);
        int a = Math.abs(dx);
        boolean room = a <= 20 && s >= -2 && s <= 30, corridor = a <= 4 && s > 30 && s <= 70;
        if (a > 24 || s < -6 || s > 74) return;
        set(g, x, Y, z, a <= 2 ? Material.RED_CONCRETE : Material.CUT_SANDSTONE);
        for (int y = 1; y <= 14; y++) {
            boolean air = (room && a < 20 && s > -2 && s < 30 && y < 12) || (corridor && y < 7);
            boolean door = s >= 30 && s <= 31 && a <= 3 && y <= 6;
            if (door) set(g, x, Y + y, z, Material.REINFORCED_DEEPSLATE);
            else if (!air) set(g, x, Y + y, z, y == 12 && s % 8 == 4 && dx % 8 == 4 ? Material.SEA_LANTERN
                    : Math.floorMod(x + z, 9) == 0 ? Material.QUARTZ_PILLAR : Material.SMOOTH_SANDSTONE);
        }
        if (dx == 0 && s == 69) set(g, x, Y + 1, z, Material.STONE_BRICKS);
        if (dx == 0 && s == 68) set(g, x, Y + 1, z, Material.AIR);
    }

    // sachy: deska 40x40 (pole 5x5), na obou stranach plosina s tlacitky 8x8
    private static final int BOARD_S = 22, THEIR_S = 68;

    private static void chessRoom(LimitedRegion g, int x, int dx, int z, int s) {
        for (int y = -511; y < Y; y++) set(g, x, y, z, Material.DEEPSLATE);
        int a = Math.abs(dx);
        if (a > 34 || s < -6 || s > 90) return;
        boolean shell = a > 30 || s < -2 || s > 86;
        boolean board = dx >= -20 && dx < 20 && s >= BOARD_S && s < BOARD_S + 40;
        Material floor = board ? ((Math.floorDiv(dx + 20, 5) + (s - BOARD_S) / 5) % 2 == 0 ? Material.BLACK_CONCRETE : Material.WHITE_CONCRETE)
                : dx >= -21 && dx <= 20 && s >= BOARD_S - 1 && s <= BOARD_S + 40 ? Material.GOLD_BLOCK : Material.SMOOTH_SANDSTONE;
        set(g, x, Y, z, floor);
        for (int y = 1; y <= 34; y++) {
            if (shell) set(g, x, Y + y, z, Math.floorMod(s, 9) < 2 && a > 30 ? Material.QUARTZ_PILLAR : Material.SMOOTH_SANDSTONE);
            else if (y >= 30) set(g, x, Y + y, z, y == 30 ? (s % 9 == 4 && dx % 9 == 0 ? Material.SHROOMLIGHT : Material.AIR)
                    : Material.RED_NETHER_BRICKS);
        }
        platform(g, x, dx, z, s, 0, "north");
        platform(g, x, dx, z, s, THEIR_S - 1, "south");
    }

    private static void platform(LimitedRegion g, int x, int dx, int z, int s, int from, String facing) {
        int p = s - from;
        if (p < 0 || p > 17 || Math.abs(dx) > 10) return;
        for (int y = 1; y <= 3; y++) set(g, x, Y + y, z, Material.SMOOTH_SANDSTONE);
        if (dx < -8 || dx > 7 || p < 1 || p > 16) return;
        set(g, x, Y + 3, z, ((dx + 8) / 2 + (p - 1) / 2) % 2 == 0 ? Material.BLACK_CONCRETE : Material.WHITE_CONCRETE);
        if ((dx + 8) % 2 == 0 && (p - 1) % 2 == 0 && g.isInRegion(x, Y + 4, z))
            g.setBlockData(x, Y + 4, z, Bukkit.createBlockData("minecraft:stone_button[face=floor,facing=" + facing + "]"));
    }

    // ===================== spolecne =====================
    private static World nether() {
        return Bukkit.getWorlds().stream().filter(w -> w.getEnvironment() == World.Environment.NETHER).findFirst().orElse(null);
    }

    private static Location at(World w, double dx, double y, double z) { return new Location(w, X + dx + 0.5, y, z + 0.5, 180, 0); }

    private void go(Player p, int stage, Location to) {
        runs.put(p.getUniqueId(), new Run(stage));
        p.setFallDistance(0);
        p.teleport(to);
    }

    private List<Player> area(World w, int z, int back, int ahead) {
        return w.getPlayers().stream().filter(p -> p.getGameMode() != GameMode.SPECTATOR && p.getLocation().getY() < 0
                && Math.abs(p.getX() - X) < 600 && p.getZ() > z - ahead && p.getZ() < z + back).toList();
    }

    private Mannequin figure(Location at, Component name) {
        return at.getWorld().spawn(at, Mannequin.class, m -> {
            m.setPersistent(false);
            m.setInvulnerable(true);
            m.setCollidable(false);
            m.setImmovable(true);
            m.setDescription(null);
            if (name != null) {
                m.customName(name);
                m.setCustomNameVisible(true);
            }
        });
    }

    private static void skinTexture(Mannequin m, String block) {
        m.setProfile(ResolvableProfile.resolvableProfile()
                .skinPatch(patch -> patch.body(net.kyori.adventure.key.Key.key("minecraft", block))).build());
    }

    private void face(LivingEntity m, List<Player> players) {
        Player near = null;
        for (Player p : players) if (near == null || p.getLocation().distanceSquared(m.getLocation()) < near.getLocation().distanceSquared(m.getLocation())) near = p;
        if (near == null) return;
        Location look = m.getLocation().setDirection(near.getEyeLocation().toVector().subtract(m.getEyeLocation().toVector()));
        m.setRotation(look.getYaw(), look.getPitch());
    }

    private static void door(World w, int zz, int half, int height, boolean open) {
        for (int x = -half; x <= half; x++)
            for (int y = 1; y <= height; y++)
                w.getBlockAt(X + x, Y + y, zz).setType(open ? Material.AIR : Material.REINFORCED_DEEPSLATE, false);
    }

    /** Drak krouzi kolem pilirů a obcas nalitne na hrace. */
    static void steer(EnderDragon d, Location center, int t, List<Player> players) {
        double a = t * 0.025;
        Location goal = center.clone().add(Math.cos(a) * 36, 20, Math.sin(a) * 36);
        Player prey = players.isEmpty() ? null : players.get((t / 300) % players.size());
        boolean dive = prey != null && t % 300 > 190;
        if (dive) goal = prey.getLocation().add(0, 1, 0);
        Vector step = goal.toVector().subtract(d.getLocation().toVector());
        double speed = dive ? 1.1 : 0.9;
        if (step.length() > speed) step.normalize().multiply(speed);
        Location next = d.getLocation().add(step);
        next.setY(Math.min(next.getY(), center.getY() + 30));
        next.setDirection(step.lengthSquared() > 0.001 ? step : new Vector(0, 0, 1));
        next.setYaw(next.getYaw() + 180);
        next.setPitch(0);
        d.teleport(next);
        if (dive && t % 10 == 0 && prey.getLocation().distanceSquared(d.getLocation()) < 36) {
            prey.damage(10, d);
            prey.setVelocity(new Vector(step.getX(), 0.8, step.getZ()));
        }
    }

    // ===================== hlavni smycka =====================
    void tick() {
        World w = nether();
        if (w == null || w.getMinHeight() > -512) return;
        ticks++;
        for (Player p : w.getPlayers()) {
            if (p.getY() > 0 || !inside(p.getLocation().getBlockX(), p.getLocation().getBlockZ())) continue;
            Run r = runs.computeIfAbsent(p.getUniqueId(), k -> new Run(0));
            r.t++;
            player(w, p, r);
            // za Agylovymi dvermi mistnost s truhlami, za dvermi Forge most
            if (r.stage == 5 && Math.abs(p.getX() - X) < 8 && p.getZ() < GRAVE - 503) {
                go(p, 7, at(w, 0, Y + 1, CHESTS - 12));
            } else if (r.stage == 8 && Math.abs(p.getX() - X) < 8 && p.getZ() < HALL - 503 && p.getZ() > HALL - 560) {
                go(p, 9, new Location(w, X + 0.5, Y + 1, BRIDGE + 1.5, 0, 0));
            }
        }
        dragonScene(w);
        graveyard(w);
        chests(w);
        chessTick(w);
        bridge(w);
        if (hallDoor > 0 && --hallDoor == 0) door(w, HALL - 501, 6, 30, false);
    }

    private void fallStep(Player p, Run r, int columnZ) {
        if (p.getY() < -470) {
            p.setFallDistance(0);
            p.teleport(new Location(p.getWorld(), X + 0.5, -40, columnZ + 0.5, p.getLocation().getYaw(), p.getLocation().getPitch()));
        }
        p.setVelocity(new Vector((X + 0.5 - p.getX()) * 0.05, -1.6, (columnZ + 0.5 - p.getZ()) * 0.05));
        r.fallen += 1.6;
        if (p.isGliding()) p.setGliding(false);
    }

    private void player(World w, Player p, Run r) {
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        switch (r.stage) {
            case 1 -> { // pad z nebe 2000 bloku, zluta zare
                fallStep(p, r, SKY);
                if (r.t % 2 == 0) p.spawnParticle(Particle.DUST, p.getLocation(), 250, 14, 14, 14, new Particle.DustOptions(Color.YELLOW, 4f));
                if (r.fallen >= 2000) go(p, 2, at(w, 0, Y + 1, SEA - 4));
            }
            case 2 -> { // more: prsi; dira vede dolu
                if (r.t % 2 == 0) p.spawnParticle(Particle.FALLING_WATER, p.getLocation().add(0, 8, 0), 120, 9, 2, 9);
                if (r.t % 80 == 0) p.playSound(p.getLocation(), Sound.WEATHER_RAIN_ABOVE, 0.7f, 1f);
                double hole = Math.hypot(p.getX() - X, p.getZ() - (SEA + HOLE));
                if (hole < 60 && r.t % 4 == 0) p.spawnParticle(Particle.DUST, p.getLocation().add(0, 6, 0), 200, 20, 8, 20, new Particle.DustOptions(Color.BLUE, 4f));
                if (hole < 30 && p.getY() < Y - 1) go(p, 3, at(w, 0, -40, FALL));
            }
            case 3 -> { // 5 minut prazdnem
                fallStep(p, r, FALL);
                if (r.t < 400 && r.t % 3 == 0) {
                    NamedTextColor[] colors = {NamedTextColor.BLACK, NamedTextColor.WHITE, NamedTextColor.RED, NamedTextColor.AQUA, NamedTextColor.GREEN, NamedTextColor.LIGHT_PURPLE};
                    p.showTitle(net.kyori.adventure.title.Title.title(
                            Component.text("█".repeat(60), colors[rnd.nextInt(colors.length)]), Component.empty(),
                            net.kyori.adventure.title.Title.Times.times(java.time.Duration.ZERO, java.time.Duration.ofMillis(150), java.time.Duration.ZERO)));
                }
                if (r.t >= 6000) go(p, 4, at(w, 0, -446, ISLE + 30));
            }
            case 4 -> { if (p.getY() < -480) go(p, 4, at(w, 0, -446, ISLE + 30));
                else if (isle == 2 && p.getLocation().getBlock().getType() == Material.END_PORTAL) go(p, 5, at(w, 0, Y + 1, GRAVE + 6)); }
            case 9 -> { // most: kdo skoci, pada
                if (r.t % 3 == 0) p.spawnParticle(Particle.DUST, p.getLocation(), 250, 16, 10, 16, new Particle.DustOptions(Color.LIME, 4f));
                if (p.getZ() > BRIDGE && p.getY() < Y - 26) go(p, 10, at(w, 0, -40, FALL2));
            }
            case 10 -> {
                fallStep(p, r, FALL2);
                if (r.t % 200 < 20 && r.t % 4 == 0) p.sendActionBar(Component.text("@#%&$!?@#%&").decorate(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED));
                if (r.t >= 6000) go(p, 11, at(w, 0, Y + 2, BLACK));
            }
            default -> {}
        }
    }

    // ===================== drak na druhem ostrove =====================
    private void dragonScene(World w) {
        Location center = at(w, 0, -449, ISLE);
        if (!w.isChunkLoaded(X >> 4, ISLE >> 4)) return;
        List<Player> here = area(w, ISLE, 120, 120);
        if (here.isEmpty()) {
            if (isle != 0) {
                if (dragon != null) dragon.remove();
                if (ghost != null) ghost.remove();
                w.getEntitiesByClass(EnderCrystal.class).stream().filter(c -> Math.abs(c.getZ() - ISLE) < 90).forEach(Entity::remove);
                endPortal(w, Material.AIR);
                isle = 0;
            }
            return;
        }
        if (isle == 0) {
            isle = 1;
            runs.values().forEach(r -> { if (r.stage == 4) r.t = 0; });
            ghost = figure(at(w, 10, -449, ISLE + 10), null);
            ghost.setInvisible(true);
            ghost.getEquipment().setItemInMainHand(new ItemStack(Material.END_CRYSTAL));
            int[][] spots = {{4, 0}, {0, 4}, {-4, 0}, {0, -4}};
            for (int i = 0; i < 4; i++) {
                int[] s = spots[i];
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    if (!ghost.isValid()) return;
                    ghost.teleport(at(w, s[0] * 1.5, -449, ISLE + s[1] * 1.5));
                    ghost.swingMainHand();
                    w.spawn(at(w, s[0], -448, ISLE + s[1]), EnderCrystal.class, c -> { c.setPersistent(false); c.setShowingBottom(false); });
                }, 60L + i * 40L);
            }
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                for (int i = 0; i < 8; i++) {
                    double a = i * Math.PI / 4;
                    w.spawn(at(w, Math.round(Math.cos(a) * 40), -424 + i * 2, ISLE + (int) Math.round(Math.sin(a) * 40)), EnderCrystal.class,
                            c -> c.setPersistent(false));
                }
                dragon = w.spawn(center.clone().add(0, 25, 0), EnderDragon.class, d -> {
                    d.setPersistent(false);
                    d.setPodium(center);
                    d.setPhase(EnderDragon.Phase.HOVER);
                });
                w.playSound(center, Sound.ENTITY_ENDER_DRAGON_GROWL, 6f, 1f);
                ghost.getEquipment().setItemInMainHand(new ItemStack(Material.FISHING_ROD));
                ghost.swingMainHand();
                Bukkit.getScheduler().runTaskLater(plugin, ghost::remove, 30L);
            }, 260L);
        }
        if (dragon != null && dragon.isValid() && !dragon.isDead()) steer(dragon, center, ticks, here);
    }

    private void endPortal(World w, Material m) {
        for (int x = -3; x <= 3; x++)
            for (int z = -3; z <= 3; z++)
                if (x * x + z * z <= 11) w.getBlockAt(X + x, -449, ISLE + z).setType(m, false);
    }

    @EventHandler
    public void death(EntityDeathEvent e) {
        if (dragon != null && e.getEntity().equals(dragon)) {
            isle = 2;
            World w = dragon.getWorld();
            Bukkit.getScheduler().runTaskLater(plugin, () -> endPortal(w, Material.END_PORTAL), 220L);
        }
    }

    @EventHandler
    public void portal(PlayerPortalEvent e) {
        Location f = e.getFrom();
        if (f.getY() < 0 && inside(f.getBlockX(), f.getBlockZ())) e.setCancelled(true);
    }

    // ===================== hrbitov ozven a Agyl =====================
    private void names() {
        if (!graveNames.isEmpty()) return;
        Set<String> used = new HashSet<>();
        List<String[]> important = new ArrayList<>();
        List<String> wanted = new ArrayList<>(List.of("VroTitan", "BloodThrone", "TheThroneTitan", "MatyCZ", "DAVIDSTUDIOS7",
                "DANIELSTUDIOS99", "matyasko", "Dream", "japenix_", "___T___"));
        for (OfflinePlayer p : Bukkit.getBannedPlayers()) if (p.getName() != null) wanted.add(p.getName());
        for (String n : wanted) if (used.add(n.toLowerCase().replaceAll("[^a-z]", "") + "|" + n.toLowerCase())) important.add(new String[]{n, "p"});
        String[] a = {"Ka", "Vo", "Mi", "Ta", "Lu", "Re", "Zo", "Ny", "Bre", "Dro", "Fe", "Gra", "Hy", "Jo", "Ly", "Mo", "Pa", "Qui", "Sa", "Tri", "Ve", "Wi", "Xa", "Yo", "Cro"};
        String[] b = {"lvin", "rek", "nda", "sko", "mir", "tix", "ven", "ron", "zek", "lda", "pek", "drik", "vik", "nox", "mo", "bert", "ska", "lia", "don"};
        Random r = new Random(14);
        List<String[]> all = new ArrayList<>();
        for (String x : a) for (String y : b) all.add(new String[]{x + y, "p"});
        Collections.shuffle(all, r);
        all = new ArrayList<>(all.subList(0, 400 - Math.min(400, important.size())));
        for (int i = 0; i < all.size(); i++) {
            if (i % 5 == 1) all.get(i)[1] = "n";
            if (i % 5 == 3) all.get(i)[1] = "k";
            if (i % 2 == 0) all.get(i)[0] += new String[]{"_", "CZ", "PvP", "YT", "_mc"}[r.nextInt(5)];
        }
        graveNames.addAll(all);
        if (!important.isEmpty()) graveNames.add(0, important.remove(0));
        for (String[] n : important) graveNames.add(r.nextInt(graveNames.size() + 1), n);
    }

    private Location grave(World w, int i) {
        int side = i % 2 == 0 ? 1 : -1, n = i / 2, col = n % 9, row = n / 9;
        return at(w, side * (13 + col * 9), Y + 1.5, GRAVE - (20 + row * 21 + 2));
    }

    private void graveyard(World w) {
        if (ticks % 5 != 0 || !w.isChunkLoaded(X >> 4, (GRAVE - 480) >> 4) && !w.isChunkLoaded(X >> 4, GRAVE >> 4)) return;
        List<Player> here = area(w, GRAVE, 30, 540);
        if (here.isEmpty()) {
            echoes.values().forEach(Entity::remove);
            echoes.clear();
            if (agyl != null) plugin.bots.remove(agyl.name);
            agyl = null;
            agylGone = false;
            return;
        }
        if (w.getBlockAt(X + 9, Y + 1, GRAVE + 6).getState() instanceof org.bukkit.block.ShulkerBox box && box.getInventory().isEmpty()) {
            for (int i = 0; i < 27; i++) box.getInventory().setItem(i, new ItemStack(Material.TOTEM_OF_UNDYING));
        }
        names();
        for (int i = 0; i < Math.min(400, graveNames.size()); i++) {
            Location l = grave(w, i);
            boolean near = here.stream().anyMatch(p -> p.getLocation().distanceSquared(l) < 45 * 45);
            Mannequin m = echoes.get(i);
            if (near && (m == null || !m.isValid()) && w.isChunkLoaded(l.getBlockX() >> 4, l.getBlockZ() >> 4)) {
                String[] n = graveNames.get(i);
                m = figure(l, Component.text(n[0], NamedTextColor.GRAY));
                if (n[1].equals("p")) m.setProfile(ResolvableProfile.resolvableProfile().name(n[0].length() > 16 ? n[0].substring(0, 16) : n[0]).build());
                else skinTexture(m, "block/black_concrete");
                echoes.put(i, m);
            } else if (!near && m != null) {
                m.remove();
                echoes.remove(i);
            }
            if (near && m != null) face(m, here);
        }
        if (graveDoor > 0) {
            graveDoor -= 5;
            if (graveDoor <= 0) door(w, GRAVE - 501, 6, 30, false);
        }
        if (agyl == null && !agylGone && w.isChunkLoaded(X >> 4, (GRAVE - 485) >> 4)
                && here.stream().anyMatch(p -> p.getZ() < GRAVE - 420)) spawnAgyl(w);
    }

    private void spawnAgyl(World w) {
        agyl = plugin.bots.spawn(UUID.randomUUID(), at(w, 0, Y + 1, GRAVE - 485), Bots.Type.NORMAL, plugin.kits.get("sword"), "Agyl");
        if (agyl == null) return;
        agyl.mode = 3;
        agyl.apples = 0;
        agyl.entity.setInvulnerable(true);
        agyl.entity.setImmovable(true);
        agyl.entity.setProfile(ResolvableProfile.resolvableProfile().name("Herobrine").build());
        var eq = agyl.entity.getEquipment();
        eq.setHelmet(new ItemStack(Material.NETHERITE_HELMET));
        eq.setChestplate(new ItemStack(Material.NETHERITE_CHESTPLATE));
        eq.setLeggings(new ItemStack(Material.NETHERITE_LEGGINGS));
        eq.setBoots(new ItemStack(Material.NETHERITE_BOOTS));
        eq.setItemInMainHand(mace());
        eq.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        agylState = 0;
        agylTimer = 0;
        agylTotems = 10;
        agyl.stun = 40;
    }

    private static ItemStack mace() {
        ItemStack m = new ItemStack(Material.MACE);
        m.addUnsafeEnchantment(Enchantment.WIND_BURST, 1);
        m.addUnsafeEnchantment(Enchantment.DENSITY, 5);
        m.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
        m.addUnsafeEnchantment(Enchantment.MENDING, 1);
        return m;
    }

    /** Agyl ma vlastni rozum: rika se kazdy tick. */
    private void agylTick(World w) {
        if (agyl == null || !agyl.entity.isValid()) return;
        Mannequin m = agyl.entity;
        agyl.stun = 3;
        List<Player> here = area(w, GRAVE, 30, 540).stream()
                .filter(p -> p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE).toList();
        if (here.isEmpty()) return;
        Player t = here.stream().min(Comparator.comparingDouble(p -> p.getLocation().distanceSquared(m.getLocation()))).get();
        face(m, here);
        agylTimer++;
        double dist = t.getLocation().distance(m.getLocation());
        ThreadLocalRandom r = ThreadLocalRandom.current();
        switch (agylState) {
            case 0 -> { // ceka, az nekdo prijde na 10 bloku
                if (dist < 11) { agylState = 1; agylTimer = 0; }
            }
            case 1 -> {
                if (agylTimer == 200) Bukkit.broadcast(Component.text("<Halastair> Agyle. Zabij je vsechny ale nesmis popnout 10 totemu."));
                Material[] shown = {Material.SPLASH_POTION};
                if (agylTimer == 400 || agylTimer == 420 || agylTimer == 440) {
                    m.getEquipment().setItemInMainHand(new ItemStack(shown[0]));
                    m.setRotation(m.getLocation().getYaw(), -90);
                    m.swingMainHand();
                    w.playSound(m.getLocation(), Sound.ENTITY_SPLASH_POTION_BREAK, 2f, 1f);
                    PotionEffectType type = agylTimer == 400 ? PotionEffectType.STRENGTH : agylTimer == 420 ? PotionEffectType.SPEED : PotionEffectType.FIRE_RESISTANCE;
                    m.addPotionEffect(new PotionEffect(type, 20 * 600, 1));
                }
                if (agylTimer > 470) {
                    m.setInvulnerable(false);
                    m.setImmovable(false);
                    m.getEquipment().setItemInMainHand(mace());
                    agylState = 2;
                    agylTimer = 0;
                }
            }
            case 2 -> { // na zemi mecem, pak vyskok
                m.getEquipment().setItemInMainHand(new ItemStack(Material.NETHERITE_SWORD));
                Vector d = t.getLocation().toVector().subtract(m.getLocation().toVector()).setY(0);
                if (d.lengthSquared() > 4) m.setVelocity(d.normalize().multiply(0.281).setY(m.getVelocity().getY()));
                if (dist < 3.4 && agylTimer % 11 == 0) { m.swingMainHand(); t.damage(11, m); }
                if (agylTimer > r.nextInt(30, 80)) {
                    int[] heights = {10, 20, 40};
                    agylHeight = heights[r.nextInt(3)];
                    agylState = 3;
                    agylTimer = 0;
                    t = here.get(r.nextInt(here.size()));
                    m.getEquipment().setItemInMainHand(mace());
                    w.playSound(m.getLocation(), Sound.ENTITY_WIND_CHARGE_WIND_BURST, 2f, 1f);
                    w.spawnParticle(Particle.GUST_EMITTER_SMALL, m.getLocation(), 1);
                }
            }
            case 3 -> {
                Vector d = t.getLocation().toVector().subtract(m.getLocation().toVector());
                boolean rising = agylTimer < agylHeight / 1.6 + 2;
                Vector h = d.clone().setY(0).multiply(0.15);
                if (rising) m.setVelocity(h.setY(1.6));
                else m.setVelocity(d.lengthSquared() > 0.1 ? d.normalize().multiply(1.8) : new Vector(0, -1, 0));
                if (!rising && (m.getLocation().distanceSquared(t.getLocation()) < 12 || agylTimer > 120)) {
                    m.swingMainHand();
                    t.damage(10 + agylHeight * 0.8, m);
                    w.playSound(t.getLocation(), Sound.ITEM_MACE_SMASH_GROUND_HEAVY, 2f, 1f);
                    m.setVelocity(new Vector(0, 1.1, 0));
                    if (r.nextInt(3) == 0) w.spawn(m.getEyeLocation(), EnderPearl.class, pe -> pe.setVelocity(new Vector(r.nextDouble(-1, 1), 0.4, r.nextDouble(-1, 1))));
                    agylState = 2;
                    agylTimer = 0;
                }
            }
            default -> { // utika
                m.setVelocity(new Vector(0, 0.9, -0.4));
                if (agylTimer == 25) {
                    m.getEquipment().setItemInMainHand(new ItemStack(Material.FISHING_ROD));
                    m.swingMainHand();
                }
                if (agylTimer > 45) {
                    plugin.bots.remove(agyl.name);
                    agyl = null;
                    agylGone = true;
                    for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 10f, 1f);
                    door(w, GRAVE - 501, 6, 30, true);
                    graveDoor = 400;
                }
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void resurrect(EntityResurrectEvent e) {
        if (e.getEntity() instanceof Player p && p.getY() < 0 && lavaTime >= 0 && inside(p.getLocation().getBlockX(), p.getLocation().getBlockZ())) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> p.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 9600, 0)), 2L);
        }
        if (agyl == null || !e.getEntity().equals(agyl.entity)) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (agyl == null) return;
            agylTotems--;
            if (agylTotems <= 3) agyl.entity.getEquipment().setHelmet(null);
            if (agylTotems > 0) agyl.entity.getEquipment().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            else { agylState = 4; agylTimer = 0; agyl.entity.setInvulnerable(true); }
        }, 2L);
    }

    // ===================== inventory check =====================
    private void lock(World w, boolean closed) {
        for (int x : CHEST_X)
            for (int i = 0; i < 2; i++) w.getBlockAt(X + x + i, Y + 2, CHESTS - 2 - 1).setType(closed ? Material.OBSIDIAN : Material.AIR, false);
    }

    private void placeChests(World w) {
        for (int x : CHEST_X) {
            for (int i = 0; i < 2; i++) {
                Block b = w.getBlockAt(X + x + i, Y + 1, CHESTS - 3);
                if (b.getType() == Material.CHEST) continue;
                b.setBlockData(Bukkit.createBlockData("minecraft:chest[facing=north,type=" + (i == 0 ? "left" : "right") + "]"), false);
            }
        }
    }

    private void chests(World w) {
        if (ticks % 20 != 0 || !w.isChunkLoaded(X >> 4, (CHESTS - 3) >> 4)) return;
        List<Player> room = area(w, CHESTS, 2, 30);
        if (lockTime >= 0 && ++lockTime == 60) { // minutu po navratu z lavy: dal
            for (Player p : room) go(p, 8, at(w, 0, Y + 1, HALL - 4));
            lockTime = -1;
        }
        if (room.isEmpty() || lockTime >= 0) return;
        placeChests(w);
        boolean clean = room.stream().filter(p -> !p.isOp()).allMatch(p -> {
            for (ItemStack it : p.getInventory().getContents())
                if (it != null && !it.getType().isAir()) return false;
            return true;
        });
        if (clean && w.getBlockAt(X, Y + 1, CHESTS - 30).getType() == Material.REINFORCED_DEEPSLATE) {
            room.forEach(Player::closeInventory);
            lock(w, true);
            for (int s = 30; s <= 31; s++) door(w, CHESTS - s, 3, 6, true);
        }
        w.getBlockAt(X, Y + 1, CHESTS - 68).setType(Material.STONE_BUTTON, false);
    }

    private void backFromLava(Player p) {
        World w = p.getWorld();
        go(p, 7, at(w, 0, Y + 1, CHESTS - 12));
        w.getChunkAtAsync(at(w, 0, Y, CHESTS - 3)).thenAccept(c -> {
            lock(w, false);
            lockTime = 0;
        });
    }

    // ===================== sachy =====================
    private Location square(World w, int sq) {
        return new Location(w, X - 20 + (sq % 8) * 5 + 2.5, Y + 1, CHESS - (BOARD_S + (sq / 8) * 5 + 2) + 0.5, sq / 8 < 4 ? 180 : 0, 0);
    }

    private void setupBoard(World w) {
        for (Piece p : pieces) if (p != null) p.body.remove();
        Arrays.fill(pieces, null);
        chess = new Chess();
        selected = -1;
        thinking = false;
        lavaTime = -1;
        if (chessAgyl != null) chessAgyl.remove();
        presses.clear();
        reply = null;
        chessAgyl = figure(at(w, 0, Y + 4, CHESS - (THEIR_S + 7)), Component.text("Agyl"));
        chessAgyl.setProfile(ResolvableProfile.resolvableProfile().name("Herobrine").build());
        chessAgyl.setRotation(0, 10);
        chessAgyl.getEquipment().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        for (int x = -30; x <= 30; x++)
            for (int z = CHESS - 86; z <= CHESS + 2; z++)
                for (int y = 4; y <= 25; y++) if (w.getBlockAt(X + x, Y + y, z).getType() == Material.LAVA) w.getBlockAt(X + x, Y + y, z).setType(Material.AIR, false);
        String[][] skins = {{"block/white_concrete", "block/quartz_block_side", "block/birch_planks", "block/diorite", "block/amethyst_block", "block/gold_block"},
                {"block/black_concrete", "block/polished_blackstone", "block/dark_oak_planks", "block/deepslate_tiles", "block/crying_obsidian", "block/netherite_block"}};
        for (int i = 0; i < 64; i++) {
            int v = chess.board[i];
            if (v == 0) continue;
            Piece p = new Piece();
            p.body = figure(square(w, i), null);
            skinTexture(p.body, skins[v > 0 ? 0 : 1][Math.abs(v) - 1]);
            if (Math.abs(v) == 6) p.body.getEquipment().setHelmet(new ItemStack(Material.GOLDEN_HELMET));
            p.body.getEquipment().setItemInMainHand(new ItemStack(Material.STONE_SWORD));
            pieces[i] = p;
        }
    }

    private void chessTick(World w) {
        if (!w.isChunkLoaded(X >> 4, (CHESS - 42) >> 4)) return;
        List<Player> here = area(w, CHESS, 6, 88);
        if (here.isEmpty()) return;
        if (chess == null || pieces[0] != null && !pieces[0].body.isValid()) setupBoard(w);
        for (Piece p : pieces) {
            if (p == null || p.goal == null) continue;
            Vector d = p.goal.toVector().subtract(p.body.getLocation().toVector());
            if (d.length() > 0.25) {
                Location next = p.body.getLocation().add(d.normalize().multiply(0.216));
                next.setDirection(d);
                p.body.teleport(next);
                continue;
            }
            p.goal = null;
            if (p.victim != null) {
                p.body.swingMainHand();
                p.victim.body.remove();
                p.victim = null;
                Bukkit.broadcast(Component.text("was slain"));
                Bukkit.broadcast(Component.text("left the game", NamedTextColor.YELLOW));
            }
        }
        agylPresses(w);
        if (lavaTime >= 0) lava(w, here);
    }

    /** Agyl dojde k tlacitku figurky, zmackne ho, dojde na cilove a zmackne i to. */
    private void agylPresses(World w) {
        if (reply == null || chessAgyl == null || !chessAgyl.isValid()) return;
        int[] next = presses.peek();
        if (next == null) {
            move(w, reply);
            reply = null;
            thinking = false;
            if (chess.legal().isEmpty()) startLava();
            return;
        }
        Location goal = at(w, next[0], Y + 4, CHESS - next[1]);
        Location now = chessAgyl.getLocation();
        Vector d = goal.toVector().subtract(now.toVector()).setY(0);
        if (d.length() > 0.5) {
            Location step = now.add(d.clone().normalize().multiply(0.216));
            step.setDirection(d);
            step.setPitch(15);
            chessAgyl.teleport(step);
            return;
        }
        if (pressWait == 0) {
            chessAgyl.setRotation(now.getYaw(), 80);
            chessAgyl.swingMainHand();
            w.playSound(goal, Sound.BLOCK_STONE_BUTTON_CLICK_ON, 2f, 1f);
        }
        if (++pressWait > 12) {
            presses.poll();
            pressWait = 0;
        }
    }

    private int[] button(int sq) {
        return new int[]{-8 + (sq % 8) * 2, THEIR_S + (sq / 8) * 2};
    }

    private void move(World w, Chess.Move m) {
        Piece mover = pieces[m.from()], victim = pieces[m.to()];
        if (m.special() == 1) {
            int sq = m.to() + (chess.white ? -8 : 8);
            victim = pieces[sq];
            pieces[sq] = null;
        }
        if (m.special() == 2) {
            int from = m.to() > m.from() ? m.from() + 3 : m.from() - 4, to = (m.from() + m.to()) / 2;
            pieces[to] = pieces[from];
            pieces[from] = null;
            if (pieces[to] != null) pieces[to].goal = square(w, to);
        }
        pieces[m.to()] = mover;
        pieces[m.from()] = null;
        chess.apply(m);
        if (mover != null) {
            mover.goal = square(w, m.to());
            mover.victim = victim;
            if (Math.abs(chess.board[m.to()]) == 5) skinTexture(mover.body, chess.board[m.to()] > 0 ? "block/amethyst_block" : "block/crying_obsidian");
        }
        w.playSound(square(w, m.to()), Sound.BLOCK_STONE_PLACE, 2f, 0.8f);
    }

    @EventHandler
    public void button(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null || e.getAction() != Action.RIGHT_CLICK_BLOCK || b.getType() != Material.STONE_BUTTON || b.getY() >= 0
                || !inside(b.getX(), b.getZ())) return;
        World w = b.getWorld();
        if (Math.abs(b.getZ() - (CHESTS - 68)) < 2) { // vsichni na sachy
            setupBoard(w);
            for (Player p : area(w, CHESTS, 4, 74)) {
                go(p, 6, at(w, 0, Y + 5, CHESS - 9));
                p.getInventory().addItem(new ItemStack(Material.TOTEM_OF_UNDYING));
            }
            return;
        }
        int dx = b.getX() - X + 8, s = CHESS - b.getZ() - 1;
        if (b.getY() != Y + 4 || dx < 0 || dx > 15 || s < 0 || s > 15 || chess == null || thinking || !chess.white || lavaTime >= 0) return;
        int sq = (s / 2) * 8 + dx / 2;
        if (selected < 0 || chess.board[sq] > 0) {
            selected = chess.board[sq] > 0 ? sq : -1;
            if (selected >= 0) e.getPlayer().sendActionBar(Component.text("Vybrano: " + name(sq) + ". Zmackni cilove pole."));
            return;
        }
        int from = selected;
        selected = -1;
        Chess.Move move = chess.legal().stream().filter(m -> m.from() == from && m.to() == sq).findFirst().orElse(null);
        if (move == null) {
            e.getPlayer().sendActionBar(Component.text("Takhle tahnout nejde."));
            return;
        }
        move(w, move);
        if (chess.legal().isEmpty()) {
            if (chess.inCheck(false)) Bukkit.broadcast(Component.text("<Agyl> ..."));
            startLava();
            return;
        }
        thinking = true;
        Chess copy = chess.copy(), current = chess;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Chess.Move answer = copy.best();
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (chess != current || answer == null) return;
                presses.clear();
                presses.add(button(answer.from()));
                presses.add(button(answer.to()));
                pressWait = 0;
                reply = answer;
            }, 30L);
        });
    }

    private static String name(int sq) { return "" + (char) ('a' + sq % 8) + (sq / 8 + 1); }

    private void startLava() {
        lavaTime = 0;
        thinking = false;
    }

    /** 20 s po matu se shora spousti lava; uniknout lze dirou v zadni zdi plosiny. */
    private void lava(World w, List<Player> here) {
        lavaTime++;
        if (lavaTime == 1) for (int x = -1; x <= 1; x++) for (int y = 4; y <= 6; y++) w.getBlockAt(X + x, Y + y, CHESS + 3).setType(Material.AIR, false);
        int step = (lavaTime - 400) / 60;
        if (lavaTime >= 400 && (lavaTime - 400) % 60 == 0 && step <= 21) {
            for (int x = -30; x <= 30; x++) for (int z = CHESS - 86; z <= CHESS + 2; z++) {
                Block b = w.getBlockAt(X + x, Y + 25 - step, z);
                if (b.isEmpty()) b.setType(Material.LAVA, false);
            }
        }
        for (Player p : here) if (p.getZ() > CHESS + 2.6) backFromLava(p);
    }

    // ===================== dvere Forge a most =====================
    @EventHandler
    public void chat(AsyncChatEvent e) {
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        if (!text.equals("14") && !text.equalsIgnoreCase("Forge")) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (text.equals("14")) halastair(p);
            else if (p.getY() < 0 && p.getLocation().subtract(0, 0.2, 0).getBlock().getType() == Material.GOLD_BLOCK
                    && Math.abs(p.getX() - X) < 8 && Math.abs(p.getZ() - (HALL - 497)) < 5) {
                door(p.getWorld(), HALL - 501, 6, 30, true);
                p.getWorld().playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 3f, 0.6f);
                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 3f, 0.6f);
                hallDoor = 400;
            }
        });
    }

    private void halastair(Player p) {
        Mannequin h = plugin.finale.halastair;
        if (h == null || !h.isValid() || !h.getWorld().equals(p.getWorld()) || p.getLocation().distanceSquared(h.getLocation()) > 1600) return;
        Vector to = h.getEyeLocation().toVector().subtract(p.getEyeLocation().toVector()).normalize();
        if (p.getEyeLocation().getDirection().dot(to) < 0.96) return;
        Location spot = h.getLocation();
        spot.getWorld().strikeLightningEffect(spot);
        h.remove();
        Bukkit.getScheduler().runTaskLater(plugin, () -> plugin.finale.spawnHalastair(spot.getWorld()), 1200L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline()) go(p, 1, at(spot.getWorld(), 0, -40, SKY));
        }, 300L);
    }

    private void bridge(World w) {
        List<Player> on = w.getPlayers().stream().filter(p -> runs.containsKey(p.getUniqueId()) && runs.get(p.getUniqueId()).stage == 8
                && p.getZ() > BRIDGE && p.getY() < 0).toList();
        on.forEach(p -> runs.put(p.getUniqueId(), new Run(9)));
        List<Player> all = w.getPlayers().stream().filter(p -> runs.containsKey(p.getUniqueId()) && runs.get(p.getUniqueId()).stage == 9).toList();
        if (bridgeErased < 0 && !all.isEmpty() && all.stream().allMatch(p -> p.getZ() > BRIDGE + 1978)) bridgeErased = 0;
        if (bridgeErased >= 0 && bridgeErased < 1980) {
            for (int i = 0; i < 2 && bridgeErased < 1980; i++, bridgeErased++) slice(w, 1979 - bridgeErased, false);
        }
    }

    private void slice(World w, int d, boolean build) {
        if (!w.isChunkLoaded(bridgeX(d) >> 4, (BRIDGE + d) >> 4)) return;
        for (int x = -3; x <= 3; x++) w.getBlockAt(bridgeX(d) + x, bridgeY(d), BRIDGE + d).setType(build ? bridgeBlock(d, x) : Material.AIR, false);
    }

    // ===================== zakazy, resety, test =====================
    private boolean noRockets(Player p) {
        Run r = runs.get(p.getUniqueId());
        return r != null && p.getY() < 0 && inside(p.getLocation().getBlockX(), p.getLocation().getBlockZ());
    }

    @EventHandler
    public void boost(PlayerElytraBoostEvent e) {
        if (noRockets(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler
    public void pearl(PlayerTeleportEvent e) {
        Run r = runs.get(e.getPlayer().getUniqueId());
        if (e.getCause() == PlayerTeleportEvent.TeleportCause.ENDER_PEARL && r != null && e.getFrom().getY() < 0
                && (r.stage == 1 || r.stage == 3 || r.stage == 10)) e.setCancelled(true);
    }

    void resetAgyl() {
        if (agyl != null) plugin.bots.remove(agyl.name);
        agyl = null;
        agylGone = false;
    }

    void resetChess() {
        World w = nether();
        if (w != null) setupBoard(w);
    }

    void resetBridge() {
        World w = nether();
        if (w == null) return;
        bridgeErased = -1;
        for (int d = 0; d <= 2000; d++) {
            int dd = d;
            w.getChunkAtAsync(bridgeX(d) >> 4, (BRIDGE + d) >> 4).thenAccept(c -> slice(w, dd, true));
        }
    }

    void test(Player p, int part) {
        World w = nether();
        if (w == null) return;
        Location[] to = {at(w, 0, -40, SKY), at(w, 0, Y + 1, SEA - 4), at(w, 0, -446, ISLE + 30), at(w, 0, Y + 1, GRAVE - 400),
                at(w, 0, Y + 1, CHESTS - 12), at(w, 0, Y + 4, CHESS - 9), at(w, 0, Y + 1, HALL - 480)};
        int[] stage = {1, 2, 4, 5, 7, 6, 8};
        w.getChunkAtAsync(to[part]).thenAccept(c -> go(p, stage[part], to[part]));
    }

    void cleanup() {
        echoes.values().forEach(Entity::remove);
        for (Piece p : pieces) if (p != null) p.body.remove();
        if (chessAgyl != null) chessAgyl.remove();
        if (ghost != null) ghost.remove();
        if (dragon != null) dragon.remove();
    }

    void fastTick() {
        World w = nether();
        if (w != null && agyl != null) agylTick(w);
    }

    // ===================== nastroje z menu =====================
    ItemStack rod(UUID target, String name, boolean repeat) {
        ItemStack it = new ItemStack(Material.FISHING_ROD);
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("Blesk: " + name + (repeat ? " (5 s)" : " (1x)"), NamedTextColor.GOLD));
        m.addEnchant(Enchantment.VANISHING_CURSE, 1, true);
        m.getPersistentDataContainer().set(rodKey, PersistentDataType.STRING, target + ";" + repeat);
        it.setItemMeta(m);
        return it;
    }

    @EventHandler
    public void useRod(org.bukkit.event.player.PlayerFishEvent e) {
        if (e.getHand() == null || e.getState() == org.bukkit.event.player.PlayerFishEvent.State.FISHING
                || e.getState() == org.bukkit.event.player.PlayerFishEvent.State.BITE) return;
        ItemStack it = e.getPlayer().getInventory().getItem(e.getHand());
        if (it == null || !it.hasItemMeta() || !e.getPlayer().isOp()) return;
        String d = it.getItemMeta().getPersistentDataContainer().get(rodKey, PersistentDataType.STRING);
        if (d == null) return;
        UUID id = UUID.fromString(d.split(";")[0]);
        int count = d.endsWith("true") ? 10 : 1;
        for (int i = 0; i < count; i++) {
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                Player target = Bukkit.getPlayer(id);
                if (target != null) target.getWorld().strikeLightning(target.getLocation());
            }, i * 10L);
        }
    }
}
