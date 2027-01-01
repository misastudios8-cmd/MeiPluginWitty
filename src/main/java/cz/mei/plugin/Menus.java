package cz.mei.plugin;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class Menus implements Listener {
    static final class Menu implements InventoryHolder {
        Inventory inv;
        final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
        final Set<Integer> editable = new HashSet<>();

        Menu(int rows, String title) {
            inv = Bukkit.createInventory(this, rows * 9, Component.text(title, NamedTextColor.DARK_PURPLE));
            ItemStack glass = icon(Material.BLACK_STAINED_GLASS_PANE, " ");
            for (int i = 0; i < rows * 9; i++) inv.setItem(i, glass);
        }

        void button(int slot, Material m, String name, Consumer<ClickType> action, String... lore) {
            inv.setItem(slot, icon(m, name, lore));
            actions.put(slot, action);
        }

        @Override public Inventory getInventory() { return inv; }
    }

    private static final class Setup {
        Bots.Type type = Bots.Type.NORMAL;
        String kit = "sword";
        int count = 10, mode;
        int targetIndex;
    }

    private static final class Stasis {
        String world;
        int x, y, z;
    }

    private final Main plugin;
    private final Map<UUID, Consumer<String>> prompts = new ConcurrentHashMap<>();
    private final Map<UUID, Setup> setups = new HashMap<>();
    private final Map<UUID, Stasis> stasis = new HashMap<>();

    Menus(Main plugin) { this.plugin = plugin; }

    static ItemStack icon(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.ITALIC, false));
        List<Component> lines = new ArrayList<>();
        for (String s : lore) lines.add(Component.text(s, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
        meta.lore(lines);
        meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES);
        it.setItemMeta(meta);
        return it;
    }

    private void ask(Player p, String question, Consumer<String> answer) {
        p.closeInventory();
        Main.msg(p, question + " (napiš do chatu, 'zrusit' = konec)");
        prompts.put(p.getUniqueId(), answer);
    }

    void main(Player p) {
        Menu m = new Menu(5, "✦ MeiPlugin ✦");
        m.button(10, Material.GOAT_HORN, "Call Horn", c -> setup(p, true), "Portály a příchod botů");
        m.button(12, Material.ENDER_PEARL, "Pearl Orbital", c -> setup(p, false), "Perly v kruhu z nebe");
        m.button(14, Material.TOTEM_OF_UNDYING, "Totem Stasis", c -> totem(p), "Teleport po popnutí");
        m.button(16, Material.SCULK_CATALYST, "Underworld", c -> builders(p), "Kdo tam smí kopat a stavět");
        m.button(22, Material.NETHER_STAR, "Další věci", c -> extras(p), "Pomocník, lovec, král");
        m.button(28, Material.PLAYER_HEAD, "Aktivní boti", c -> botList(p, 0), "Přejmenovat / odstranit");
        m.button(30, Material.DIAMOND_CHESTPLATE, "Kity", c -> kitList(p), "Upravit / vytvořit");
        m.button(32, Material.NAME_TAG, "Jména", c -> namesMenu(p), "Vlastní jména botů");
        m.button(34, Material.BARRIER, "Odstranit všechny boty", c -> plugin.bots.removeAll());
        m.button(40, Material.BOOK, "Příkazy", c -> { p.closeInventory(); p.performCommand("bot"); });
        p.openInventory(m.inv);
    }

    private void setup(Player p, boolean horn) {
        Setup s = setups.computeIfAbsent(p.getUniqueId(), k -> new Setup());
        Menu m = new Menu(3, horn ? "Call Horn" : "Pearl Orbital");
        m.button(10, Material.ZOMBIE_HEAD, "Typ: " + s.type, c -> {
            s.type = Bots.Type.values()[(s.type.ordinal() + 1) % Bots.Type.values().length];
            setup(p, horn);
        }, "Klik = další typ");
        m.button(11, Material.IRON_SWORD, "Kit: " + s.kit, c -> {
            List<String> k = new ArrayList<>(plugin.kits.all.keySet());
            s.kit = k.get((k.indexOf(s.kit) + 1) % k.size());
            setup(p, horn);
        }, "Klik = další kit");
        m.button(13, Material.REPEATER, "Počet: " + s.count, c -> {
            int step = c.isShiftClick() ? 10 : 1;
            s.count = Math.max(1, Math.min(plugin.bots.max(), s.count + (c.isRightClick() ? -step : step)));
            setup(p, horn);
        }, "Levý +1, pravý -1", "Shift = po 10");
        if (horn) {
            m.button(15, Material.NAME_TAG, "Jméno vůdce: " + plugin.getConfig().getString("leader", "_________"),
                    c -> ask(p, "Jak se má jmenovat?", text -> {
                        plugin.getConfig().set("leader", text);
                        plugin.saveConfig();
                        setup(p, true);
                    }));
        }
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        Player target = online.get(Math.floorMod(s.targetIndex, online.size()));
        String[] modes = {"koho jsi naposledy hitnul", "hráč: " + target.getName(), "všichni v okolí", "jen když je někdo hitne"};
        m.button(16, Material.TARGET, "Cíl: " + modes[s.mode], c -> {
            if (c.isRightClick()) s.targetIndex++;
            else s.mode = (s.mode + 1) % 4;
            setup(p, horn);
        }, "Levý = režim", "Pravý = jiný hráč (i ty)");
        m.button(22, Material.LIME_CONCRETE, "Potvrdit a dát item", c -> {
            String order = s.mode + ";" + target.getUniqueId();
            if (horn) plugin.events.giveHorn(p, s.type, s.kit, s.count, order);
            else plugin.events.givePearlRod(p, s.type, s.kit, s.count, order);
            p.closeInventory();
        });
        m.button(18, Material.ARROW, "Zpět", c -> main(p));
        p.openInventory(m.inv);
    }

    private void totem(Player p) {
        Stasis s = stasis.computeIfAbsent(p.getUniqueId(), k -> {
            Stasis n = new Stasis();
            n.world = p.getWorld().getName();
            n.x = p.getLocation().getBlockX();
            n.y = p.getLocation().getBlockY();
            n.z = p.getLocation().getBlockZ();
            return n;
        });
        Menu m = new Menu(3, "Totem Stasis");
        m.button(11, Material.COMPASS, "Souřadnice: " + s.x + " " + s.y + " " + s.z,
                c -> ask(p, "Napiš X Y Z, třeba 100 70 -200", text -> {
                    String[] a = text.trim().split("\\s+");
                    try {
                        int x = Integer.parseInt(a[0]), y = Integer.parseInt(a[1]), z = Integer.parseInt(a[2]);
                        s.x = x; s.y = y; s.z = z;
                    } catch (RuntimeException ex) {
                        Main.msg(p, "Špatný formát.");
                    }
                    totem(p);
                }));
        m.button(13, Material.GRASS_BLOCK, "Dimenze: " + s.world, c -> {
            String base = Bukkit.getWorlds().get(0).getName();
            List<String> w = List.of(base, base + "_nether", base + "_the_end");
            s.world = w.get((w.indexOf(s.world) + 1) % w.size());
            totem(p);
        }, "Overworld / Nether / End");
        m.button(15, Material.PLAYER_HEAD, "Použít moji pozici", c -> {
            stasis.remove(p.getUniqueId());
            totem(p);
        });
        m.button(22, Material.LIME_CONCRETE, "Potvrdit a dát totem", c -> {
            plugin.events.giveTotem(p, s.world, s.x, s.y, s.z);
            p.closeInventory();
        });
        m.button(18, Material.ARROW, "Zpět", c -> main(p));
        p.openInventory(m.inv);
    }

    private void builders(Player p) {
        Menu m = new Menu(6, "Underworld: kdo smí stavět");
        int i = 0;
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (other.isOp() || i >= 45) continue;
            boolean can = plugin.under.canBuild(other.getUniqueId());
            m.button(i++, can ? Material.LIME_CONCRETE : Material.RED_CONCRETE, other.getName(), c -> {
                plugin.under.toggleBuilder(other.getUniqueId());
                builders(p);
            }, can ? "SMÍ kopat a stavět" : "Nesmí (adventure)", "Klik = přepnout");
        }
        m.button(49, Material.ARROW, "Zpět", c -> main(p), "OP hráči smí vždy");
        m.button(52, Material.HAPPY_GHAST_SPAWN_EGG, "Zkusit jezdce na ghastovi", c -> {
            if (Keepers.under(p.getLocation())) plugin.keepers.spawnRider(p);
            else Main.msg(p, "Musíš být v Underworldu.");
        });
        m.button(51, Material.EMERALD, "Zkusit jezdce v Overworldu", c -> {
            p.closeInventory();
            if (p.getWorld().getEnvironment() == org.bukkit.World.Environment.NORMAL) plugin.hunters.spawn(p);
            else Main.msg(p, "Jen v Overworldu.");
        }, "Utoci jen na hrace v survivalu");
        m.button(53, Material.COMPASS, "Vzácná místa (teleport)", c -> places(p));
        p.openInventory(m.inv);
    }

    private void places(Player p) {
        Menu m = new Menu(3, "Vzácná místa");
        int slot = 9;
        for (Landmarks.Type t : Landmarks.Type.values()) {
            m.button(slot++, t.icon, t.name(), c -> {
                var nether = Bukkit.getWorlds().stream()
                        .filter(w -> w.getEnvironment() == org.bukkit.World.Environment.NETHER).findFirst().orElse(null);
                if (nether == null) return;
                var s = Landmarks.nearest(nether.getSeed(), t, p.getLocation().getBlockX(), p.getLocation().getBlockZ());
                if (s == null) { Main.msg(p, "Nenalezeno."); return; }
                p.closeInventory();
                var to = t == Landmarks.Type.CHODBY
                        ? new org.bukkit.Location(nether, s.x() + 16.5, Landmarks.Y + 2, s.z() + 55.5, 180, 0)
                        : new org.bukkit.Location(nether, s.x() + 0.5, Landmarks.Y + 2, s.z() + 70.5, 180, 0);
                nether.getChunkAtAsync(to).thenAccept(chunk -> p.teleportAsync(to));
            }, "Teleport k nejbližšímu");
        }
        m.button(22, Material.ARROW, "Zpět", c -> builders(p));
        m.button(24, Material.ORANGE_BANNER, "TheThroneTitan", c -> {
            Bukkit.getWorlds().stream().filter(w -> w.getEnvironment() == org.bukkit.World.Environment.NETHER).findFirst().ifPresent(w -> {
                p.closeInventory();
                var to = new org.bukkit.Location(w, Kingdom.X2 + 0.5, Kingdom.Y + 1, Kingdom.Z2 + 110.5, 180, 0);
                w.getChunkAtAsync(to).thenAccept(chunk -> p.teleportAsync(to));
            });
        }, "Druhy hrad (10000 10000)");
        m.button(26, Material.NETHERITE_HELMET, "VroTitan Kingdom", c -> {
            Bukkit.getWorlds().stream().filter(w -> w.getEnvironment() == org.bukkit.World.Environment.NETHER).findFirst().ifPresent(w -> {
                p.closeInventory();
                var to = new org.bukkit.Location(w, Kingdom.X + 0.5, Kingdom.Y + 1, Kingdom.Z + Kingdom.W + 104.5, 180, 0);
                w.getChunkAtAsync(to).thenAccept(chunk -> p.teleportAsync(to));
            });
        }, "Karneval před hradem");
        p.openInventory(m.inv);
    }

    private static final class HelperSetup {
        String name = "rustypanda";
        boolean friendly = true;
        int target;
    }

    private final Map<UUID, HelperSetup> helpers = new HashMap<>();

    private void extras(Player p) {
        HelperSetup s = helpers.computeIfAbsent(p.getUniqueId(), k -> new HelperSetup());
        List<Player> online = new ArrayList<>(Bukkit.getOnlinePlayers());
        Player target = online.get(Math.floorMod(s.target, online.size()));
        Menu m = new Menu(3, "Další věci");
        m.button(10, Material.NAME_TAG, "Jméno: " + s.name, c -> ask(p, "Jméno bota? (max 16)", text -> {
            if (text.matches("[A-Za-z0-9_]{1,16}")) s.name = text;
            else Main.msg(p, "Jen písmena, čísla a _.");
            extras(p);
        }));
        m.button(11, s.friendly ? Material.LIME_DYE : Material.RED_DYE, s.friendly ? "Přátelský pomocník" : "Nepřátelský lovec", c -> {
            s.friendly = !s.friendly;
            extras(p);
        });
        m.button(12, Material.TARGET, "Lovec jde po: " + target.getName(), c -> { s.target++; extras(p); });
        m.button(14, Material.GOAT_HORN, "Dát horn", c -> {
            plugin.helper.giveHorn(p, s.name, s.friendly, target.getUniqueId());
            p.closeInventory();
        }, "Portál za 40 s, vyleze za dalších 5 s");
        boolean sight = plugin.getConfig().getBoolean("titan-attack-armored", false);
        m.button(16, Material.ORANGE_BANNER, "TheThroneTitan stráže: " + (sight ? "útočí na armor" : "jen když je hitneš"), c -> {
            plugin.getConfig().set("titan-attack-armored", !sight);
            plugin.saveConfig();
            extras(p);
        });
        boolean random = plugin.getConfig().getBoolean("random-spawns", true);
        m.button(4, random ? Material.LIME_CONCRETE : Material.RED_CONCRETE, "Náhodní boti: " + (random ? "zapnuto" : "vypnuto"), c -> {
            plugin.getConfig().set("random-spawns", !random);
            plugin.saveConfig();
            if (random) plugin.bots.removeAll();
            extras(p);
        }, "Nullové, strážci, banditi, ghast", "Vypnutí odstraní i stávající boty");
        m.button(2, Material.DRAGON_EGG, "Cesta k Halastairovi (test)", c -> {
            var nether = Bukkit.getWorlds().stream()
                    .filter(w -> w.getEnvironment() == org.bukkit.World.Environment.NETHER).findFirst().orElse(null);
            if (nether == null) return;
            var to = c.isShiftClick() ? new org.bukkit.Location(nether, 700000.5, -490, 700002.5, 180, 0)
                    : c.isRightClick() ? new org.bukkit.Location(nether, 500000.5, -439, 500030.5, 180, 0)
                    : new org.bukkit.Location(nether, Halls.X0 + 16.5, -491, Halls.voidWallZ() + 8.5, 180, 0);
            p.closeInventory();
            nether.getChunkAtAsync(to).thenAccept(chunk -> p.teleportAsync(to));
        }, "Levý = před černou místnost", "Pravý = ostrov s drakem", "Shift = síň soch");
        m.button(0, Material.WRITABLE_BOOK, "Psát za hráče", c -> ask(p, "Za jaké jméno? (max 16)", who -> {
            if (!who.matches("[A-Za-z0-9_]{1,16}")) { Main.msg(p, "Neplatné jméno."); return; }
            ask(p, "Co má napsat?", text -> {
                Bukkit.broadcast(net.kyori.adventure.text.Component.text("<" + who + "> " + text));
                plugin.getLogger().info(p.getName() + " napsal jako " + who + ": " + text);
            });
        }));
        m.button(1, Material.LIGHTNING_ROD, "Prut: 5 s blesků na " + target.getName(), c -> {
            p.getInventory().addItem(plugin.saga.rod(target.getUniqueId(), target.getName(), !c.isRightClick()));
            p.closeInventory();
        }, "Levý = 5 s, pravý = 1 blesk", "Cíl změníš tlačítkem s terčem");
        m.button(3, Material.NETHERITE_SWORD, "Respawn Agyla", c -> plugin.saga.resetAgyl());
        m.button(5, Material.OAK_PRESSURE_PLATE, "Reset šachů", c -> plugin.saga.resetChess());
        m.button(6, Material.PURPLE_STAINED_GLASS, "Obnovit most", c -> plugin.saga.resetBridge());
        String[] parts = {"pád z nebe", "moře", "drak", "hroby a Agyl", "truhly", "šachy", "síň Forge"};
        int part = saga.getOrDefault(p.getUniqueId(), 0);
        m.button(8, Material.ENDER_EYE, "Test: " + parts[part], c -> {
            if (c.isRightClick()) {
                saga.put(p.getUniqueId(), (part + 1) % parts.length);
                extras(p);
            } else {
                p.closeInventory();
                plugin.saga.test(p, part);
            }
        }, "Levý = teleport", "Pravý = další část");
        m.button(22, Material.ARROW, "Zpět", c -> main(p));
        p.openInventory(m.inv);
    }

    private final Map<UUID, Integer> saga = new HashMap<>();

    private void botList(Player p, int page) {
        Menu m = new Menu(6, "Aktivní boti (strana " + (page + 1) + ")");
        List<String> names = plugin.bots.names();
        for (int i = 0; i < 45 && page * 45 + i < names.size(); i++) {
            String n = names.get(page * 45 + i);
            m.button(i, Material.PLAYER_HEAD, n, c -> {
                if (c.isRightClick()) {
                    plugin.bots.remove(n);
                    botList(p, page);
                } else {
                    ask(p, "Nové jméno pro " + n + "?", text -> {
                        plugin.bots.rename(n, text);
                        botList(p, page);
                    });
                }
            }, "Levý = přejmenovat", "Pravý = odstranit");
        }
        if (page > 0) m.button(45, Material.ARROW, "Předchozí", c -> botList(p, page - 1));
        if ((page + 1) * 45 < names.size()) m.button(53, Material.ARROW, "Další", c -> botList(p, page + 1));
        m.button(49, Material.OAK_DOOR, "Zpět", c -> main(p));
        p.openInventory(m.inv);
    }

    private void kitList(Player p) {
        Menu m = new Menu(6, "Kity");
        int i = 0;
        for (Kits.Kit k : plugin.kits.all.values()) {
            if (i >= 45) break;
            ItemStack w = k.items[4];
            m.button(i++, w == null ? Material.STICK : w.getType(), k.name, c -> editor(p, k.copy()), "Styl: " + k.style);
        }
        m.button(49, Material.EMERALD, "Vytvořit nový kit", c -> ask(p, "Název kitu? (bez mezer)", text -> {
            String name = text.toLowerCase();
            if (!name.matches("[a-z0-9_-]{1,20}") || plugin.kits.get(name) != null || plugin.kits.all.size() >= 45) {
                Main.msg(p, "Název není platný nebo už existuje.");
                kitList(p);
            } else {
                editor(p, new Kits.Kit(name));
            }
        }));
        m.button(45, Material.ARROW, "Zpět", c -> main(p));
        p.openInventory(m.inv);
    }

    private void editor(Player p, Kits.Kit k) {
        Menu m = new Menu(3, "Kit: " + k.name);
        String[] labels = {"Helma", "Hrudník", "Kalhoty", "Boty", "Zbraň", "Druhá ruka", "Jablka"};
        for (int i = 0; i < 7; i++) {
            m.inv.setItem(1 + i, icon(Material.PURPLE_STAINED_GLASS_PANE, labels[i] + " ↓"));
            m.inv.setItem(10 + i, k.items[i]);
            m.editable.add(10 + i);
        }
        Runnable read = () -> {
            for (int i = 0; i < 7; i++) {
                ItemStack it = m.inv.getItem(10 + i);
                k.items[i] = it == null ? null : it.clone();
            }
        };
        m.button(20, Material.BLAZE_POWDER, "Bojový styl: " + k.style, c -> {
            read.run();
            k.style = Kits.Style.values()[(k.style.ordinal() + 1) % Kits.Style.values().length];
            editor(p, k);
        }, "SWORD: úhyby a kritické zásahy", "AXE: ničí štít", "MACE: výskok a smash", "INVIS: neviditelný");
        m.button(24, Material.LIME_CONCRETE, "Uložit", c -> {
            read.run();
            plugin.kits.put(k);
            Main.msg(p, "Kit uložen.");
            kitList(p);
        });
        m.button(18, Material.ARROW, "Zpět bez uložení", c -> kitList(p));
        p.openInventory(m.inv);
    }

    private void namesMenu(Player p) {
        Menu m = new Menu(3, "Jména botů");
        int slot = 10;
        for (Bots.Type t : Bots.Type.values()) {
            m.button(slot, Material.NAME_TAG, t.name(), c -> {
                if (c.isRightClick()) {
                    plugin.getConfig().set("names." + t.name(), null);
                    plugin.saveConfig();
                    namesMenu(p);
                } else {
                    ask(p, "Jména pro " + t + " oddělená čárkou:", text -> {
                        List<String> list = Arrays.stream(text.split(",")).map(String::trim)
                                .filter(x -> !x.isEmpty() && x.length() <= 32).toList();
                        plugin.getConfig().set("names." + t.name(), list);
                        plugin.saveConfig();
                        namesMenu(p);
                    });
                }
            }, "Levý = nastavit seznam", "Pravý = zpět na náhodná",
                    "Teď: " + plugin.getConfig().getStringList("names." + t.name()).size() + " vlastních");
            slot += 2;
        }
        m.button(18, Material.ARROW, "Zpět", c -> main(p));
        p.openInventory(m.inv);
    }

    @EventHandler
    public void click(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        int raw = e.getRawSlot();
        boolean top = raw >= 0 && raw < m.inv.getSize();
        if (e.getClick() == ClickType.DOUBLE_CLICK) { e.setCancelled(true); return; }
        if (!top) {
            if (e.isShiftClick() && m.editable.isEmpty()) e.setCancelled(true);
            return;
        }
        if (m.editable.contains(raw)) return;
        e.setCancelled(true);
        Consumer<ClickType> action = m.actions.get(raw);
        if (action != null && e.getWhoClicked() instanceof Player p && p.isOp()) {
            ClickType type = e.getClick();
            Bukkit.getScheduler().runTask(plugin, () -> action.accept(type));
        }
    }

    @EventHandler
    public void drag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        for (int raw : e.getRawSlots()) {
            if (raw < m.inv.getSize() && !m.editable.contains(raw)) { e.setCancelled(true); return; }
        }
    }

    @EventHandler
    public void chat(AsyncChatEvent e) {
        Consumer<String> answer = prompts.remove(e.getPlayer().getUniqueId());
        if (answer == null) return;
        e.setCancelled(true);
        String text = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (!text.equalsIgnoreCase("zrusit") && e.getPlayer().isOp()) answer.accept(text);
        });
    }
}
