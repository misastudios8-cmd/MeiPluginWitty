package cz.mei.plugin;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.Openable;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import java.util.*;

/** TheThroneTitan: pavuciny, kapitulace, odvedeni do cely a tajny vychod na mace. */
final class Capture implements Listener {
    private enum Step { WEB, ASK, DIG, FOLLOW, DEPOSIT, DOOR, ENTRY, CELL_WALK, CELL_WAIT, CELL_SPEECH }

    private final Main plugin;
    private final Set<UUID> fighters = new HashSet<>();
    private final Set<UUID> prisoners = new HashSet<>();
    private final List<Player> captives = new ArrayList<>();
    private final Map<UUID, Boolean> answers = new HashMap<>();
    private final List<Block> webs = new ArrayList<>();
    private final Deque<Location> path = new ArrayDeque<>();
    private Bots.Bot king;
    private Step step;
    private int timer, index, ticks, nextCell, checkAt, secretOpen;
    private long nextAlarm;
    private final Map<UUID, int[]> cellOf = new HashMap<>();
    private final List<Bots.Bot> doormen = new ArrayList<>();

    Capture(Main plugin) { this.plugin = plugin; }

    void fight(Bots.Bot titan, Player p) {
        king = titan;
        fighters.add(p.getUniqueId());
    }

    private Location at(World w, double x, double y, double z) {
        return new Location(w, Kingdom.X2 + x + 0.5, y, Kingdom.Z2 + z + 0.5);
    }

    private void say(String text) {
        for (Player p : captives) p.sendMessage(Component.text("<" + king.name + "> " + text));
    }

    private void go(Step s) {
        step = s;
        timer = 0;
    }

    /** Cely vedle sebe: petice v rade -72, pak petice v rade -108. */
    private int[] cell(int n) {
        int[] xs = {-48, -39, -30, -21, -12};
        boolean first = (n / 5) % 2 == 0;
        return new int[]{xs[n % 5], first ? -72 : -108, first ? -72 : -102, first ? -1 : 1};
    }

    void tick() {
        ticks++;
        if (ticks % 10 == 0) effects();
        if (secretOpen > 0 && --secretOpen == 0) {
            World w = Bukkit.getWorlds().stream().filter(x -> x.getEnvironment() == World.Environment.NETHER).findFirst().orElse(null);
            if (w != null) door(w, true, false);
        }
        if (king == null || !king.entity.isValid()) {
            if (step != null) stop();
            return;
        }
        if (step == null) {
            if (ticks % 10 == 0) check();
            return;
        }
        captives.removeIf(p -> !p.isOnline() || p.isDead() || !p.getWorld().equals(king.entity.getWorld()));
        if (captives.isEmpty()) { stop(); return; }
        timer++;
        World w = king.entity.getWorld();
        switch (step) {
            case WEB -> {
                Player p = captives.get(Math.min(index, captives.size() - 1));
                double d = king.entity.getLocation().distanceSquared(p.getLocation());
                if (d > 9 && timer < 300) {
                    if (king.go == null || ticks % 20 == 0) king.go = p.getLocation();
                    return;
                }
                king.go = null;
                hold(Material.COBWEB);
                lookAt(p.getLocation());
                if (timer % 10 != 0) return;
                Block feet = p.getLocation().getBlock();
                Block b = webs.contains(feet) ? feet.getRelative(0, 1, 0) : feet;
                if (b.isEmpty()) {
                    b.setType(Material.COBWEB, false);
                    webs.add(b);
                    king.entity.swingMainHand();
                }
                if (!b.equals(feet) && ++index >= captives.size()) go(Step.ASK);
            }
            case ASK -> {
                lookAt(captives.get(0).getLocation());
                if (timer == 100) say("vzdavas se?");
                if (answers.containsValue(false) || timer > 1200) {
                    w.playSound(king.entity.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_2, 6f, 1f);
                    clearWebs();
                    Player enemy = captives.get(0);
                    stop();
                    plugin.kingdom.attackAll(enemy, 1000);
                } else if (captives.stream().allMatch(p -> answers.getOrDefault(p.getUniqueId(), false))) {
                    hold(Material.NETHERITE_SWORD);
                    go(Step.DIG);
                }
            }
            case DIG -> { // vyseka pavuciny po jedne
                if (timer % 8 != 0) return;
                if (!webs.isEmpty()) {
                    Block b = webs.remove(webs.size() - 1);
                    lookAt(b.getLocation().add(0.5, 0.5, 0.5));
                    king.entity.swingMainHand();
                    w.playSound(b.getLocation(), Sound.BLOCK_COBWEB_BREAK, 1f, 1f);
                    b.setType(Material.AIR, false);
                    return;
                }
                captives.forEach(p -> prisoners.add(p.getUniqueId()));
                plugin.kingdom.returnToPosts();
                path.clear();
                path.add(at(w, 18, Kingdom.Y + 1, -14));
                path.add(at(w, 18, 10, -43));
                go(Step.FOLLOW);
            }
            case FOLLOW -> {
                if (timer == 100) say("pojd zamnou");
                if (timer > 120 && waitAndWalk()) {
                    answers.clear();
                    checkAt = 0;
                    go(Step.DEPOSIT);
                }
            }
            case DEPOSIT -> {
                lookAt(captives.get(0).getLocation());
                if (timer == 100) say("odlozte vsechny vase veci ale totemy se nepocitaji");
                if (checkAt > 0 && ticks >= checkAt) {
                    checkAt = 0;
                    if (inventoryCheck()) go(Step.DOOR);
                } else if (timer > 3600) betray();
            }
            case DOOR -> {
                lookAt(at(w, 19, 11, -56));
                if (timer == 20) w.playSound(king.entity.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_1, 4f, 1f);
                if (timer == 100) {
                    doormen.clear();
                    for (int x : new int[]{16, 22}) {
                        Bots.Bot g = plugin.bots.spawn(Kingdom.OWNER, at(w, x, 10, -50), Bots.Type.CLOWN, plugin.kits.get("sword"), null);
                        if (g == null) continue;
                        g.go = at(w, x, 10, -55);
                        doormen.add(g);
                    }
                }
                if (timer == 170) {
                    door(w, false, true);
                    for (int i = 0; i < doormen.size(); i++) doormen.get(i).go = at(w, i == 0 ? 16 : 22, 10, -59);
                }
                if (timer == 230) {
                    path.clear();
                    path.add(at(w, 19, 10, -61));
                    go(Step.ENTRY);
                }
            }
            case ENTRY -> {
                boolean through = captives.stream().allMatch(p -> p.getLocation().getZ() < Kingdom.Z2 - 56);
                if (walkPath() && through) {
                    door(w, false, false);
                    index = 0;
                    toCell(w);
                } else if (timer > 900) betray();
            }
            case CELL_WALK -> {
                if (waitAndWalk()) {
                    int[] c = cell(nextCell);
                    setDoor(w, c, true);
                    Player p = captives.get(index);
                    p.getWorld().dropItem(p.getLocation(), new ItemStack(Material.ROTTEN_FLESH, 32)).setPickupDelay(0);
                    go(Step.CELL_WAIT);
                }
            }
            case CELL_WAIT -> {
                int[] c = cell(nextCell);
                Player p = captives.get(index);
                lookAt(p.getLocation());
                if (inCell(p, c)) {
                    setDoor(w, c, false);
                    cellOf.put(p.getUniqueId(), c);
                    go(Step.CELL_SPEECH);
                } else if (timer > 900) betray();
            }
            case CELL_SPEECH -> {
                lookAt(captives.get(index).getLocation());
                if (timer == 100) captives.get(index).sendMessage(Component.text("<" + king.name + "> Tohle ted bude tvoje cela a zustan v ni nebo smrt."));
                if (timer == 200) {
                    nextCell++;
                    index++;
                    if (index < captives.size()) {
                        say("A ty pojd taky za mnou.");
                        toCell(w);
                    } else {
                        say("Uzivejte svoje cely.");
                        stop();
                    }
                }
            }
        }
    }

    private boolean inCell(Player p, int[] c) {
        double x = p.getLocation().getX() - Kingdom.X2, z = p.getLocation().getZ() - Kingdom.Z2;
        return x > c[0] + 1 && x < c[0] + 6 && z > c[1] + 1 && z < c[1] + 6;
    }

    /** Kral pocka, kdyz za nim nejdes. */
    private boolean waitAndWalk() {
        Player p = captives.get(Math.min(index, captives.size() - 1));
        if (p.getLocation().distanceSquared(king.entity.getLocation()) > 81) {
            if (king.go != null) {
                path.addFirst(king.go);
                king.go = null;
            }
            lookAt(p.getLocation());
            return false;
        }
        return walkPath();
    }

    /** Totemy a ender chest se nepocitaji. */
    private boolean inventoryCheck() {
        boolean clean = true;
        for (Player p : captives) {
            List<Material> left = new ArrayList<>();
            for (ItemStack it : p.getInventory().getContents()) {
                if (it == null || it.getType().isAir() || it.getType() == Material.TOTEM_OF_UNDYING
                        || it.getType() == Material.ENDER_CHEST || left.contains(it.getType())) continue;
                left.add(it.getType());
            }
            if (left.isEmpty()) continue;
            clean = false;
            String text = left.size() == 1 ? "a " + word(left.get(0)) + " taky"
                    : "a co ty dalsi veci (" + String.join(", ", left.stream().map(m -> word(m).split(" ", 2)[1]).toList()) + ")";
            p.sendMessage(Component.text("<" + king.name + "> " + text));
        }
        return clean;
    }

    private static String word(Material m) {
        String n = m.name();
        if (n.endsWith("_SWORD")) return "ten mec";
        if (n.endsWith("_PICKAXE")) return "ten pickaxe";
        if (n.endsWith("_AXE")) return "ta sekera";
        if (n.endsWith("_SHOVEL")) return "ta lopata";
        if (n.endsWith("_HOE")) return "ta motyka";
        if (n.endsWith("_HELMET")) return "ta helma";
        if (n.endsWith("_CHESTPLATE")) return "ten chestplate";
        if (n.endsWith("_LEGGINGS")) return "ty kalhoty";
        if (n.endsWith("_BOOTS")) return "ty boty";
        if (n.endsWith("APPLE")) return "to jablko";
        return switch (m) {
            case BOW -> "ten luk";
            case MACE -> "ten mace";
            case ELYTRA -> "ta elytra";
            case SHIELD -> "ten stit";
            case ENDER_PEARL -> "ta perla";
            case WIND_CHARGE -> "ten wind charge";
            case FIREWORK_ROCKET -> "ta raketa";
            case COBWEB -> "ta pavucina";
            default -> "ta vec " + n.toLowerCase().replace('_', ' ');
        };
    }

    @EventHandler
    public void chestClosed(org.bukkit.event.inventory.InventoryCloseEvent e) {
        if (step == Step.DEPOSIT && e.getPlayer() instanceof Player p && captives.contains(p)
                && e.getInventory().getType() == org.bukkit.event.inventory.InventoryType.CHEST) checkAt = ticks + 100;
    }

    private void check() {
        for (UUID id : fighters) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || p.isDead() || p.getGameMode() != GameMode.SURVIVAL || p.getHealth() > 8) continue;
            var inv = p.getInventory();
            if (inv.getItemInMainHand().getType() == Material.TOTEM_OF_UNDYING
                    || inv.getItemInOffHand().getType() == Material.TOTEM_OF_UNDYING) continue;
            if (!p.getWorld().equals(king.entity.getWorld()) || p.getLocation().distanceSquared(king.entity.getLocation()) > 3600) continue;
            start(p);
            return;
        }
    }

    private void start(Player p) {
        captives.clear();
        captives.add(p);
        for (Player other : p.getWorld().getPlayers()) {
            if (!other.equals(p) && other.getGameMode() == GameMode.SURVIVAL
                    && other.getLocation().distanceSquared(p.getLocation()) < 900) captives.add(other);
        }
        answers.clear();
        index = 0;
        plugin.kingdom.ceasefire();
        plugin.kingdom.makeWay(king.entity.getLocation(), p.getLocation());
        king.stun = 0;
        king.flight = 0;
        go(Step.WEB);
    }

    private void toCell(World w) {
        int[] c = cell(nextCell);
        path.clear();
        path.add(at(w, 19, 10, -87));
        path.add(at(w, c[0] + 2, 10, -87));
        path.add(at(w, c[0] + 2, 10, c[2] + c[3] * 2));
        go(Step.CELL_WALK);
    }

    private boolean walkPath() {
        if (king.go != null) return false;
        if (path.isEmpty()) return true;
        king.go = path.poll();
        return false;
    }

    private void betray() {
        Player p = captives.get(0);
        stop();
        king.forced = p.getUniqueId();
    }

    private void stop() {
        clearWebs();
        fighters.clear();
        answers.clear();
        captives.clear();
        path.clear();
        step = null;
        if (king != null) {
            king.go = null;
            hold(Material.MACE);
        }
    }

    private void clearWebs() {
        webs.forEach(b -> { if (b.getType() == Material.COBWEB) b.setType(Material.AIR, false); });
        webs.clear();
    }

    private void hold(Material m) {
        if (king.entity.getEquipment().getItemInMainHand().getType() == m) return;
        king.entity.getEquipment().setItemInMainHand(m == Material.MACE ? king.kit.items[4] : new ItemStack(m));
    }

    private void lookAt(Location l) {
        var m = king.entity;
        Location look = m.getLocation().setDirection(l.toVector().subtract(m.getLocation().toVector()));
        m.setRotation(look.getYaw(), Math.max(-60, Math.min(60, look.getPitch())));
    }

    private void setDoor(World w, int[] c, boolean open) {
        Block b = at(w, c[0] + 2, 10, c[2]).getBlock();
        if (b.getBlockData() instanceof Openable o) {
            o.setOpen(open);
            b.setBlockData(o, false);
            w.playSound(b.getLocation(), open ? Sound.BLOCK_IRON_DOOR_OPEN : Sound.BLOCK_IRON_DOOR_CLOSE, 1f, 1f);
        }
    }

    /** 3x3 dvere z ancient debris: vstup (false) nebo tajny vychod (true). */
    private void door(World w, boolean secret, boolean open) {
        for (int a = 0; a < 3; a++) {
            for (int y = 10; y <= 12; y++) {
                Block b = (secret ? at(w, -91, y, -96 + a) : at(w, 18 + a, y, -56)).getBlock();
                b.setType(open ? Material.AIR : Material.ANCIENT_DEBRIS, false);
            }
        }
        w.playSound(secret ? at(w, -91, 11, -95) : at(w, 19, 11, -56), Sound.BLOCK_PISTON_CONTRACT, 2f, 0.6f);
    }

    private void effects() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            dark(p);
            if (!prisoners.contains(p.getUniqueId())) continue;
            double x = p.getLocation().getX() - Kingdom.X2, z = p.getLocation().getZ() - Kingdom.Z2;
            boolean inPrison = x > -91 && x < 91 && z > -171 && z < -56 && p.getLocation().getY() < 31;
            if (inPrison) {
                p.addPotionEffect(new PotionEffect(PotionEffectType.MINING_FATIGUE, PotionEffect.INFINITE_DURATION, 2));
                int[] c = cellOf.get(p.getUniqueId());
                if (step == null && c != null && !inCell(p, c)) alarm(p);
            } else {
                p.removePotionEffect(PotionEffectType.MINING_FATIGUE);
                if (x <= -126 || p.getLocation().getY() < 0) {
                    prisoners.remove(p.getUniqueId());
                    cellOf.remove(p.getUniqueId());
                }
            }
        }
    }

    /** Darkness a mlha v bludisti a v chodbe k dire; zelena zare v dire. */
    private void dark(Player p) {
        Location l = p.getLocation();
        if (p.getWorld().getEnvironment() != World.Environment.NETHER) return;
        double x = l.getX() - Kingdom.X2, y = l.getY(), z = l.getZ() - Kingdom.Z2;
        boolean maze = Math.abs(x) < 106 && z > -12 && z < 201 && y > 4 && y < 27;
        boolean corridor = x < -93 && x > -193 && z > -109 && z < -81 && y > -2 && y < 29;
        if (!maze && !corridor) return;
        p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, 80, 0, false, false));
        p.spawnParticle(Particle.LARGE_SMOKE, l.clone().add(0, 2, 0), 120, 6, 2, 6, 0);
        if (corridor && x < -165) {
            p.spawnParticle(Particle.DUST, new Location(p.getWorld(), Kingdom.X2 - 180.5, 4, Kingdom.Z2 - 94.5), 200, 2, 2, 2,
                    new Particle.DustOptions(Color.LIME, 2.5f));
        }
    }

    private void alarm(Player runaway) {
        if (System.currentTimeMillis() < nextAlarm) return;
        for (Bots.Bot b : plugin.bots.bots.values()) {
            if (!b.owner.equals(Kingdom.OWNER) || b.prisoner || !b.entity.getWorld().equals(runaway.getWorld())
                    || b.entity.getLocation().distanceSquared(runaway.getLocation()) > 400 || !b.entity.hasLineOfSight(runaway)) continue;
            nextAlarm = System.currentTimeMillis() + 30_000;
            runaway.getWorld().playSound(b.entity.getLocation(), Sound.ITEM_GOAT_HORN_SOUND_0, 5f, 1f);
            plugin.kingdom.attackAll(runaway, 20);
            return;
        }
    }

    @EventHandler
    public void chat(AsyncChatEvent e) {
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim().toLowerCase();
        if (!text.equals("ano") && !text.equals("ne") && !text.equals("stop")) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (step == Step.ASK && !text.equals("stop")) answers.put(p.getUniqueId(), text.equals("ano"));
            if (step == null && text.equals("stop") && king != null && king.entity.isValid()
                    && p.getGameMode() == GameMode.SURVIVAL && p.getWorld().equals(king.entity.getWorld())
                    && p.getLocation().distanceSquared(king.entity.getLocation()) < 6400) start(p);
        });
    }

    @EventHandler
    public void button(org.bukkit.event.player.PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null || e.getAction() != org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK
                || b.getType() != Material.STONE_BUTTON) return;
        World w = b.getWorld();
        int x = b.getX() - Kingdom.X2, z = b.getZ() - Kingdom.Z2;
        if (x == -92 && z == -93) { // zpet z chodby
            door(w, true, true);
            secretOpen = 200;
        } else if (x == 3 && z == 361) { // dvere na hore
            mountain(w, true);
            Bukkit.getScheduler().runTaskLater(plugin, () -> mountain(w, false), 200L);
        }
    }

    private void mountain(World w, boolean open) {
        for (int x = -1; x <= 1; x++) {
            for (int y = Kingdom.Y + 46; y <= Kingdom.Y + 48; y++) at(w, x, y, 360).getBlock().setType(open ? Material.AIR : Material.ANCIENT_DEBRIS, false);
        }
        w.playSound(at(w, 0, Kingdom.Y + 47, 360), Sound.BLOCK_PISTON_EXTEND, 2f, 0.6f);
    }

    @EventHandler
    public void hopper(InventoryPickupItemEvent e) {
        Location l = e.getInventory().getLocation();
        if (l == null || l.getBlockX() != Kingdom.X2 - 89 || l.getBlockY() != 9 || l.getBlockZ() != Kingdom.Z2 - 95) return;
        e.setCancelled(true);
        var item = e.getItem();
        if (!item.isValid()) return;
        ItemStack stack = item.getItemStack().clone();
        UUID thrower = item.getThrower();
        item.remove();
        World w = l.getWorld();
        Location out = l.clone().add(1.5, 1.2, 0.5);
        if (stack.getType() != Material.MACE) { // spatna vec: za 3 s zpatky
            Bukkit.getScheduler().runTaskLater(plugin, () -> giveBack(thrower, stack, out), 60L);
            return;
        }
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            door(w, true, true);
            secretOpen = 300;
        }, 60L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> giveBack(thrower, stack, out), 120L);
    }

    private void giveBack(UUID id, ItemStack stack, Location fallback) {
        Player p = id == null ? null : Bukkit.getPlayer(id);
        if (p != null && p.getInventory().addItem(stack).isEmpty()) return;
        fallback.getWorld().dropItem(p != null ? p.getLocation() : fallback, stack).setPickupDelay(40);
    }
}
