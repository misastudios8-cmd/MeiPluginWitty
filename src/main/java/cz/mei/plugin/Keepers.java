package cz.mei.plugin;

import io.papermc.paper.entity.TeleportFlag;
import io.papermc.paper.registry.RegistryAccess;
import io.papermc.paper.registry.RegistryKey;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Chest;
import org.bukkit.entity.*;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ArmorMeta;
import org.bukkit.inventory.meta.trim.ArmorTrim;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class Keepers {
    static final UUID OWNER = new UUID(0, 1);
    private static final String[] NAMES = {"CondemnedOyster", "SoulWarden", "Keeper_07", "Trapped_Ash", "GraveKeeper", "Hollowsoul",
            "TrappedEcho13", "DuskKeeper", "Soulbound_", "Mourner4", "NightTomb", "AshenSoul", "Keeper_Vex", "Forsaken99", "soul_lantern", "Buried_1"};

    enum Role { KING, GUARD, DOOR, WORKER }

    static final class Team {
        final String key;
        final Location center;
        final List<Bots.Bot> members = new ArrayList<>();
        /** 0 = klid, 1 = poplach, 2 = boj */
        int state, timer, calm;
        Bots.Bot spotter;
        Team(String key, Location center) { this.key = key; this.center = center; }
    }

    static final class Brain {
        Role role;
        Team team;
        String id;
        Location home;
        final List<Location> points = new ArrayList<>();
        int point, wait;
        Entity seat;
        Block open;
    }

    private static final class Rider {
        HappyGhast ghast;
        final List<Bots.Bot> crew = new ArrayList<>();
        Vector dir;
    }

    private final Main plugin;
    private final Map<String, Team> teams = new HashMap<>();
    private final Set<String> dead = new HashSet<>();
    private final List<Rider> riders = new ArrayList<>();
    private final Map<UUID, Location> last = new HashMap<>();
    private final Map<UUID, Double> flown = new HashMap<>();
    private int ticks;

    Keepers(Main plugin) { this.plugin = plugin; }

    static boolean under(Location l) {
        return l.getWorld().getEnvironment() == World.Environment.NETHER && l.getY() < 0;
    }

    static boolean eligible(Player p) {
        return !p.isDead() && under(p.getLocation())
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
    }

    Player nearest(Location l, double range) {
        Player best = null;
        double bd = range * range;
        for (Player p : l.getWorld().getPlayers()) {
            if (!eligible(p)) continue;
            double d = p.getLocation().distanceSquared(l);
            if (d < bd) { best = p; bd = d; }
        }
        return best;
    }

    // ---------- spawn ----------
    private ItemStack trimmed(Material m, String piece, String pattern, String material) {
        var patterns = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_PATTERN);
        var materials = RegistryAccess.registryAccess().getRegistry(RegistryKey.TRIM_MATERIAL);
        TrimPattern p = patterns.get(NamespacedKey.minecraft(plugin.getConfig().getString("keeper.trim." + piece + ".pattern", pattern)));
        TrimMaterial t = materials.get(NamespacedKey.minecraft(plugin.getConfig().getString("keeper.trim." + piece + ".material", material)));
        return Bots.armor(m, t == null ? null : p, t);
    }

    private final Set<String> used = new HashSet<>();

    /** Temne jmeno, ktere jeste nikdo nemel. */
    private String darkName() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        String n;
        do {
            n = NAMES[r.nextInt(NAMES.length)];
            if (used.contains(n) || plugin.legends.isFallen(n)) n = n.replaceAll("[0-9_]+$", "") + "_" + r.nextInt(2, 9999);
        } while (plugin.legends.isFallen(n) || !used.add(n));
        return n;
    }

    private Bots.Bot create(Location l, String name) {
        Bots.Bot b = plugin.bots.spawn(OWNER, l, Bots.Type.NORMAL, plugin.kits.get("soulkeeper"), name);
        if (b == null) return null;
        b.apples = 8;
        var e = b.entity.getEquipment();
        e.setHelmet(trimmed(Material.NETHERITE_HELMET, "helmet", "eye", "emerald"));
        e.setChestplate(trimmed(Material.NETHERITE_CHESTPLATE, "chestplate", "tide", "emerald"));
        e.setLeggings(trimmed(Material.NETHERITE_LEGGINGS, "leggings", "tide", "netherite"));
        e.setBoots(trimmed(Material.NETHERITE_BOOTS, "boots", "silence", "netherite"));
        String texture = plugin.getConfig().getString("skin-textures.KEEPER", "");
        if (texture.isEmpty()) b.entity.setProfile(io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile()
                .skinPatch(patch -> patch.body(net.kyori.adventure.key.Key.key("minecraft", "block/black_concrete")))
                .build());
        if (!texture.isEmpty()) b.entity.setProfile(io.papermc.paper.datacomponent.item.ResolvableProfile.resolvableProfile()
                .addProperty(new com.destroystokyo.paper.profile.ProfileProperty("textures", texture)).build());
        return b;
    }

    private void member(Team team, Role role, int index, double x, double y, double z, float yaw, double[]... route) {
        String id = team.key + ":" + index;
        if (dead.contains(id)) return;
        Location l = team.center.clone().add(x, y, z);
        l.setYaw(yaw);
        Bots.Bot b = create(l, role == Role.KING ? plugin.legends.leader("oath") : darkName());
        if (b == null) return;
        if (role == Role.KING) b.rank = "oath";
        Brain br = new Brain();
        br.role = role;
        br.team = team;
        br.id = id;
        br.home = l;
        for (double[] p : route) br.points.add(team.center.clone().add(p[0], p[1], p[2]));
        b.entity.setRotation(yaw, 0);
        b.entity.getEquipment().setItemInOffHand(new ItemStack(role == Role.KING ? Material.TOTEM_OF_UNDYING : Material.SHIELD));
        if (role == Role.KING) {
            ArmorStand seat = l.getWorld().spawn(l.clone().add(0, -0.4, 0), ArmorStand.class, s -> {
                s.setPersistent(false);
                s.setInvisible(true);
                s.setMarker(true);
            });
            seat.addPassenger(b.entity);
            br.seat = seat;
        }
        b.brain = br;
        team.members.add(b);
    }

    private void populate(Landmarks.Site s, World w) {
        String key = s.x() + "," + s.z();
        Team t = new Team(key, new Location(w, s.x() + 0.5, Landmarks.Y + 1, s.z() + 0.5));
        teams.put(key, t);
        switch (s.type()) {
            case RESPITE -> {
                member(t, Role.KING, 0, 0, 1.4, -27, 0);
                for (int i = 0; i < 5; i++) {
                    member(t, Role.GUARD, 1 + i, -4, 0, -22 + i * 3, -90);
                    member(t, Role.GUARD, 6 + i, 4, 0, -22 + i * 3, 90);
                }
                member(t, Role.DOOR, 11, -3, 0, 12, 0);
                member(t, Role.DOOR, 12, 3, 0, 12, 0);
                member(t, Role.WORKER, 13, -6, 0, -4, 90, new double[]{-7, 0, -4}, new double[]{-7, 0, 0}, new double[]{-7, 0, 4});
                member(t, Role.WORKER, 14, 6, 0, 4, -90, new double[]{7, 0, 4}, new double[]{7, 0, 0}, new double[]{7, 0, -4});
                member(t, Role.WORKER, 15, -14, 0, 30, 0, new double[]{-14, 0, -20}, new double[]{-14, 0, 30});
                member(t, Role.WORKER, 16, 13, 0, 0, 0, new double[]{13, 0, 30}, new double[]{13, 0, -25});
            }
            case CITADEL -> {
                member(t, Role.DOOR, 0, -3, 0, 16, 0);
                member(t, Role.DOOR, 1, 3, 0, 16, 0);
                member(t, Role.WORKER, 2, -4, 0, -16, 180, new double[]{-4, 0, -17}, new double[]{-4, 0, -2});
                member(t, Role.WORKER, 3, 4, 0, -16, 180, new double[]{4, 0, -17}, new double[]{4, 0, 8});
                member(t, Role.WORKER, 4, 2, 0, -10, 180, new double[]{2, 0, -17}, new double[]{2, 0, 8});
            }
            case TOMB -> {
                member(t, Role.DOOR, 0, -3, 0, 14, 0);
                member(t, Role.DOOR, 1, 3, 0, 14, 0);
                member(t, Role.WORKER, 2, 0, 0, -10, 0, new double[]{0, 0, -28}, new double[]{0, 0, 6});
            }
            default -> {}
        }
    }

    // ---------- tick ----------
    void tick() {
        ticks++;
        if (ticks % 20 == 0) manage();
        for (Team t : teams.values()) if (t.state == 1) alarm(t);
        tickRiders();
    }

    private void manage() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!under(p.getLocation())) { last.remove(p.getUniqueId()); continue; }
            World w = p.getWorld();
            Location prev = last.put(p.getUniqueId(), p.getLocation());
            if (prev != null && prev.getWorld().equals(w)) {
                double d = Math.hypot(p.getX() - prev.getX(), p.getZ() - prev.getZ());
                double total = flown.getOrDefault(p.getUniqueId(), 0.0) + (d < 100 ? d : 0);
                if (total >= plugin.getConfig().getInt("keeper.ghast-every-blocks", 5000)) {
                    spawnRider(p);
                    total = 0;
                }
                flown.put(p.getUniqueId(), total);
            }
            if (Saga.inside(p.getLocation().getBlockX(), p.getLocation().getBlockZ())) { last.remove(p.getUniqueId()); continue; }
            if (Finale.inside(p.getLocation().getBlockX(), p.getLocation().getBlockZ())) continue;
            if (Halls.inside(p.getLocation().getBlockX(), p.getLocation().getBlockZ())) {
                halls(p);
                continue;
            }
            Landmarks.Site s = Landmarks.cell(w.getSeed(), Math.floorDiv(p.getLocation().getBlockX(), Landmarks.CELL),
                    Math.floorDiv(p.getLocation().getBlockZ(), Landmarks.CELL));
            if (s != null && !teams.containsKey(s.x() + "," + s.z())
                    && Math.hypot(p.getX() - s.x(), p.getZ() - s.z()) < 110 && w.isChunkLoaded(s.x() >> 4, s.z() >> 4)) {
                populate(s, w);
            }
        }
        Iterator<Team> it = teams.values().iterator();
        while (it.hasNext()) {
            Team t = it.next();
            boolean near = t.center.getWorld().getPlayers().stream()
                    .anyMatch(p -> p.getLocation().distanceSquared(t.center) < 170 * 170);
            t.calm = t.state == 2 && nearest(t.center, 70) == null ? t.calm + 1 : 0;
            if (!near || t.calm > 30) {
                for (Bots.Bot b : t.members) discard(b);
                it.remove();
            }
        }
    }

    /** V nekterych mistnostech chodeb stoji dva Soul Keeperi. */
    private void halls(Player p) {
        World w = p.getWorld();
        int pi = Math.floorDiv(p.getLocation().getBlockX(), 32), pj = Math.floorDiv(p.getLocation().getBlockZ(), 32);
        for (int i = pi - 2; i <= pi + 2; i++) {
            for (int j = pj - 2; j <= pj + 2; j++) {
                String key = "hall:" + i + ":" + j;
                if ((i == pi && j == pj) || teams.containsKey(key) || !Halls.hasKeepers(w.getSeed(), i, j)
                        || !w.isChunkLoaded(i * 2, j * 2)) continue;
                Team t = new Team(key, new Location(w, i * 32 + 16.5, Landmarks.Y + 1, j * 32 + 16.5));
                teams.put(key, t);
                member(t, Role.DOOR, 0, -3, 0, 0, -90);
                member(t, Role.DOOR, 1, 3, 0, 0, 90);
            }
        }
    }

    private void discard(Bots.Bot b) {
        if (b.brain != null && b.brain.seat != null) b.brain.seat.remove();
        b.entity.remove();
    }

    void cleanup() {
        teams.values().forEach(t -> t.members.forEach(this::discard));
        teams.clear();
        riders.forEach(r -> r.ghast.remove());
        riders.clear();
    }

    void died(Bots.Bot b) {
        if (b.brain == null) return;
        dead.add(b.brain.id);
        if (!b.rank.isEmpty()) {
            String id = b.brain.id;
            Bukkit.getScheduler().runTaskLater(plugin, () -> dead.remove(id), 12000L);
        }
        if (b.brain.seat != null) b.brain.seat.remove();
        b.brain.team.members.remove(b);
    }

    /** Spusti poplach (keeper nekoho uvidel nebo dostal ranu). */
    void provoke(Bots.Bot b) {
        if (b.brain == null || b.brain.team.state != 0) return;
        Team t = b.brain.team;
        t.state = 1;
        t.timer = 0;
        t.spotter = b;
    }

    private void stand(Bots.Bot b) {
        if (b.brain.seat != null) {
            b.entity.leaveVehicle();
            b.brain.seat.remove();
            b.brain.seat = null;
        }
        closeChest(b.brain);
    }

    private void drink(Bots.Bot b, Material m) {
        b.entity.getEquipment().setItemInMainHand(new ItemStack(m));
        b.entity.getWorld().playSound(b.entity.getLocation(),
                m == Material.POTION ? Sound.ENTITY_GENERIC_DRINK : Sound.ENTITY_GENERIC_EAT, 1f, 1f);
    }

    private void buff(Bots.Bot b, PotionEffectType type) {
        b.entity.addPotionEffect(new PotionEffect(type, 20 * 120, type == PotionEffectType.SPEED ? 1 : 0));
    }

    private void alarm(Team t) {
        int n = t.timer++;
        Bots.Bot s = t.spotter;
        boolean alive = s != null && s.entity.isValid() && !s.entity.isDead();
        if (alive) {
            if (n == 0) stand(s);
            if (n < 64 && n % 8 == 0) drink(s, Material.POTION);
            if (n == 32) buff(s, PotionEffectType.SPEED);
            if (n == 64) {
                buff(s, PotionEffectType.STRENGTH);
                s.entity.getEquipment().setItemInMainHand(new ItemStack(Material.GOAT_HORN));
                Vector back = s.entity.getLocation().getDirection().setY(0).normalize().multiply(-0.35);
                s.entity.setVelocity(back.setY(0.2));
            }
        }
        if (n == 74) {
            Sound[] horns = {Sound.ITEM_GOAT_HORN_SOUND_0, Sound.ITEM_GOAT_HORN_SOUND_1, Sound.ITEM_GOAT_HORN_SOUND_2,
                    Sound.ITEM_GOAT_HORN_SOUND_3, Sound.ITEM_GOAT_HORN_SOUND_4, Sound.ITEM_GOAT_HORN_SOUND_5};
            t.center.getWorld().playSound(alive ? s.entity.getLocation() : t.center,
                    horns[ThreadLocalRandom.current().nextInt(horns.length)], 6f, 1f);
        }
        for (Bots.Bot b : t.members) {
            if (n == 80) stand(b);
            if (n >= 80 && n < 112 && n % 8 == 0) drink(b, Material.POTION);
            if (n == 112) { buff(b, PotionEffectType.SPEED); buff(b, PotionEffectType.STRENGTH); }
            if (n >= 112 && n < 144 && n % 8 == 0) drink(b, Material.GOLDEN_APPLE);
            if (n == 144) {
                b.entity.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 0));
                b.entity.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
                b.entity.getEquipment().setItemInMainHand(b.kit.items[4]);
            }
        }
        if (n >= 164) t.state = 2;
    }

    /** Klidovy zivot. Vola se z Bots.tick, dokud tym nebojuje. */
    void idle(Bots.Bot b) {
        Brain br = b.brain;
        Mannequin m = b.entity;
        if (br.team.state != 0) return;
        if ((b.age % 10) == 0) {
            Player p = nearest(m.getLocation(), 20);
            if (p != null && m.hasLineOfSight(p)) { provoke(b); return; }
        }
        if (br.role != Role.WORKER || br.points.isEmpty()) return;
        if (br.wait > 0) {
            if (--br.wait == 30) openChest(br, m);
            if (br.wait == 25 || br.wait == 12) m.swingMainHand();
            if (br.wait == 0) {
                closeChest(br);
                br.point = (br.point + 1) % br.points.size();
            }
            return;
        }
        Vector d = br.points.get(br.point).toVector().subtract(m.getLocation().toVector()).setY(0);
        if (d.length() < 0.8) { br.wait = 60; return; }
        Location look = m.getLocation().setDirection(d);
        m.setRotation(look.getYaw(), 0);
        m.setBodyYaw(look.getYaw());
        d.normalize().multiply(0.216);
        m.setVelocity(new Vector(d.getX(), m.getVelocity().getY(), d.getZ()));
    }

    private void openChest(Brain br, Mannequin m) {
        Block c = m.getLocation().getBlock();
        for (int[] o : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
            Block n = c.getRelative(o[0], 0, o[1]);
            if (n.getState() instanceof Chest chest) {
                chest.open();
                br.open = n;
                m.setRotation(o[0] == 1 ? -90 : o[0] == -1 ? 90 : o[1] == 1 ? 0 : 180, 30);
                return;
            }
        }
    }

    private void closeChest(Brain br) {
        if (br.open != null && br.open.getState() instanceof Chest chest) chest.close();
        br.open = null;
    }

    // ---------- happy ghast ----------
    void spawnRider(Player p) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location l = p.getLocation();
        Vector dir = l.getDirection().setY(0).normalize();
        l.add(dir.clone().multiply(60)).setY(Landmarks.Y + 45);
        Material[] harness = {Material.BLACK_HARNESS, Material.BLACK_HARNESS, Material.GREEN_HARNESS, Material.RED_HARNESS};
        HappyGhast g = p.getWorld().spawn(l, HappyGhast.class, h -> {
            h.setPersistent(false);
            h.setAI(false);
            h.getEquipment().setItem(EquipmentSlot.BODY, new ItemStack(harness[r.nextInt(harness.length)]));
        });
        Rider rider = new Rider();
        for (int i = 0; i < 4; i++) {
            Bots.Bot b = create(l, darkName());
            if (b == null) break;
            g.addPassenger(b.entity);
            rider.crew.add(b);
        }
        if (rider.crew.isEmpty()) { g.remove(); return; }
        rider.ghast = g;
        rider.dir = new Vector(-dir.getZ(), 0, dir.getX());
        riders.add(rider);
    }

    private void tickRiders() {
        Iterator<Rider> it = riders.iterator();
        while (it.hasNext()) {
            Rider r = it.next();
            boolean watched = r.ghast.getWorld().getPlayers().stream()
                    .anyMatch(p -> p.getLocation().distanceSquared(r.ghast.getLocation()) < 300 * 300);
            if (!watched) {
                r.ghast.remove();
                r.crew.forEach(b -> b.entity.remove());
                it.remove();
            } else if (!r.ghast.isValid() || r.ghast.isDead()) {
                Team t = new Team("rider" + r.ghast.getUniqueId(), r.ghast.getLocation());
                t.state = 2;
                for (Bots.Bot b : r.crew) { // seskocili: ted bojuji
                    if (!b.entity.isValid() || b.entity.isDead()) continue;
                    Brain br = new Brain();
                    br.role = Role.GUARD;
                    br.team = t;
                    br.id = t.key + b.entity.getUniqueId();
                    b.brain = br;
                    t.members.add(b);
                }
                teams.put(t.key, t);
                it.remove();
            } else {
                if (ticks % 200 == 0) r.dir.rotateAroundY(ThreadLocalRandom.current().nextDouble(-1, 1));
                Location next = r.ghast.getLocation().add(r.dir.clone().multiply(0.25));
                next.setDirection(r.dir);
                r.ghast.teleport(next, TeleportFlag.EntityState.RETAIN_PASSENGERS);
            }
        }
    }
}
