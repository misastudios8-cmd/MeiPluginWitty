package cz.mei.plugin;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EntityEquipment;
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

final class Bots {
    enum Type {
        NORMAL, NULL, CLOWN, BANDIT;
        static Type parse(String s) {
            for (Type t : values()) if (t.name().equalsIgnoreCase(s)) return t;
            return null;
        }
    }

    static final class Bot {
        Mannequin entity;
        UUID owner;
        String name;
        Kits.Kit kit;
        int cooldown, stun, eating, apples, stuck, age;
        double peakY;
        String lastAttacker;
        Keepers.Brain brain;
        boolean clutched;
        UUID forced;
        double skill = ThreadLocalRandom.current().nextDouble(0.2, 1.0);
        final double angle = ThreadLocalRandom.current().nextDouble(-1.1, 1.1);
        int strafe = 1, strafeTimer, wind, drink, pause, sneak;
        boolean archer;
        int flight, glance;
        boolean knocked;
        ItemStack chestplate;
        Location go;
        int goTime, mode;
        final List<ItemStack> picked = new ArrayList<>();
        Location seen, way;
        UUID follow;
        String rank = "";
        int react, tap;
        boolean prisoner;
        Location[] route;
        int leg;
        List<org.bukkit.block.Block> stations;
        org.bukkit.block.Block station;
        Location home, goal;
    }

    private record Target(UUID id, long until) {}

    private final Main plugin;
    final Map<UUID, Bot> bots = new LinkedHashMap<>();
    private final Map<UUID, Target> targets = new HashMap<>();

    private final Set<String> usedNames = new HashSet<>();
    private final Map<UUID, Vector> momentum = new HashMap<>();

    Bots(Main plugin) { this.plugin = plugin; }

    int max() { return plugin.getConfig().getInt("max-bots", 100); }

    void setTarget(Player owner, LivingEntity target) {
        targets.put(owner.getUniqueId(), new Target(target.getUniqueId(), System.currentTimeMillis() + 300_000));
    }

    void stop(Player owner) { targets.remove(owner.getUniqueId()); }

    String randomName(Type type) {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<String> pool = new ArrayList<>(plugin.getConfig().getStringList("names." + type.name()));
        pool.removeAll(names());
        pool.removeIf(plugin.legends::isFallen);
        if (!pool.isEmpty()) return pool.get(r.nextInt(pool.size()));
        if (type == Type.NULL) {
            String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
            StringBuilder s = new StringBuilder();
            for (int i = r.nextInt(12, 17); i > 0; i--) s.append(chars.charAt(r.nextInt(chars.length())));
            return s.toString();
        }
        String[] handles = ("rustypanda kubik Matej TomasCz vojta_ Adamko Filipek honzik Ondra_ Lukyn Kristynka Terka Natalka "
                + "mrLemon notDavid sunnyfox Pepa_ kofola rohlik pixelkuba Jenda dominik_ Sofinka zmrzlik lama bobik Marek "
                + "itsNela frosty jirka_ Radim tadeas Samko Viki Eliska Beny oreo_ mango Hynek shadowPetr Luky ninja_kuba "
                + "Krystof Maty_ Danda Stepan bublina toustik Ema_ Rosta Vasek Karlos mufin piskot").split(" ");
        String[] ends = {"", "", "", "_", "cz", "YT", "CZ", "_xd", "123", "07", "2010", "x", "PvP", "Gamer", "lol", "_mc"};
        String[] starts = {"", "", "", "", "x", "Its", "Not", "The", "Mr", "_"};
        String n;
        int tries = 0;
        do {
            n = starts[r.nextInt(starts.length)] + handles[r.nextInt(handles.length)] + ends[r.nextInt(ends.length)];
            if (n.length() > 16) n = n.substring(0, 16);
            if (++tries > 40) n = n.substring(0, Math.min(n.length(), 12)) + r.nextInt(100, 9999);
        } while (plugin.legends.isFallen(n) || !usedNames.add(n));
        return n;
    }

    private static final String[] SKINS = {"Notch", "jeb_", "Dinnerbone", "Grumm", "Alex", "Steve", "Emma", "Sophie",
            "Lucas", "Mia", "Noah", "Lily", "Max", "Nina", "Kate", "Tom", "Anna", "Jack", "Ella", "Ryan", "Zoe", "Leo"};

    static ItemStack armor(Material m, TrimPattern pattern, TrimMaterial material) {
        ItemStack it = new ItemStack(m);
        it.addUnsafeEnchantment(Enchantment.PROTECTION, 4);
        if (m.name().startsWith("NETHERITE")) {
            it.addUnsafeEnchantment(Enchantment.MENDING, 1);
            it.addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
            if (m == Material.NETHERITE_BOOTS) it.addUnsafeEnchantment(Enchantment.FEATHER_FALLING, 4);
        }
        if (pattern != null && it.getItemMeta() instanceof ArmorMeta meta) {
            meta.setTrim(new ArmorTrim(material, pattern));
            it.setItemMeta(meta);
        }
        return it;
    }

    void skin(Mannequin m, Type type) {
        String group = type.name();
        String texture = plugin.getConfig().getString("skin-textures." + group, "");
        if (!texture.isEmpty()) {
            m.setProfile(ResolvableProfile.resolvableProfile()
                    .addProperty(new com.destroystokyo.paper.profile.ProfileProperty("textures", texture)).build());
            return;
        }
        if (type == Type.NULL) { // cely cerny: jako skin se pouzije textura cerneho betonu
            m.setProfile(ResolvableProfile.resolvableProfile()
                    .skinPatch(patch -> patch.body(net.kyori.adventure.key.Key.key("minecraft", "block/black_concrete")))
                    .build());
            return;
        }
        List<String> list = plugin.getConfig().getStringList("skins." + group);
        String name = list.isEmpty() ? SKINS[ThreadLocalRandom.current().nextInt(SKINS.length)]
                : list.get(ThreadLocalRandom.current().nextInt(list.size()));
        m.setProfile(ResolvableProfile.resolvableProfile().name(name).build());
    }

    Bot spawn(UUID owner, Location loc, Type type, Kits.Kit kit, String name) {
        boolean kingdom = owner.equals(Kingdom.OWNER);
        long same = bots.values().stream().filter(o -> o.owner.equals(Kingdom.OWNER) == kingdom).count();
        if (same >= (kingdom ? 480 : max())) return null;
        Bot b = new Bot();
        b.owner = owner;
        b.name = name != null ? name : randomName(type);
        b.kit = kit.copy();
        b.apples = b.kit.items[6] == null ? 0 : b.kit.items[6].getAmount();
        b.peakY = loc.getY();
        b.entity = loc.getWorld().spawn(loc, Mannequin.class, m -> {
            m.setPersistent(false);
            m.setImmovable(false);
            m.setDescription(null);
            m.customName(Component.text(b.name));
            m.setCustomNameVisible(true);
            AttributeInstance step = m.getAttribute(Attribute.STEP_HEIGHT);
            if (step != null) step.setBaseValue(0.6);
            skin(m, type);
            EntityEquipment e = m.getEquipment();
            ItemStack[] i = b.kit.items;
            String mat = type == Type.BANDIT ? "DIAMOND_" : "NETHERITE_";
            TrimPattern pattern = type == Type.NULL ? TrimPattern.FLOW : type == Type.CLOWN ? TrimPattern.SILENCE : null;
            TrimMaterial trim = type == Type.CLOWN ? TrimMaterial.REDSTONE : TrimMaterial.NETHERITE;
            e.setHelmet(armor(Material.valueOf(mat + "HELMET"), pattern, trim));
            e.setChestplate(armor(Material.valueOf(mat + "CHESTPLATE"), pattern, trim));
            e.setLeggings(armor(Material.valueOf(mat + "LEGGINGS"), pattern, trim));
            e.setBoots(armor(Material.valueOf(mat + "BOOTS"), pattern, trim));
            e.setItemInMainHand(i[4]);
            e.setItemInOffHand(i[5]);
            if (b.kit.style == Kits.Style.INVIS) {
                m.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false));
                m.setCustomNameVisible(false);
            }
        });
        bots.put(b.entity.getUniqueId(), b);
        return b;
    }

    /** Vystoupeni z portalu: napije se speed a fire resistance. */
    void drinkPotions(Bot b) {
        b.drink = 64;
    }

    List<String> names() { return bots.values().stream().map(b -> b.name).toList(); }

    private Bot byName(String n) {
        return bots.values().stream().filter(b -> b.name.equalsIgnoreCase(n)).findFirst().orElse(null);
    }

    boolean rename(String old, String neu) {
        Bot b = byName(old);
        if (b == null || neu.isBlank() || neu.length() > 32) return false;
        b.name = neu;
        b.entity.customName(Component.text(neu));
        return true;
    }

    boolean duel(String first, String second) {
        Bot a = byName(first), c = byName(second);
        if (a == null || c == null || a == c) return false;
        a.owner = UUID.randomUUID(); // ruzne tymy, aby se mohli zranit
        c.owner = UUID.randomUUID();
        a.forced = c.entity.getUniqueId();
        c.forced = a.entity.getUniqueId();
        return true;
    }

    boolean remove(String name) {
        Bot b = byName(name);
        if (b == null) return false;
        b.entity.remove();
        bots.remove(b.entity.getUniqueId());
        return true;
    }

    void removeAll() {
        bots.values().forEach(b -> b.entity.remove());
        bots.clear();
    }

    private LivingEntity targetOf(Bot b) {
        if (b.forced != null) {
            if (Bukkit.getEntity(b.forced) instanceof LivingEntity f && f.isValid() && !f.isDead()) return f;
            b.forced = null;
        }
        if (b.brain != null) return plugin.keepers.nearest(b.entity.getLocation(), 60);
        if (b.mode == 2) {
            Player best = null;
            for (Player p : b.entity.getWorld().getPlayers()) {
                if (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR) continue;
                double dd = p.getLocation().distanceSquared(b.entity.getLocation());
                if (dd < 1600 && (best == null || dd < best.getLocation().distanceSquared(b.entity.getLocation()))) best = p;
            }
            return best;
        }
        if (b.mode != 0) return null;
        Target t = targets.get(b.owner);
        if (t == null || System.currentTimeMillis() > t.until) return null;
        if (!(Bukkit.getEntity(t.id) instanceof LivingEntity e) || e.isDead() || !e.isValid()) return null;
        if (e instanceof Player p && (p.getGameMode() == GameMode.CREATIVE || p.getGameMode() == GameMode.SPECTATOR)) return null;
        return e;
    }

    /** Vytahne blok a podiva se pod sebe, aby bylo videt, ze stavi. */
    private void showBlock(Bot b) {
        Mannequin m = b.entity;
        m.getEquipment().setItemInMainHand(new ItemStack(Material.COBBLED_DEEPSLATE));
        m.setRotation(m.getLocation().getYaw(), 78);
        m.swingMainHand();
        b.glance = 0;
        b.cooldown = Math.max(b.cooldown, 8);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (m.isValid()) m.getEquipment().setItemInMainHand(b.kit.items[4]);
        }, 10L);
    }

    private void place(org.bukkit.block.Block block) {
        if (!block.isEmpty()) return;
        boolean attached = false;
        for (var face : new org.bukkit.block.BlockFace[]{org.bukkit.block.BlockFace.DOWN, org.bukkit.block.BlockFace.NORTH,
                org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST}) {
            attached |= block.getRelative(face).getType().isSolid();
        }
        if (!attached) return; // hrac by to do vzduchu nepolozil
        block.setType(Material.COBBLED_DEEPSLATE);
        block.getWorld().playSound(block.getLocation(), Sound.BLOCK_DEEPSLATE_PLACE, 1f, 1f);
    }

    void tick() {
        Iterator<Bot> it = bots.values().iterator();
        List<Bot> snapshot = new ArrayList<>();
        while (it.hasNext()) {
            Bot b = it.next();
            if (!b.entity.isValid()) it.remove();
            else snapshot.add(b);
        }
        for (Bot b : snapshot) if (!b.entity.isDead()) tick(b);
    }

    /** Plynule otaceni misto skoku pohledu. */
    private void look(Mannequin m, float yaw, float pitch, float speed) {
        float cy = m.getLocation().getYaw(), cp = m.getLocation().getPitch();
        float dy = ((yaw - cy) % 360 + 540) % 360 - 180;
        float ny = cy + Math.max(-speed, Math.min(speed, dy * 0.6f));
        float np = cp + Math.max(-speed, Math.min(speed, (pitch - cp) * 0.6f));
        m.setRotation(ny, np);
        m.setBodyYaw(ny);
    }

    /** Plynule zrychlovani, aby se bot nerozjel a nezastavil naraz. */
    private void walk(Mannequin m, Vector want, double y) {
        want = want.clone();
        for (org.bukkit.entity.Entity o : m.getNearbyEntities(1.8, 1.5, 1.8)) {
            if (!(o instanceof Mannequin || o instanceof Player)) continue;
            Vector away = m.getLocation().toVector().subtract(o.getLocation().toVector()).setY(0);
            double gap = away.length();
            if (gap < 0.05) away = new Vector(Math.random() - 0.5, 0, Math.random() - 0.5);
            if (gap < 1.6) want.add(away.normalize().multiply((1.6 - gap) * 0.18));
        }
        double len = Math.hypot(want.getX(), want.getZ());
        if (len > 0.04) {
            double speed = len > 0.235 ? (m.isOnGround() && y < 0.3 ? 0.281 : 0.34) : 0.216;
            want.setX(want.getX() / len * speed).setZ(want.getZ() / len * speed);
        }
        Vector last = momentum.getOrDefault(m.getUniqueId(), want);
        Vector now = new Vector(last.getX() * 0.3 + want.getX() * 0.7, 0, last.getZ() * 0.3 + want.getZ() * 0.7);
        momentum.put(m.getUniqueId(), now);
        m.setVelocity(new Vector(now.getX(), y, now.getZ()));
    }

    private void tick(Bot b) {
        Mannequin m = b.entity;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        b.age++;
        if (b.cooldown > 0) b.cooldown--;
        if (b.age % 20 == 0) nametag(b);
        boolean ground = m.isOnGround();
        if (ground) b.peakY = m.getLocation().getY();
        else b.peakY = Math.max(b.peakY, m.getLocation().getY());
        m.setFallDistance(0);
        if (m.isInsideVehicle()) return;
        clutch(b, ground);
        if (b.stun > 0) { b.stun--; return; }
        if (b.knocked) { // vystreleny macem: ve vzduchu neutoci
            if (!ground) return;
            b.knocked = false;
        }
        if (m.isInWater()) {
            m.setRemainingAir(m.getMaximumAir());
            Vector v = m.getVelocity();
            m.setVelocity(new Vector(v.getX(), 0.22, v.getZ()));
        }

        if (b.drink > 0) {
            if (b.drink % 32 == 0) {
                m.clearActiveItem();
                m.getEquipment().setItemInMainHand(new ItemStack(Material.POTION));
                m.startUsingItem(org.bukkit.inventory.EquipmentSlot.HAND);
            }
            if (b.drink % 6 == 0) m.getWorld().playSound(m.getLocation(), Sound.ENTITY_GENERIC_DRINK, 0.7f, 1f);
            b.drink--;
            if (b.drink == 32) m.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 3600, 1));
            if (b.drink == 0) {
                m.addPotionEffect(new PotionEffect(PotionEffectType.FIRE_RESISTANCE, 9600, 0));
                m.clearActiveItem();
                m.getEquipment().setItemInMainHand(b.kit.items[4]);
            }
            return;
        }
        if (b.eating > 0) {
            if (b.eating % 5 == 0) m.getWorld().playSound(m.getLocation(), Sound.ENTITY_GENERIC_EAT, 1f, 1f);
            if (--b.eating == 0) {
                m.addPotionEffect(new PotionEffect(PotionEffectType.REGENERATION, 100, 1));
                m.addPotionEffect(new PotionEffect(PotionEffectType.ABSORPTION, 2400, 0));
                m.clearActiveItem();
                m.getEquipment().setItemInMainHand(b.kit.items[4]);
            }
        } else if (m.getHealth() < 10 && b.apples > 0) {
            b.apples--;
            b.eating = 32;
            m.getEquipment().setItemInMainHand(new ItemStack(Material.GOLDEN_APPLE));
            m.startUsingItem(org.bukkit.inventory.EquipmentSlot.HAND);
        }

        if (b.age % 15 == 0) pickUp(b);
        if (b.age % 40 == 0) {
            for (org.bukkit.entity.Entity o : m.getNearbyEntities(14, 6, 14)) {
                if (o instanceof org.bukkit.entity.Monster monster && monster.getTarget() == null && monster.hasLineOfSight(m)) {
                    monster.setTarget(m);
                }
            }
        }
        if (b.go != null) { // jde na urcene misto
            Vector to = b.go.toVector().subtract(m.getLocation().toVector()).setY(0);
            if (to.lengthSquared() < 0.6) { b.go = null; b.goTime = 0; return; }
            if (++b.goTime > 900) { m.teleport(b.go); b.go = null; b.goTime = 0; return; }
            look(m, m.getLocation().setDirection(to).getYaw(), 8, 20);
            boolean step = ground && m.getLocation().add(to.clone().normalize().multiply(0.7)).getBlock().getType().isSolid();
            walk(m, to.normalize().multiply(0.216), step ? 0.43 : m.getVelocity().getY());
            return;
        }
        if (b.brain != null && b.brain.team.state != 2) {
            plugin.keepers.idle(b);
            return;
        }
        LivingEntity t = targetOf(b);
        if (t == null && b.follow != null) {
            followOwner(b);
            return;
        }
        Location from = m.getLocation();
        if (t == null || !t.getWorld().equals(from.getWorld()) || from.distanceSquared(t.getLocation()) > 96 * 96) {
            // v klidu se obcas rozhledne, nezira na hrace
            if (b.home != null) wander(b);
            else if (r.nextInt(90) == 0) look(m, from.getYaw() + r.nextFloat(-90, 90), r.nextFloat(-10, 20), 40);
            return;
        }

        if (b.seen == null || --b.react <= 0 || !b.seen.getWorld().equals(t.getWorld()) || b.seen.distanceSquared(t.getEyeLocation()) > 16) {
            b.seen = t.getEyeLocation();
            b.react = 2 + (int) ((1 - b.skill) * 6);
        }
        Vector d = b.seen.toVector().subtract(m.getEyeLocation().toVector());
        Location aim = from.clone().setDirection(d);
        double noise = (1 - b.skill) * 14;
        float wantYaw = aim.getYaw() + (float) (Math.sin((b.age + b.angle * 50) / 7.0) * noise);
        Vector flat = new Vector(d.getX(), 0, d.getZ());
        double dist = flat.length();
        if (dist > 0.01) flat.normalize();

        if (b.archer && dist > 9 && b.eating == 0 && m.hasLineOfSight(t)) {
            m.getEquipment().setItemInMainHand(new ItemStack(Material.BOW));
            look(m, wantYaw, aim.getPitch(), 30);
            walk(m, new Vector(), m.getVelocity().getY());
            if (b.cooldown == 20) m.startUsingItem(org.bukkit.inventory.EquipmentSlot.HAND);
            if (b.cooldown == 0) {
                m.clearActiveItem();
                double miss = (1 - b.skill) * 0.25 + 0.04;
                Vector shot = d.clone().normalize().add(new Vector(r.nextDouble(-miss, miss),
                        dist * 0.006 + r.nextDouble(-miss, miss), r.nextDouble(-miss, miss)));
                m.launchProjectile(org.bukkit.entity.Arrow.class, shot.multiply(2.2));
                m.getWorld().playSound(from, Sound.ENTITY_ARROW_SHOOT, 1f, 1f);
                b.cooldown = 30;
            }
            return;
        }
        if (b.archer && m.getEquipment().getItemInMainHand().getType() == Material.BOW) m.getEquipment().setItemInMainHand(b.kit.items[4]);

        // VroTitan: vzlet na elytre a uder macem shora
        if ((b.rank.equals("vro") || b.rank.equals("titan")) && (b.flight > 0 || (ground && dist > 9 && b.cooldown == 0 && b.eating == 0))) {
            var eq = m.getEquipment();
            if (b.flight == 0) { // raketa nahoru
                b.flight = 70;
                b.chestplate = eq.getChestplate();
                eq.setChestplate(new ItemStack(Material.ELYTRA));
                eq.setItemInMainHand(new ItemStack(Material.FIREWORK_ROCKET));
                m.setVelocity(new Vector(0, 1.5, 0));
                m.getWorld().playSound(from, Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 1f);
                return;
            }
            b.flight--;
            m.getWorld().spawnParticle(Particle.FIREWORK, m.getLocation(), 2);
            if (b.flight > 50) {
                m.setGliding(true);
                m.setVelocity(flat.clone().multiply(0.25).setY(0.85));
            } else if (b.flight > 42) { // chestplate a pohled dolu na cil
                m.setGliding(false);
                eq.setChestplate(b.chestplate);
                look(m, wantYaw, aim.getPitch(), 45);
            } else {
                if (b.flight == 42) { // druha raketa
                    eq.setChestplate(new ItemStack(Material.ELYTRA));
                    m.getWorld().playSound(m.getLocation(), Sound.ENTITY_FIREWORK_ROCKET_LAUNCH, 1f, 1.2f);
                }
                look(m, wantYaw, aim.getPitch(), 30);
                if (d.length() < 3.6 || ground || b.flight == 0) {
                    b.flight = 0;
                    b.cooldown = 3;
                    m.setGliding(false);
                    eq.setChestplate(b.chestplate);
                    eq.setItemInMainHand(b.kit.items[4]);
                    if (d.length() < 4.2 && m.hasLineOfSight(t)) hit(b, t, false);
                } else {
                    m.setGliding(true);
                    m.setVelocity(d.clone().normalize().multiply(1.0));
                }
            }
            return;
        }

        if (b.kit.style == Kits.Style.MACE) { // na zemi mec, ve vzduchu mace
            Material want = ground && b.wind == 0 && b.cooldown > 0 && dist < 3.5 ? Material.NETHERITE_SWORD : Material.MACE;
            if (b.eating == 0 && b.flight == 0 && m.getEquipment().getItemInMainHand().getType() != want) {
                m.getEquipment().setItemInMainHand(want == Material.MACE ? b.kit.items[4] : new ItemStack(want));
            }
        }
        // mace: nejdriv se podiva pod sebe, pak hodi wind charge
        if (b.kit.style == Kits.Style.MACE && b.wind == 0 && ground && b.cooldown == 0 && b.eating == 0 && dist > 1.5 && dist < 9) b.wind = 7;
        if (b.wind > 0) {
            b.wind--;
            if (b.wind > 0) {
                look(m, wantYaw, 89, 45);
                walk(m, flat.clone().multiply(0.2), m.getVelocity().getY());
            } else if (ground) {
                m.swingMainHand();
                m.getWorld().playSound(from, Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 1f);
                m.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL, from, 1);
                m.setVelocity(flat.clone().multiply(Math.min(0.55, dist / 14)).setY(1.15));
                b.cooldown = 8;
            }
            return;
        }
        if (b.glance > 0) b.glance--;
        else if (dist > 4 && b.cooldown > 3 && r.nextInt(25) == 0) b.glance = r.nextInt(8, 20);
        if (b.glance > 0 && dist > 4) {
            float side2 = (float) ((b.angle > 0 ? 1 : -1) * 35);
            look(m, aim.getYaw() + side2, b.glance % 14 < 7 ? 12 : -4, 14);
        } else {
            look(m, wantYaw, aim.getPitch(), (float) (12 + b.skill * 25));
        }

        if (--b.strafeTimer <= 0) {
            b.strafe = r.nextInt(3) - 1;
            b.strafeTimer = r.nextInt(8, 30);
        }
        Vector side = new Vector(-flat.getZ(), 0, flat.getX()).multiply(b.strafe);
        Vector move;
        if (b.eating > 0) move = flat.clone().multiply(-0.28);
        else if (dist > 6) move = flat.clone().rotateAroundY(b.angle * 0.5).multiply(0.3);
        else if (dist > 2.6) move = flat.clone().multiply(0.24).add(side.clone().multiply(0.08));
        else move = side.clone().multiply(0.17).add(flat.clone().multiply(dist < 1.9 ? -0.14 : 0.02));
        if (b.tap > 0) { // po zasahu kratce pusti W, aby mel dalsi ranu s odhozenim
            b.tap--;
            move = side.clone().multiply(0.12).subtract(flat.clone().multiply(0.1));
        }
        // obchazeni prekazek
        if (dist > 3 && b.eating == 0) {
            if (b.age % 8 == 0) b.way = PathFinder.clear(from, t.getLocation()) ? null : PathFinder.next(from, t.getLocation());
            if (b.way != null && b.way.getWorld().equals(from.getWorld())) {
                Vector to = b.way.toVector().subtract(from.toVector());
                double up = to.getY();
                to.setY(0);
                if (to.lengthSquared() > 0.05) {
                    move = to.normalize().multiply(0.25);
                    look(m, m.getLocation().setDirection(move).getYaw(), 6, 30);
                    if (up > 0.5 && ground) m.setVelocity(m.getVelocity().setY(0.43));
                }
            }
        } else {
            b.way = null;
        }
        if (m.hasPotionEffect(PotionEffectType.SPEED)) move.multiply(1.2);

        double y = m.getVelocity().getY();
        boolean wall = move.lengthSquared() > 0.001
                && from.clone().add(move.clone().normalize().multiply(0.7)).getBlock().getType().isSolid();
        if (ground) {
            if (wall) y = 0.45;
            else if (dist > 7 && b.eating == 0 && b.age % 13 == 0) y = 0.42; // sprint jump
            else if (b.kit.style != Kits.Style.MACE && b.cooldown == 5 && dist < 3.8 && r.nextDouble() < b.skill) y = 0.42;
            b.stuck = wall ? b.stuck + 1 : 0;
        }
        if (b.stuck > 20 && ground) { // zaseknuty: vykope se, nebo se vystavi nahoru
            org.bukkit.block.Block eye = m.getEyeLocation().add(flat.clone().multiply(0.8)).getBlock();
            if (eye.getType().isSolid() && eye.getType().getHardness() >= 0 && !(eye.getState() instanceof org.bukkit.block.Container)) {
                m.swingMainHand();
                eye.breakNaturally(true);
                b.stuck = 0;
            }
        }
        boolean build = (t.getLocation().getY() - from.getY() > 2.5 && dist < 4) || (b.eating > 0 && b.brain != null);
        if (build && ground && b.age % 24 == 0) {
            y = 0.5;
            org.bukkit.block.Block feet = from.getBlock();
            showBlock(b);
            Bukkit.getScheduler().runTaskLater(plugin, () -> place(feet), 5L);
        }
        if (!ground && move.lengthSquared() > 0.01 && b.age % 7 == 0 && b.peakY - from.getY() < 1.5 && t.getLocation().getY() >= from.getY() - 2) {
            org.bukkit.block.Block ahead = from.clone().add(move.clone().normalize().multiply(0.6)).add(0, -1, 0).getBlock();
            if (ahead.getRelative(0, -3, 0).isEmpty() && ahead.getRelative(0, -6, 0).isEmpty()) {
                showBlock(b);
                place(ahead);
            }
        }
        walk(m, move, y);

        double reach = 2.9 + b.skill * 0.4;
        if (b.eating == 0 && b.cooldown == 0 && m.getEyeLocation().distance(t.getEyeLocation()) < reach && m.hasLineOfSight(t)) {
            if (r.nextDouble() > 0.55 + b.skill * 0.4) { // netrefil
                m.swingMainHand();
                b.cooldown = 10;
                return;
            }
            if (b.skill > 0.6 && !b.owner.equals(Kingdom.OWNER) && r.nextInt(14) == 0 && t.getLocation().getBlock().isEmpty()
                    && t.getLocation().getBlock().getRelative(0, -1, 0).getType().isSolid()) {
                t.getLocation().getBlock().setType(Material.COBWEB);
                m.swingOffHand();
            }
            hit(b, t, ground);
            if (b.kit.style == Kits.Style.SWORD && r.nextDouble() < b.skill) b.tap = 4;
        }
    }

    /** Klidny zivot: chodi po okoli, obcas skoci, zastavi se nebo 2x zashiftuje. */
    private void wander(Bot b) {
        Mannequin m = b.entity;
        ThreadLocalRandom r = ThreadLocalRandom.current();
        if (b.sneak > 0) {
            b.sneak--;
            if (b.sneak % 5 == 0) m.setPose((b.sneak / 5) % 2 == 1 ? org.bukkit.entity.Pose.SNEAKING : org.bukkit.entity.Pose.STANDING, true);
        }
        if (b.prisoner) { // vezen uvidi hrace: pritiskne se ke zdi a skace
            for (Player p : m.getWorld().getPlayers()) {
                if (p.getGameMode() == GameMode.SPECTATOR || p.getLocation().distanceSquared(m.getLocation()) > 64 || !m.hasLineOfSight(p)) continue;
                Vector away = m.getLocation().toVector().subtract(p.getLocation().toVector()).setY(0).normalize().multiply(0.2);
                look(m, m.getLocation().setDirection(away.clone().multiply(-1)).getYaw(), 0, 30);
                walk(m, away, m.isOnGround() && b.age % 12 == 0 ? 0.42 : m.getVelocity().getY());
                return;
            }
        }
        if (b.stations == null) findStations(b);
        if (b.pause > 0) {
            if (--b.pause == 0) leaveStation(b);
            if (r.nextInt(60) == 0) m.swingMainHand();
            if (r.nextInt(70) == 0) look(m, m.getLocation().getYaw() + r.nextFloat(-90, 90), r.nextFloat(-10, 45), 50);
            return;
        }
        if (b.goal == null) {
            if (b.route != null) b.goal = b.route[b.leg = 1 - b.leg];
            else if (!b.stations.isEmpty() && r.nextBoolean()) {
                b.station = b.stations.get(r.nextInt(b.stations.size()));
                b.goal = b.station.getLocation().add(0.5, 0, 1.6);
            } else b.goal = b.home.clone().add(r.nextDouble(-9, 9), 0, r.nextDouble(-9, 9));
        }
        Vector d = b.goal.toVector().subtract(m.getLocation().toVector()).setY(0);
        if (d.lengthSquared() < 1.5 || (b.route == null && r.nextInt(200) == 0)) {
            if (d.lengthSquared() < 1.5) useStation(b);
            b.goal = null;
            b.pause = r.nextInt(20, 120);
            if (r.nextInt(5) == 0) b.sneak = 20;
            return;
        }
        look(m, m.getLocation().setDirection(d).getYaw(), r.nextFloat(-2, 8), 14);
        double y = m.getVelocity().getY();
        Vector step = d.normalize().multiply(b.skill > 0.7 ? 0.24 : 0.14);
        if (m.isOnGround() && (m.getLocation().add(step.clone().normalize().multiply(0.7)).getBlock().getType().isSolid()
                || (b.skill > 0.8 && r.nextInt(25) == 0))) y = 0.43;
        walk(m, step, y);
    }

    private void findStations(Bot b) {
        b.stations = new ArrayList<>();
        if (b.prisoner || b.route != null) return;
        var center = b.home.getBlock();
        for (int x = -10; x <= 10; x++) {
            for (int z = -10; z <= 10; z++) {
                var block = center.getRelative(x, 0, z);
                Material t = block.getType();
                if (t == Material.CHEST || t == Material.CRAFTING_TABLE || t == Material.FURNACE
                        || t == Material.ENDER_CHEST || t == Material.CRIMSON_PLANKS) b.stations.add(block);
            }
        }
    }

    /** Dojde k truhle, ponku, peci nebo stanku a neco tam dela. */
    private void useStation(Bot b) {
        if (b.station == null) return;
        Mannequin m = b.entity;
        Location target = b.station.getLocation().add(0.5, 0.5, 0.5);
        m.setRotation(m.getLocation().setDirection(target.toVector().subtract(m.getLocation().toVector())).getYaw(), 35);
        m.swingMainHand();
        if (b.station.getState() instanceof org.bukkit.block.Lidded lid) lid.open();
        if (b.station.getType() == Material.FURNACE) m.getWorld().playSound(target, Sound.BLOCK_FURNACE_FIRE_CRACKLE, 1f, 1f);
        if (b.station.getType() == Material.CRIMSON_PLANKS) { // obchod mezi boty
            var item = m.getWorld().dropItem(m.getEyeLocation(), new ItemStack(Material.GOLD_INGOT));
            item.setPickupDelay(32767);
            item.setCanMobPickup(false);
            item.setVelocity(target.toVector().subtract(m.getLocation().toVector()).normalize().multiply(0.2));
            Bukkit.getScheduler().runTaskLater(plugin, item::remove, 30L);
        }
    }

    private void leaveStation(Bot b) {
        if (b.station != null && b.station.getState() instanceof org.bukkit.block.Lidded lid) lid.close();
        b.station = null;
    }

    /** Jde za hracem: sprintuje, skace a zastavi se, kdyz on stoji. */
    private void followOwner(Bot b) {
        Mannequin m = b.entity;
        Player p = Bukkit.getPlayer(b.follow);
        if (p == null || !p.getWorld().equals(m.getWorld())) return;
        double dist = p.getLocation().distance(m.getLocation());
        if (dist > 64) { m.teleport(p.getLocation().add(-2, 0, -2)); return; }
        if (dist < 3.2) {
            if (b.age % 70 == 0) look(m, p.getLocation().getYaw(), 8, 40);
            return;
        }
        Location step = dist > 5 && !PathFinder.clear(m.getLocation(), p.getLocation())
                ? PathFinder.next(m.getLocation(), p.getLocation()) : null;
        Vector d = (step != null ? step : p.getLocation()).toVector().subtract(m.getLocation().toVector()).setY(0);
        if (d.lengthSquared() < 0.01) return;
        d.normalize();
        boolean sprint = dist > 6 || p.isSprinting();
        look(m, m.getLocation().setDirection(d).getYaw(), 5, 18);
        double y = m.getVelocity().getY();
        if (m.isOnGround() && (m.getLocation().add(d.clone().multiply(0.7)).getBlock().getType().isSolid()
                || (sprint && !p.isOnGround() && b.age % 6 == 0))) y = 0.43;
        walk(m, d.multiply(sprint ? 0.29 : 0.18), y);
    }

    private void pickUp(Bot b) {
        for (org.bukkit.entity.Entity o : b.entity.getNearbyEntities(1.3, 1, 1.3)) {
            if (o instanceof org.bukkit.entity.Item item && item.getPickupDelay() <= 0 && item.canMobPickup() && b.picked.size() < 36) {
                b.picked.add(item.getItemStack().clone());
                item.remove();
                b.entity.getWorld().playSound(b.entity.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.3f, 1.4f);
            }
        }
    }

    /** Cil skupiny z menu: 0 posledni zasah, 1 vybrany hrac, 2 vsichni okolo, 3 jen kdyz je nekdo hitne. */
    void order(Bot b, int mode, String target) {
        b.mode = mode;
        if (mode == 1) b.forced = UUID.fromString(target);
    }

    /** Zasah do jednoho bota posle celou jeho skupinu na utocnika. */
    void revenge(Bot victim, Player attacker) {
        for (Bot b : bots.values()) {
            if (b.owner.equals(victim.owner) && b.brain == null) b.forced = attacker.getUniqueId();
        }
    }

    private void clutch(Bot b, boolean ground) {
        Mannequin m = b.entity;
        if (ground) b.clutched = false;
        else if (!b.clutched && b.peakY - m.getLocation().getY() > 10 && m.getVelocity().getY() < -0.5
                && m.getWorld().rayTraceBlocks(m.getLocation(), new Vector(0, -1, 0), 20) != null) {
            b.clutched = true;
            look(m, m.getLocation().getYaw(), 89, 90);
            m.swingMainHand();
            m.getWorld().spawn(m.getLocation().add(0, -0.5, 0), org.bukkit.entity.EnderPearl.class, pe -> {
                pe.getPersistentDataContainer().set(new NamespacedKey(plugin, "clutch"),
                        org.bukkit.persistence.PersistentDataType.STRING, m.getUniqueId().toString());
                pe.setVelocity(new Vector(0, -1.8, 0));
            });
        }
    }

    /** V davu jsou jmena videt jen zblizka. */
    private void nametag(Bot b) {
        if (b.kit.style == Kits.Style.INVIS) return;
        Mannequin m = b.entity;
        long crowd = m.getNearbyEntities(24, 12, 24).stream().filter(e -> bots.containsKey(e.getUniqueId())).count();
        boolean close = m.getWorld().getPlayers().stream()
                .anyMatch(p -> p.getLocation().distanceSquared(m.getLocation()) < 100);
        m.setCustomNameVisible(crowd < 10 || close);
    }

    private void hit(Bot b, LivingEntity t, boolean ground) {
        Mannequin m = b.entity;
        ItemStack w = m.getEquipment().getItemInMainHand();
        String type = w.getType().name();
        double dmg = 2;
        if (type.endsWith("_SWORD")) dmg = type.startsWith("NETHERITE") ? 8 : type.startsWith("DIAMOND") ? 7 : 6;
        else if (type.endsWith("_AXE")) dmg = type.startsWith("NETHERITE") ? 10 : 9;
        else if (w.getType() == Material.MACE) dmg = 6;
        int sharp = w.getEnchantmentLevel(Enchantment.SHARPNESS);
        if (sharp > 0) dmg += 0.5 * sharp + 0.5;

        double fall = b.peakY - m.getLocation().getY();
        if (b.rank.equals("titan") && w.getType() == Material.MACE && !ground) dmg += 6;
        boolean falling = !ground && m.getVelocity().getY() < -0.05;
        if (w.getType() == Material.MACE && falling && fall > 1.5) {
            dmg += 4 * Math.min(fall, 3) + 2 * Math.max(0, Math.min(fall, 8) - 3)
                    + 0.5 * fall * w.getEnchantmentLevel(Enchantment.DENSITY);
            m.getWorld().playSound(t.getLocation(), Sound.ITEM_MACE_SMASH_AIR, 1f, 1f);
            b.peakY = m.getLocation().getY();
        } else if (falling) {
            dmg *= 1.5;
            m.getWorld().spawnParticle(Particle.CRIT, t.getEyeLocation(), 12);
        }
        var strength = m.getPotionEffect(PotionEffectType.STRENGTH);
        if (strength != null) dmg += 3 * (strength.getAmplifier() + 1);
        m.swingMainHand();
        if (b.kit.style == Kits.Style.AXE && t instanceof Player p && p.isBlocking()) p.setCooldown(Material.SHIELD, 100);
        t.damage(dmg, m);
        if (w.getType() == Material.MACE && falling && fall > 1.5 && w.getEnchantmentLevel(Enchantment.WIND_BURST) > 0) {
            m.getWorld().spawnParticle(Particle.GUST_EMITTER_SMALL, m.getLocation(), 1);
            m.getWorld().playSound(m.getLocation(), Sound.ENTITY_WIND_CHARGE_WIND_BURST, 1f, 1f);
            m.setVelocity(new Vector(0, 1.15, 0));
            b.peakY = m.getLocation().getY();
        }
        b.cooldown = switch (b.kit.style) {
            case AXE -> 22;
            case MACE -> 30;
            default -> 12;
        };
        if (b.rank.equals("waitfull") || b.rank.equals("titan")) b.cooldown = 9;
    }
}
