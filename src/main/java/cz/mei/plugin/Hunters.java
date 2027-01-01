package cz.mei.plugin;

import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.trim.TrimMaterial;
import org.bukkit.inventory.meta.trim.TrimPattern;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Jezdci na happy ghastovi v Overworldu, WaitFull a dvere na slovo Halastair. */
final class Hunters implements Listener {
    private static final UUID OWNER = new UUID(0, 4);

    private static final class Flight {
        HappyGhast ghast;
        final List<Bots.Bot> riders = new ArrayList<>();
        UUID prey;
        int age;
        boolean summoned;
    }

    private final Main plugin;
    private final List<Flight> flights = new ArrayList<>();
    private final Map<UUID, Long> next = new HashMap<>();
    private final Map<UUID, Integer> totems = new HashMap<>();
    private int ticks;
    private long nextGlitch = System.currentTimeMillis() + 2_400_000;

    Hunters(Main plugin) { this.plugin = plugin; }

    private static void armor(Mannequin m, TrimPattern[] p, TrimMaterial[] t) {
        var e = m.getEquipment();
        e.setHelmet(Bots.armor(Material.NETHERITE_HELMET, p[0], t[0]));
        e.setChestplate(Bots.armor(Material.NETHERITE_CHESTPLATE, p[1], t[1]));
        e.setLeggings(Bots.armor(Material.NETHERITE_LEGGINGS, p[2], t[2]));
        e.setBoots(Bots.armor(Material.NETHERITE_BOOTS, p[3], t[3]));
    }

    private static TrimPattern[] same(TrimPattern p) { return new TrimPattern[]{p, p, p, p}; }
    private static TrimMaterial[] same(TrimMaterial t) { return new TrimMaterial[]{t, t, t, t}; }

    void spawn(Player p) {
        Location l = p.getLocation().add(60, 45, 0);
        Flight f = new Flight();
        f.prey = p.getUniqueId();
        f.ghast = p.getWorld().spawn(l, HappyGhast.class, g -> {
            g.setPersistent(false);
            g.setAI(false);
            g.getEquipment().setItem(EquipmentSlot.BODY, new ItemStack(Material.GREEN_HARNESS));
        });
        for (int i = 0; i < 3; i++) {
            Bots.Bot b = plugin.bots.spawn(OWNER, l, Bots.Type.NORMAL, plugin.kits.get("sword"), null);
            if (b == null) break;
            armor(b.entity, same(TrimPattern.FLOW), same(TrimMaterial.EMERALD));
            b.entity.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
            f.ghast.addPassenger(b.entity);
            f.riders.add(b);
        }
        flights.add(f);
    }

    /** Asi kazdych 40 minut rozbita zprava od rozbiteho jmena. */
    private void glitch() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        nextGlitch = System.currentTimeMillis() + r.nextLong(2_000_000, 2_800_000);
        String chars = "#%&@$?!01\u2591\u2592\u2593_-=<>";
        var text = net.kyori.adventure.text.Component.text("<");
        for (int part = 0; part < 2; part++) {
            for (int i = r.nextInt(6, part == 0 ? 12 : 30); i > 0; i--) {
                var c = net.kyori.adventure.text.Component.text(String.valueOf(chars.charAt(r.nextInt(chars.length()))));
                if (r.nextInt(3) == 0) c = c.decorate(net.kyori.adventure.text.format.TextDecoration.OBFUSCATED);
                text = text.append(c);
            }
            if (part == 0) text = text.append(net.kyori.adventure.text.Component.text("> "));
        }
        Bukkit.broadcast(text);
    }

    void tick() {
        ticks++;
        if (System.currentTimeMillis() >= nextGlitch) glitch();
        if (ticks % 100 == 0 && plugin.getConfig().getBoolean("random-spawns", true)) schedule();
        Iterator<Flight> it = flights.iterator();
        while (it.hasNext()) {
            Flight f = it.next();
            Player p = Bukkit.getPlayer(f.prey);
            f.age++;
            if (!f.ghast.isValid() || f.ghast.isDead()) {
                f.riders.forEach(b -> b.mode = 2);
                it.remove();
                continue;
            }
            if (p == null || !p.getWorld().equals(f.ghast.getWorld()) || f.age > 2400) {
                f.riders.forEach(b -> b.entity.remove());
                f.ghast.remove();
                it.remove();
                continue;
            }
            var to = p.getLocation().add(0, 35, 0).toVector().subtract(f.ghast.getLocation().toVector());
            double dist = Math.hypot(to.getX(), to.getZ());
            if (to.lengthSquared() > 100) {
                Location step = f.ghast.getLocation().add(to.clone().normalize().multiply(0.3));
                step.setDirection(to);
                step.setPitch(0);
                f.ghast.teleport(step, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
            }
            if (p.getGameMode() != GameMode.SURVIVAL || dist > 45) continue;
            if (f.age % 50 == 0) {
                for (Bots.Bot b : f.riders) {
                    if (!b.entity.isValid() || !b.entity.hasLineOfSight(p)) continue;
                    var aim = p.getEyeLocation().toVector().subtract(b.entity.getEyeLocation().toVector()).normalize();
                    ThreadLocalRandom r = ThreadLocalRandom.current();
                    aim.add(new org.bukkit.util.Vector(r.nextDouble(-.08, .08), r.nextDouble(-.04, .1), r.nextDouble(-.08, .08)));
                    b.entity.launchProjectile(Arrow.class, aim.multiply(2.6));
                    b.entity.getWorld().playSound(b.entity.getLocation(), Sound.ENTITY_ARROW_SHOOT, 2f, 1f);
                }
            }
            if (!f.summoned && dist < 25) {
                f.summoned = true;
                summon(f.ghast.getLocation().add(0, -8, 0), p);
            }
        }
    }

    private void schedule() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getWorld().getEnvironment() != World.Environment.NORMAL || p.getGameMode() != GameMode.SURVIVAL) continue;
            long wait = ThreadLocalRandom.current().nextLong(1_200_000, 2_700_000); // 20 az 45 minut
            Long due = next.putIfAbsent(p.getUniqueId(), now + wait);
            if (due != null && now >= due) {
                next.put(p.getUniqueId(), now + wait);
                spawn(p);
            }
        }
    }

    private void summon(Location center, Player p) {
        center.getWorld().playSound(center, Sound.ITEM_GOAT_HORN_SOUND_3, 6f, 1f);
        List<Location> exits = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Location l = center.clone().add((i - 1) * 7, 0, 5);
            l.setYaw(0);
            l.setPitch(0);
            plugin.events.portal(l, 200);
            exits.add(l.clone().add(0.5, 0, 1.5));
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (int i = 0; i < 3; i++) {
                boolean boss = i == 0;
                Bots.Bot b = plugin.bots.spawn(OWNER, exits.get(i), Bots.Type.NORMAL,
                        plugin.kits.get(boss ? "mace" : "sword"), boss ? plugin.legends.leader("waitfull") : null);
                if (b == null) continue;
                b.mode = 2;
                b.skill = 1.0;
                b.forced = p.getUniqueId();
                var e = b.entity.getEquipment();
                e.setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
                if (boss) {
                    b.rank = "waitfull";
                    armor(b.entity, new TrimPattern[]{TrimPattern.FLOW, TrimPattern.SPIRE, TrimPattern.RIB, TrimPattern.WILD},
                            new TrimMaterial[]{TrimMaterial.GOLD, TrimMaterial.RESIN, TrimMaterial.GOLD, TrimMaterial.RESIN});
                    ItemStack mace = new ItemStack(Material.MACE);
                    mace.addUnsafeEnchantment(Enchantment.DENSITY, 5);
                    mace.addUnsafeEnchantment(Enchantment.WIND_BURST, 1);
                    mace.addUnsafeEnchantment(Enchantment.MENDING, 1);
                    mace.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
                    b.kit.items[4] = mace;
                    e.setItemInMainHand(mace);
                    b.apples = 16;
                    b.picked.add(new ItemStack(Material.WIND_CHARGE, 64));
                    b.picked.add(new ItemStack(Material.ENDER_PEARL, 16));
                    totems.put(b.entity.getUniqueId(), 19);
                } else {
                    armor(b.entity, same(TrimPattern.SILENCE), same(TrimMaterial.EMERALD));
                }
            }
        }, 100L);
    }

    @EventHandler(ignoreCancelled = true)
    public void totem(EntityResurrectEvent e) {
        Bots.Bot b = plugin.bots.bots.get(e.getEntity().getUniqueId());
        if (b == null || !totems.containsKey(b.entity.getUniqueId())) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            int left = totems.getOrDefault(b.entity.getUniqueId(), 0);
            if (!b.entity.isValid() || left <= 0) return;
            totems.put(b.entity.getUniqueId(), left - 1);
            b.stun = 20;
            b.entity.getEquipment().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            if (left == 1) flee(b);
        }, 10L);
    }

    /** Posledni totem: horn, portal, perla a pryc. */
    private void flee(Bots.Bot b) {
        Mannequin m = b.entity;
        b.stun = 100;
        m.getWorld().playSound(m.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_5, 6f, 1f);
        Location gate = m.getLocation().add(0, 0, 5);
        gate.setYaw(0);
        gate.setPitch(0);
        plugin.events.portal(gate, 100);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!m.isValid()) return;
            var dir = gate.clone().add(0.5, 1, 0.5).toVector().subtract(m.getEyeLocation().toVector()).normalize();
            m.setRotation(m.getLocation().setDirection(dir).getYaw(), 0);
            m.swingMainHand();
            m.getWorld().spawn(m.getEyeLocation(), EnderPearl.class, pe -> pe.setVelocity(dir.clone().multiply(1.2)));
        }, 20L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!m.isValid()) return;
            m.getWorld().spawnParticle(Particle.PORTAL, gate.clone().add(0, 1, 0), 80);
            m.getWorld().playSound(gate, Sound.BLOCK_PORTAL_TRAVEL, 0.3f, 1.5f);
            totems.remove(m.getUniqueId());
            plugin.bots.bots.remove(m.getUniqueId());
            m.remove();
        }, 30L);
    }

    // ---------- dvere na slovo Halastair ----------
    @EventHandler
    public void word(io.papermc.paper.event.player.AsyncChatEvent e) {
        String text = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        if (!text.equalsIgnoreCase("Halastair")) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> open(p));
    }

    private void open(Player p) {
        if (!Keepers.under(p.getLocation()) || p.getLocation().subtract(0, 0.2, 0).getBlock().getType() != Material.GOLD_BLOCK) return;
        Block feet = p.getLocation().getBlock(), start = null;
        for (int r = 1; r <= 8 && start == null; r++) {
            for (int x = -r; x <= r && start == null; x++) {
                for (int z = -r; z <= r && start == null; z++) {
                    if (feet.getRelative(x, 1, z).getType() == Material.REINFORCED_DEEPSLATE) start = feet.getRelative(x, 1, z);
                }
            }
        }
        boolean hall = start == null && Math.abs(p.getLocation().getX() - 700000) < 10
                && Math.abs(700000 - p.getLocation().getZ() - 300) < 8;
        if (hall) plugin.finale.hallDoor(p);
        if (start == null && !hall) return;
        if (start == null) start = feet;
        Set<Block> door = new HashSet<>();
        Deque<Block> queue = new ArrayDeque<>(List.of(start));
        while (!queue.isEmpty() && door.size() < 500) {
            Block b = queue.poll();
            if (b.getType() != Material.REINFORCED_DEEPSLATE || !door.add(b)) continue;
            for (var face : new org.bukkit.block.BlockFace[]{org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN,
                    org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST,
                    org.bukkit.block.BlockFace.WEST}) queue.add(b.getRelative(face));
        }
        door.forEach(b -> b.setType(Material.AIR, false));
        for (int i = 0; i < 6; i++) {
            float pitch = 0.6f + i * 0.14f;
            Bukkit.getScheduler().runTaskLater(plugin,
                    () -> p.getWorld().playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 2f, pitch), i * 5L);
        }
        p.getWorld().playSound(p.getLocation(), Sound.BLOCK_END_PORTAL_SPAWN, 0.6f, 0.5f);
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 3f, 0.6f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> door.forEach(b -> b.setType(Material.REINFORCED_DEEPSLATE, false)), 400L);
    }
}
