package cz.mei.plugin;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Ozveny zabanovanych hracu a padlych vudcu. Jen v zasnezenem obrim lese, nejde je zasahnout. */
final class Echoes {
    private static final String[] SKINS = {"Steve", "Alex", "Notch", "jeb_", "Dinnerbone", "Grumm", "Emma", "Lucas",
            "Mia", "Noah", "Lily", "Max", "Nina", "Kate", "Tom", "Anna", "Jack", "Ella", "Ryan", "Zoe"};

    private static final class Echo {
        Mannequin body;
        boolean leader;
        int timer;
        /** 0 = diva se, 1 = jde, 2 = odchazi za strom a zmizi */
        int mode;
        Vector walk = new Vector();
    }

    private final Main plugin;
    private final Map<String, Echo> visible = new HashMap<>();
    private final Map<String, Long> hiddenUntil = new HashMap<>();
    private int ticks;

    Echoes(Main plugin) { this.plugin = plugin; }

    void tick() {
        ticks++;
        if (ticks % 40 == 0) manage();
        visible.values().removeIf(e -> !e.body.isValid());
        Iterator<Map.Entry<String, Echo>> it = visible.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            if (!move(entry.getValue())) {
                entry.getValue().body.remove();
                hiddenUntil.put(entry.getKey(), System.currentTimeMillis() + ThreadLocalRandom.current().nextLong(30_000, 180_000));
                it.remove();
            }
        }
    }

    void cleanup() {
        visible.values().forEach(e -> e.body.remove());
        visible.clear();
    }

    /** Vsichni s platnym banem, plus rucne zapsani v config.yml (echoes: [..]). */
    private List<String> banned() {
        Set<String> names = new LinkedHashSet<>();
        for (OfflinePlayer p : Bukkit.getBannedPlayers()) if (p.getName() != null) names.add(p.getName());
        names.addAll(plugin.getConfig().getStringList("echoes"));
        return new ArrayList<>(names);
    }

    private void manage() {
        Set<String> wanted = new HashSet<>(banned());
        List<String> dead = plugin.legends.fallenLeaders();
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location l = p.getLocation();
            World w = p.getWorld();
            if (w.getEnvironment() != World.Environment.NETHER || l.getY() >= 0) continue;
            Landmarks.Site s = Landmarks.cell(w.getSeed(), Math.floorDiv(l.getBlockX(), Landmarks.CELL),
                    Math.floorDiv(l.getBlockZ(), Landmarks.CELL));
            if (s == null || s.type() != Landmarks.Type.FOREST || Math.hypot(l.getX() - s.x(), l.getZ() - s.z()) > 130) continue;
            for (String name : wanted) {
                if (visible.size() >= 30) break;
                appear(w, s, p, name, false);
            }
            // z padlych vudcu je videt nanejvys jeden
            if (!dead.isEmpty() && visible.values().stream().noneMatch(e -> e.leader) && ThreadLocalRandom.current().nextInt(8) == 0) {
                appear(w, s, p, dead.get(ThreadLocalRandom.current().nextInt(dead.size())), true);
            }
        }
        // odbanovani zmizi
        visible.entrySet().removeIf(en -> {
            if (en.getValue().leader || wanted.contains(en.getKey())) return false;
            en.getValue().body.remove();
            return true;
        });
    }

    private void appear(World w, Landmarks.Site s, Player p, String name, boolean leader) {
        if (visible.containsKey(name) || hiddenUntil.getOrDefault(name, 0L) > System.currentTimeMillis()) return;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        int x = s.x() + r.nextInt(-60, 61), z = s.z() + r.nextInt(-60, 61);
        if (!w.isChunkLoaded(x >> 4, z >> 4)) return;
        int y = Landmarks.Y + 1;
        while (y < Landmarks.Y + 30 && !w.getBlockAt(x, y, z).isEmpty()) y++;
        Location at = new Location(w, x + 0.5, y, z + 0.5);
        if (at.distanceSquared(p.getLocation()) < 144) return; // neobjevi se pred nosem
        Echo e = new Echo();
        e.leader = leader;
        e.body = w.spawn(at, Mannequin.class, m -> {
            m.setPersistent(false);
            m.setInvulnerable(true);
            m.setCollidable(false);
            m.setImmovable(false);
            m.setDescription(null);
            m.customName(Component.text(name, NamedTextColor.GRAY));
            m.setCustomNameVisible(true);
        });
        skin(e.body, name);
        e.timer = r.nextInt(100, 300);
        visible.put(name, e);
    }

    /** Pravy skin podle jmena; kdyz neexistuje (tlauncher), vzdy stejny nahradni podle jmena. */
    private void skin(Mannequin m, String name) {
        String backup = SKINS[Math.floorMod(name.hashCode(), SKINS.length)];
        m.setProfile(ResolvableProfile.resolvableProfile().name(backup).build());
        if (!name.matches("[A-Za-z0-9_]{1,16}")) return;
        Bukkit.createProfile(name).update().thenAccept(profile -> Bukkit.getScheduler().runTask(plugin, () -> {
            if (m.isValid() && profile.getTextures().getSkin() != null) {
                m.setProfile(ResolvableProfile.resolvableProfile().name(name).build());
            }
        }));
    }

    private boolean move(Echo e) {
        Mannequin m = e.body;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        Location l = m.getLocation();
        Player near = null;
        for (Player p : m.getWorld().getPlayers()) {
            if (near == null || p.getLocation().distanceSquared(l) < near.getLocation().distanceSquared(l)) near = p;
        }
        if (near == null || near.getLocation().distanceSquared(l) > 150 * 150) return false;
        if (--e.timer <= 0) {
            if (e.mode == 2) return false;
            // vudce nevidis dlouho, brzy odejde
            e.mode = e.leader || r.nextInt(5) == 0 ? 2 : r.nextInt(2);
            e.timer = r.nextInt(80, 240);
            double a = r.nextDouble(Math.PI * 2);
            e.walk = new Vector(Math.cos(a), 0, Math.sin(a));
            if (e.mode == 2) { // najde strom a jde za nej
                for (int tries = 0; tries < 40; tries++) {
                    Block b = l.getBlock().getRelative(r.nextInt(-12, 13), 1, r.nextInt(-12, 13));
                    if (b.getType() != Material.SPRUCE_LOG) continue;
                    Vector away = b.getLocation().add(0.5, 0, 0.5).toVector().subtract(near.getLocation().toVector()).setY(0).normalize();
                    e.walk = b.getLocation().add(away.multiply(2.5)).toVector().subtract(l.toVector()).setY(0).normalize();
                    e.timer = 70;
                    break;
                }
            }
        }
        double y = m.getVelocity().getY();
        if (l.getBlock().getType() == Material.POWDER_SNOW) y = 0.2; // nepropada se
        if (e.mode == 0) {
            Location look = l.clone().setDirection(near.getEyeLocation().toVector().subtract(m.getEyeLocation().toVector()));
            m.setRotation(look.getYaw(), look.getPitch());
            m.setVelocity(new Vector(0, y, 0));
        } else {
            m.setRotation(l.clone().setDirection(e.walk).getYaw(), 3);
            if (m.isOnGround() && l.clone().add(e.walk.clone().multiply(0.7)).getBlock().getType().isSolid()) y = 0.43;
            m.setVelocity(new Vector(e.walk.getX() * 0.216, y, e.walk.getZ() * 0.216));
        }
        return true;
    }
}
