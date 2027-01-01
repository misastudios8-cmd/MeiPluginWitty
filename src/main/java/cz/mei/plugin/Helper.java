package cz.mei.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityResurrectEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffectType;
import java.util.*;

/** Horn na pomocnika, moby utocici na boty a zakaz spawnu v kralovstvich. */
final class Helper implements Listener {
    private static final class Ally {
        Bots.Bot bot;
        int totems = 4; // plus jeden v ruce
        ItemStack[] armor;
    }

    private final Main plugin;
    private final NamespacedKey key;
    private final List<Ally> allies = new ArrayList<>();
    private int ticks;

    Helper(Main plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "helper");
    }

    void giveHorn(Player p, String name, boolean friendly, UUID target) {
        ItemStack it = new ItemStack(Material.GOAT_HORN);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text((friendly ? "Pomocnik: " : "Lovec: ") + name, NamedTextColor.GOLD));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, name + ";" + friendly + ";" + target);
        it.setItemMeta(meta);
        p.getInventory().addItem(it);
    }

    @EventHandler
    public void use(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (e.getItem() == null || !e.getItem().hasItemMeta()) return;
        String d = e.getItem().getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (d == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.isOp() || p.hasCooldown(Material.GOAT_HORN)) return;
        p.setCooldown(Material.GOAT_HORN, 900);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_4, 4f, 1f);
        String[] s = d.split(";");
        boolean friendly = Boolean.parseBoolean(s[1]);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            Location gate = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(3));
            gate.setPitch(0);
            plugin.events.portal(gate, 200);
            Bukkit.getScheduler().runTaskLater(plugin, () -> arrive(p, gate, s[0], friendly, UUID.fromString(s[2])), 100L);
        }, 800L);
    }

    private void arrive(Player p, Location gate, String name, boolean friendly, UUID target) {
        Bots.Bot b = plugin.bots.spawn(UUID.randomUUID(), gate.getBlock().getLocation().add(0.5, 0, 0.5),
                Bots.Type.NORMAL, plugin.kits.get("sword"), name);
        if (b == null) return;
        b.mode = 3;
        b.apples = 16;
        if (!friendly) {
            b.forced = target;
            return;
        }
        b.follow = p.getUniqueId();
        b.entity.getEquipment().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
        Ally a = new Ally();
        a.bot = b;
        allies.add(a);
    }

    void tick() {
        if (++ticks % 10 != 0) return;
        allies.removeIf(a -> !a.bot.entity.isValid());
        for (Ally a : allies) {
            var m = a.bot.entity;
            var eq = m.getEquipment();
            boolean invis = m.hasPotionEffect(PotionEffectType.INVISIBILITY);
            if (invis && a.armor == null) { // sunda armor, at si ho nikdo nevsimne
                a.armor = eq.getArmorContents().clone();
                eq.setArmorContents(new ItemStack[4]);
                eq.setItemInMainHand(null);
                m.setCustomNameVisible(false);
            } else if (!invis && a.armor != null) {
                eq.setArmorContents(a.armor);
                eq.setItemInMainHand(a.bot.kit.items[4]);
                a.armor = null;
                m.setCustomNameVisible(true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void fight(EntityDamageByEntityEvent e) {
        for (Ally a : allies) {
            UUID owner = a.bot.follow;
            if (owner == null) continue;
            UUID attacker = e.getDamager().getUniqueId(), victim = e.getEntity().getUniqueId();
            if (attacker.equals(owner) && plugin.bots.bots.containsKey(victim) && !victim.equals(a.bot.entity.getUniqueId())) {
                a.bot.forced = victim;
            } else if ((victim.equals(owner) || victim.equals(a.bot.entity.getUniqueId())) && plugin.bots.bots.containsKey(attacker)) {
                a.bot.forced = attacker;
            }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void totem(EntityResurrectEvent e) {
        for (Ally a : allies) {
            if (!a.bot.entity.equals(e.getEntity()) || a.totems <= 0) continue;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!a.bot.entity.isValid() || a.totems <= 0) return;
                a.totems--;
                a.bot.entity.getEquipment().setItemInOffHand(new ItemStack(Material.TOTEM_OF_UNDYING));
            }, 12L);
        }
    }

    /** V obou kralovstvich se monstra sama nespawnuji; vajickem a prikazem ano. */
    @EventHandler(ignoreCancelled = true)
    public void spawn(CreatureSpawnEvent e) {
        var reason = e.getSpawnReason();
        if (reason == CreatureSpawnEvent.SpawnReason.SPAWNER_EGG || reason == CreatureSpawnEvent.SpawnReason.COMMAND
                || reason == CreatureSpawnEvent.SpawnReason.CUSTOM || reason == CreatureSpawnEvent.SpawnReason.DISPENSE_EGG
                || !(e.getEntity() instanceof Mob)) return;
        Location l = e.getLocation();
        if (l.getWorld().getEnvironment() != World.Environment.NETHER) return;
        if (l.getY() < 0) { // v Underworldu se zadni mobove nespawnuji (draci a ghasti jdou pres CUSTOM)
            e.setCancelled(true);
            return;
        }
        boolean first = Math.abs(l.getX() - Kingdom.X) < Kingdom.W + 40 && Math.abs(l.getZ() - Kingdom.Z) < Kingdom.W + 340;
        boolean second = Math.abs(l.getX() - Kingdom.X2) < 140 && Math.abs(l.getZ() - Kingdom.Z2) < 200;
        if (first || second) e.setCancelled(true);
    }
}
