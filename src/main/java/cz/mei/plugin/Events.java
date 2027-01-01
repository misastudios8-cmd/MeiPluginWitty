package cz.mei.plugin;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.block.Chest;
import org.bukkit.block.BlockState;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.loot.LootTables;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

final class Events implements Listener {
    private final Main plugin;
    private final NamespacedKey horn, pearl, totem, drop;
    private final Map<Location, org.bukkit.block.data.BlockData> portalBlocks = new LinkedHashMap<>();

    Events(Main plugin) {
        this.plugin = plugin;
        horn = new NamespacedKey(plugin, "horn");
        pearl = new NamespacedKey(plugin, "pearl");
        totem = new NamespacedKey(plugin, "totem");
        drop = new NamespacedKey(plugin, "drop");
    }

    void cleanup() {
        portalBlocks.forEach((l, data) -> l.getBlock().setBlockData(data, false));
        portalBlocks.clear();
    }

    // ---------- predmety ----------
    private ItemStack item(Material m, String name, NamespacedKey key, String data) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, data);
        if (key.equals(pearl) && meta instanceof Damageable d) d.setMaxDamage(1);
        it.setItemMeta(meta);
        return it;
    }

    void giveHorn(Player p, Bots.Type type, String kit, int count, String order) {
        p.getInventory().addItem(item(Material.GOAT_HORN, "Call Horn", horn, type + ";" + kit + ";" + count + ";" + order));
    }

    void givePearlRod(Player p, Bots.Type type, String kit, int count, String order) {
        p.getInventory().addItem(item(Material.FISHING_ROD, "Pearl Orbital", pearl, type + ";" + kit + ";" + count + ";" + order));
    }

    void giveTotem(Player p, String world, int x, int y, int z) {
        p.getInventory().addItem(item(Material.TOTEM_OF_UNDYING, "Totem Stasis", totem, world + ";" + x + ";" + y + ";" + z));
    }

    private String data(ItemStack it, NamespacedKey key) {
        if (it == null || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    // ---------- call horn ----------
    @EventHandler
    public void useHorn(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        String d = data(e.getItem(), horn);
        if (d == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (!p.isOp() || p.hasCooldown(Material.GOAT_HORN)) return;
        p.setCooldown(Material.GOAT_HORN, 200);
        String[] s = d.split(";");
        Bots.Type type = Bots.Type.valueOf(s[0]);
        Kits.Kit kit = plugin.kits.get(s[1]);
        if (kit == null) { Main.msg(p, "Kit už neexistuje."); return; }
        int count = Integer.parseInt(s[2]);
        p.getWorld().playSound(p.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 4f, 1f);

        Vector dir = p.getLocation().getDirection().setY(0).normalize();
        Location gate = p.getLocation().add(dir.multiply(6));
        gate.setYaw(p.getLocation().getYaw());
        gate.setPitch(0);
        portal(gate, 0);

        new BukkitRunnable() {
            int t = 0, opened = 0;
            Bots.Bot leader;
            final List<Location> exits = new ArrayList<>();
            /** Vyjde z portalu, natahne, vystreli, podiva se na tebe a docouva zpatky. */
            private void scene(Mannequin m) {
                leader.stun = 2; // behem sceny nebojuje
                Location at = m.getLocation();
                Vector out = gate.getDirection().setY(0).normalize().multiply(-1);
                float face = gate.getYaw() + 180;
                float pitch = at.getPitch();
                if (t > 32 && t <= 48) m.setVelocity(out.clone().multiply(0.13).setY(m.getVelocity().getY()));
                if (t > 52 && t <= 70) m.setRotation(face, Math.max(-85, pitch - 5));
                if (t == 58) {
                    m.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
                    m.startUsingItem(org.bukkit.inventory.EquipmentSlot.HAND);
                }
                if (t == 85) {
                    m.clearActiveItem();
                    m.getWorld().playSound(at, Sound.ENTITY_ARROW_SHOOT, 1f, 1f);
                    m.getWorld().spawn(at.clone().add(0, 2, 0), Firework.class, f -> {
                        var meta = f.getFireworkMeta();
                        meta.addEffect(FireworkEffect.builder().with(FireworkEffect.Type.BALL_LARGE)
                                .withColor(Color.PURPLE, Color.BLACK).withTrail().build());
                        meta.setPower(2);
                        f.setFireworkMeta(meta);
                    });
                }
                if (t > 100 && t <= 130) { // skloni hlavu a podiva se na hrace
                    float want = at.clone().setDirection(p.getEyeLocation().toVector().subtract(m.getEyeLocation().toVector())).getPitch();
                    m.setRotation(face, pitch + Math.max(-6, Math.min(6, want - pitch)));
                }
                if (t > 135 && t <= 160 && at.toVector().setY(0).distanceSquared(gate.toVector().setY(0)) > 0.05) {
                    m.setRotation(face, 0); // couva, porad celem k hraci
                    m.setVelocity(out.clone().multiply(-0.1).setY(m.getVelocity().getY()));
                }
                if (t == 160) m.getWorld().playSound(at, Sound.BLOCK_PORTAL_TRIGGER, 0.6f, 1f);
                if (t > 160 && t % 4 == 0) m.getWorld().spawnParticle(Particle.PORTAL, at.clone().add(0, 1, 0), 12);
                if (t == 239) m.getWorld().playSound(at, Sound.BLOCK_PORTAL_TRAVEL, 0.3f, 1.4f);
            }

            @Override
            public void run() {
                t++;
                if (t == 30) {
                    Location start = gate.clone();
                    start.setYaw(gate.getYaw() + 180);
                    leader = plugin.bots.spawn(p.getUniqueId(), start, Bots.Type.NORMAL, kit,
                            plugin.getConfig().getString("leader", "_________"));
                }
                if (leader != null && leader.entity.isValid()) scene(leader.entity);
                if (t == 240 && leader != null) plugin.bots.remove(leader.name);
                if (t >= 260 && t % 2 == 0 && opened < count) { // nejdriv se otevrou portaly
                    ThreadLocalRandom r = ThreadLocalRandom.current();
                    for (int tries = 0; tries < 12; tries++) {
                        double a = r.nextDouble(Math.PI * 2), dist = r.nextDouble(7, 22);
                        Location l = p.getLocation().add(Math.cos(a) * dist, r.nextInt(0, 7), Math.sin(a) * dist);
                        l.setDirection(p.getLocation().toVector().subtract(l.toVector()).setY(0));
                        if (portal(l, 0)) { exits.add(l); break; }
                    }
                    opened++;
                }
                if (t >= 360 + count * 2) { // za 5 s vystoupi
                    for (Location l : exits) {
                        Location out = l.getBlock().getLocation().add(0.5, 0, 0.5)
                                .add(l.getDirection().setY(0).normalize().multiply(1.1));
                        out.setDirection(l.getDirection());
                        Bots.Bot b = plugin.bots.spawn(p.getUniqueId(), out, type, kit, null);
                        if (b != null) {
                            plugin.bots.drinkPotions(b);
                            if (s.length > 4) plugin.bots.order(b, Integer.parseInt(s[3]), s[4]);
                        }
                    }
                    cancel();
                }
                if (!p.isOnline()) cancel();
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    /** Skutecny portal 4x5 z bloku. Stavi se jen do vzduchu a po case zmizi. */
    boolean portal(Location base, int life) {
        float yaw = (base.getYaw() % 360 + 360) % 360;
        boolean alongX = yaw < 45 || yaw > 315 || (yaw > 135 && yaw < 225);
        var origin = base.getBlock();
        List<org.bukkit.block.Block> blocks = new ArrayList<>();
        for (int w = -1; w <= 2; w++) {
            for (int h = -1; h <= 3; h++) {
                var block = origin.getRelative(alongX ? w : 0, h, alongX ? 0 : w);
                boolean free = block.isPassable() && !block.isLiquid();
                if (h >= 0 && !free) return false;
                if (free) blocks.add(block);
            }
        }
        var obsidian = Material.OBSIDIAN.createBlockData();
        var inside = Bukkit.createBlockData("minecraft:nether_portal[axis=" + (alongX ? "x" : "z") + "]");
        for (var block : blocks) {
            int w = alongX ? block.getX() - origin.getX() : block.getZ() - origin.getZ();
            int h = block.getY() - origin.getY();
            portalBlocks.put(block.getLocation(), block.getBlockData());
            block.setBlockData(w == -1 || w == 2 || h == -1 || h == 3 ? obsidian : inside, false);
        }
        base.getWorld().playSound(base, Sound.BLOCK_PORTAL_TRIGGER, 0.3f, 1.6f);
        if (life > 0) Bukkit.getScheduler().runTaskLater(plugin, () -> {
            for (var block : blocks) {
                var before = portalBlocks.remove(block.getLocation());
                if (before != null) block.setBlockData(before, false);
            }
        }, life);
        return true;
    }

    // ---------- pearl orbital ----------
    @EventHandler
    public void reel(PlayerFishEvent e) {
        if (e.getHand() == null) return;
        ItemStack rod = e.getPlayer().getInventory().getItem(e.getHand());
        String d = data(rod, pearl);
        if (d == null) return;
        var st = e.getState();
        if (st != PlayerFishEvent.State.REEL_IN && st != PlayerFishEvent.State.IN_GROUND
                && st != PlayerFishEvent.State.CAUGHT_ENTITY && st != PlayerFishEvent.State.CAUGHT_FISH) return;
        Player p = e.getPlayer();
        e.setCancelled(true);
        Location center = e.getHook().getLocation();
        e.getHook().remove();
        if (!p.isOp()) return;
        p.getInventory().setItem(e.getHand(), null);
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1f);

        int count = Integer.parseInt(d.split(";")[2]);
        String payload = p.getUniqueId() + ";" + d;
        for (int i = 0; i < count; i++) {
            int ring = i / 16;
            double a = Math.PI * 2 * (i % 16) / 16.0 + ring * 0.2, radius = 4 + ring * 3;
            Location l = center.clone().add(Math.cos(a) * radius, 30, Math.sin(a) * radius);
            center.getWorld().spawn(l, EnderPearl.class, pe -> {
                pe.getPersistentDataContainer().set(drop, PersistentDataType.STRING, payload);
                pe.setVelocity(new Vector(0, -0.4, 0));
            });
        }
    }

    @EventHandler
    public void pearlLand(ProjectileHitEvent e) {
        String jumper = e.getEntity().getPersistentDataContainer()
                .get(new NamespacedKey(plugin, "clutch"), PersistentDataType.STRING);
        if (jumper != null) {
            e.setCancelled(true);
            Entity bot = Bukkit.getEntity(UUID.fromString(jumper));
            if (bot != null) {
                Location to = e.getEntity().getLocation().add(0, 0.5, 0);
                to.setDirection(bot.getLocation().getDirection());
                bot.teleport(to);
                bot.getWorld().playSound(to, Sound.ENTITY_PLAYER_TELEPORT, 1f, 1f);
            }
            e.getEntity().remove();
            return;
        }
        String d = e.getEntity().getPersistentDataContainer().get(drop, PersistentDataType.STRING);
        if (d == null) return;
        e.setCancelled(true);
        Location l = e.getEntity().getLocation().add(0, 0.3, 0);
        if (e.getHitBlock() != null && e.getHitBlockFace() != null) {
            l = e.getHitBlock().getRelative(e.getHitBlockFace()).getLocation().add(0.5, 0, 0.5);
        }
        e.getEntity().remove();
        String[] s = d.split(";");
        Player owner = Bukkit.getPlayer(UUID.fromString(s[0]));
        Kits.Kit kit = plugin.kits.get(s[2]);
        if (owner == null || kit == null) return;
        l.getWorld().spawnParticle(Particle.PORTAL, l, 30);
        l.getWorld().playSound(l, Sound.ENTITY_PLAYER_TELEPORT, 0.6f, 1f);
        Bots.Bot spawned = plugin.bots.spawn(owner.getUniqueId(), l, Bots.Type.valueOf(s[1]), kit, null);
        if (spawned != null && s.length > 5) plugin.bots.order(spawned, Integer.parseInt(s[4]), s[5]);
    }

    // ---------- stasis totem ----------
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void pop(EntityResurrectEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getHand() == null) return;
        String d = data(p.getInventory().getItem(e.getHand()), totem);
        if (d == null || !p.isOp()) return;
        String[] s = d.split(";");
        World w = Bukkit.getWorld(s[0]);
        if (w == null) return;
        Location l = new Location(w, Integer.parseInt(s[1]) + 0.5, Integer.parseInt(s[2]), Integer.parseInt(s[3]) + 0.5);
        Bukkit.getScheduler().runTask(plugin, () -> {
            p.setFallDistance(0);
            p.teleportAsync(l);
        });
    }

    // ---------- boti ----------
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void damage(EntityDamageByEntityEvent e) {
        Entity damager = e.getDamager();
        if (damager instanceof Projectile pr && pr.getShooter() instanceof Entity shooter) damager = shooter;
        Bots.Bot victim = plugin.bots.bots.get(e.getEntity().getUniqueId());
        Bots.Bot attacker = plugin.bots.bots.get(damager.getUniqueId());
        if (victim != null && attacker != null && victim.owner.equals(attacker.owner)) {
            e.setCancelled(true);
            return;
        }
        if (victim != null) {
            if (victim.brain != null && damager instanceof Player hitter) {
                plugin.keepers.provoke(victim);
                if (hitter.getGameMode() != GameMode.CREATIVE && victim.brain.team.state == 2
                        && victim.entity.getEquipment().getItemInOffHand().getType() == Material.SHIELD
                        && ThreadLocalRandom.current().nextInt(4) == 0) {
                    e.setCancelled(true);
                    victim.entity.getWorld().playSound(victim.entity.getLocation(), Sound.ITEM_SHIELD_BLOCK, 1f, 1f);
                    return;
                }
            }
            if (damager instanceof Player attackerPlayer) plugin.kingdom.hit(victim, attackerPlayer);
            if (damager instanceof LivingEntity le && le.getEquipment() != null
                    && le.getEquipment().getItemInMainHand().getType() == Material.MACE) victim.knocked = true;
            if (damager instanceof Player hunter && !victim.owner.equals(Kingdom.OWNER) && victim.brain == null
                    && victim.mode != 1 && victim.follow == null) plugin.bots.revenge(victim, hunter);
            wear(victim, e.getDamage());
            victim.stun = 7;
            victim.lastAttacker = attacker != null ? attacker.name : damager.getName();
        }
        if (damager instanceof Player p && p.isOp()
                && (e.getEntity() instanceof Player || (victim != null && !victim.owner.equals(p.getUniqueId())))) {
            plugin.bots.setTarget(p, (LivingEntity) e.getEntity());
        }
    }

    /** Armor botu se nici jako hracum (s Unbreaking). */
    private void wear(Bots.Bot b, double damage) {
        var eq = b.entity.getEquipment();
        ItemStack[] armor = eq.getArmorContents();
        for (int i = 0; i < armor.length; i++) {
            ItemStack it = armor[i];
            if (it == null || it.getType().isAir() || !(it.getItemMeta() instanceof org.bukkit.inventory.meta.Damageable meta)) continue;
            if (ThreadLocalRandom.current().nextDouble() > 0.7) continue;
            meta.setDamage(meta.getDamage() + Math.max(1, (int) (damage / 4)));
            if (meta.getDamage() >= it.getType().getMaxDurability()) {
                armor[i] = null;
                b.entity.getWorld().playSound(b.entity.getLocation(), Sound.ENTITY_ITEM_BREAK, 1f, 1f);
            } else {
                it.setItemMeta(meta);
            }
        }
        eq.setArmorContents(armor);
    }

    @EventHandler
    public void death(EntityDeathEvent e) {
        Bots.Bot b = plugin.bots.bots.remove(e.getEntity().getUniqueId());
        if (b == null) return;
        plugin.legends.fell(b);
        plugin.keepers.died(b);
        plugin.kingdom.died(b);
        e.getDrops().clear();
        var eq = b.entity.getEquipment();
        for (ItemStack it : new ItemStack[]{eq.getHelmet(), eq.getChestplate(), eq.getLeggings(), eq.getBoots(),
                b.kit.items[4], eq.getItemInOffHand()}) {
            if (it != null && !it.getType().isAir()) e.getDrops().add(it.clone());
        }
        if (b.apples > 0) e.getDrops().add(new ItemStack(Material.GOLDEN_APPLE, b.apples));
        Material[] junk = {Material.COBBLESTONE, Material.COBWEB, Material.ENDER_PEARL, Material.COOKED_BEEF, Material.SPYGLASS,
                Material.SHEARS, Material.FISHING_ROD, Material.OAK_PLANKS, Material.STICK, Material.WIND_CHARGE, Material.TORCH};
        for (int i = ThreadLocalRandom.current().nextInt(8, 16); i > 0; i--) {
            ItemStack it = new ItemStack(junk[ThreadLocalRandom.current().nextInt(junk.length)]);
            if (it.getMaxStackSize() > 1) it.setAmount(ThreadLocalRandom.current().nextInt(1, 12));
            e.getDrops().add(it);
        }
        e.getDrops().addAll(b.picked);
        e.setDroppedExp(ThreadLocalRandom.current().nextInt(20, 120));
        deathSound();
        String by = b.lastAttacker == null ? " died" : " was slain by " + b.lastAttacker;
        Bukkit.broadcast(Component.text(b.name + by));
        if (plugin.getConfig().getBoolean("join-messages", true)) {
            String name = b.name;
            Bukkit.getScheduler().runTaskLater(plugin,
                    () -> Bukkit.broadcast(Component.text(name + " left the game", NamedTextColor.YELLOW)), 30L);
        }
    }

    private void deathSound() {
        for (Player p : Bukkit.getOnlinePlayers()) p.playSound(p.getLocation(), Sound.ENTITY_WITHER_SPAWN, 0.5f, 1f);
    }

    @EventHandler
    public void playerDeath(org.bukkit.event.entity.PlayerDeathEvent e) { deathSound(); }

    // ---------- docasne portaly ----------
    private boolean nearPortal(Location l) {
        return portalBlocks.keySet().stream().anyMatch(x -> x.getWorld().equals(l.getWorld()) && x.distanceSquared(l) < 9);
    }

    @EventHandler
    public void playerPortal(org.bukkit.event.player.PlayerPortalEvent e) {
        if (nearPortal(e.getFrom())) e.setCancelled(true);
    }

    @EventHandler
    public void entityPortal(org.bukkit.event.entity.EntityPortalEvent e) {
        if (nearPortal(e.getFrom())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void breakPortal(BlockBreakEvent e) {
        if (portalBlocks.containsKey(e.getBlock().getLocation())) e.setCancelled(true);
    }

    // ---------- bedrock ----------
    @EventHandler(ignoreCancelled = true)
    public void breakBedrock(BlockBreakEvent e) {
        if (e.getBlock().getType() == Material.BEDROCK && e.getPlayer().getGameMode() != GameMode.CREATIVE) {
            e.setCancelled(true);
        }
    }

    @EventHandler
    public void explodeE(EntityExplodeEvent e) { e.blockList().removeIf(b -> b.getType() == Material.BEDROCK); }

    @EventHandler
    public void explodeB(BlockExplodeEvent e) { e.blockList().removeIf(b -> b.getType() == Material.BEDROCK); }

    // ---------- loot v ruinach ----------
    @EventHandler
    public void loot(ChunkLoadEvent e) {
        if (!e.isNewChunk() || e.getWorld().getEnvironment() != World.Environment.NETHER) return;
        for (BlockState state : e.getChunk().getTileEntities()) {
            if (state instanceof Chest chest && chest.getY() < 0) {
                chest.setLootTable(LootTables.SIMPLE_DUNGEON.getLootTable());
                chest.update();
            }
        }
    }
}
