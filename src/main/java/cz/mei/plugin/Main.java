package cz.mei.plugin;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import java.util.*;

public final class Main extends JavaPlugin {
    Kits kits;
    Bots bots;
    Menus menus;
    Events events;
    Underworld under;
    Keepers keepers;
    Kingdom kingdom;
    Capture capture;
    Hunters hunters;
    Helper helper;
    Legends legends;
    Echoes echoes;
    Finale finale;
    Saga saga;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        kits = new Kits(this);
        legends = new Legends(this);
        bots = new Bots(this);
        menus = new Menus(this);
        events = new Events(this);
        getServer().getPluginManager().registerEvents(events, this);
        getServer().getPluginManager().registerEvents(menus, this);
        keepers = new Keepers(this);
        under = new Underworld(this);
        getServer().getPluginManager().registerEvents(under, this);
        Finale.load(this);
        under.start();
        kingdom = new Kingdom(this);
        getServer().getPluginManager().registerEvents(kingdom, this);
        kingdom.start();
        echoes = new Echoes(this);
        saga = new Saga(this);
        getServer().getPluginManager().registerEvents(saga, this);
        finale = new Finale(this);
        getServer().getPluginManager().registerEvents(finale, this);
        helper = new Helper(this);
        getServer().getPluginManager().registerEvents(helper, this);
        hunters = new Hunters(this);
        getServer().getPluginManager().registerEvents(hunters, this);
        capture = new Capture(this);
        getServer().getPluginManager().registerEvents(capture, this);
        Bukkit.getScheduler().runTaskTimer(this, () -> { keepers.tick(); kingdom.tick(); capture.tick(); hunters.tick(); helper.tick(); echoes.tick(); finale.tick(); saga.tick(); saga.fastTick(); bots.tick(); }, 1L, 1L);
    }

    @Override
    public void onDisable() {
        if (saga != null) saga.cleanup();
        if (echoes != null) echoes.cleanup();
        if (keepers != null) keepers.cleanup();
        if (kingdom != null) kingdom.cleanup();
        if (bots != null) bots.removeAll();
        if (events != null) events.cleanup();
    }

    static void msg(CommandSender s, String text) {
        s.sendMessage(Component.text("[MeiPlugin] ", NamedTextColor.LIGHT_PURPLE)
                .append(Component.text(text, NamedTextColor.WHITE)));
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] a) {
        if (!(sender instanceof Player p) || !p.isOp()) {
            msg(sender, "Jen pro OP hráče ve hře.");
            return true;
        }
        if (cmd.getName().equals("meiplugin")) {
            menus.main(p);
            return true;
        }
        if (a.length == 0) {
            msg(p, "/bot spawn [počet] [kit] [typ] | random [počet] | attack <hráč> | stop | remove [jméno] | rename <staré> <nové> | list");
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "spawn", "random" -> {
                int n = 1;
                try { if (a.length > 1) n = Integer.parseInt(a[1]); }
                catch (NumberFormatException e) { msg(p, "Počet musí být číslo."); return true; }
                boolean random = a[0].equalsIgnoreCase("random");
                Kits.Kit kit = a.length > 2 ? kits.get(a[2]) : kits.get("sword");
                Bots.Type type = a.length > 3 ? Bots.Type.parse(a[3]) : Bots.Type.NORMAL;
                if (kit == null || type == null) { msg(p, "Neznámý kit nebo typ."); return true; }
                List<String> names = new ArrayList<>(kits.all.keySet());
                for (int i = 0; i < Math.min(n, bots.max()); i++) {
                    Kits.Kit k = random ? kits.get(names.get(new Random().nextInt(names.size()))) : kit;
                    Location l = p.getLocation().add(Math.random() * 8 - 4, 0.2, Math.random() * 8 - 4);
                    bots.spawn(p.getUniqueId(), l, type, k, null);
                }
            }
            case "attack" -> {
                Player t = a.length > 1 ? Bukkit.getPlayerExact(a[1]) : null;
                if (t == null) msg(p, "Napiš jméno online hráče.");
                else { bots.setTarget(p, t); msg(p, "Boti útočí na " + t.getName()); }
            }
            case "fight" -> msg(p, a.length > 2 && bots.duel(a[1], a[2]) ? "Boti bojují." : "/bot fight <bot1> <bot2>");
            case "stop" -> { bots.stop(p); msg(p, "Boti přestali útočit."); }
            case "remove" -> {
                if (a.length > 1) msg(p, bots.remove(a[1]) ? "Bot odstraněn." : "Takový bot není.");
                else { bots.removeAll(); msg(p, "Všichni boti odstraněni."); }
            }
            case "rename" -> msg(p, a.length > 2 && bots.rename(a[1], a[2]) ? "Přejmenováno." : "/bot rename <staré> <nové>");
            case "list" -> msg(p, "Boti: " + String.join(", ", bots.names()));
            default -> msg(p, "Neznámý příkaz.");
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command c, String alias, String[] a) {
        List<String> out = new ArrayList<>();
        if (c.getName().equals("meiplugin")) return out;
        if (a.length == 1) {
            out.addAll(List.of("spawn", "random", "attack", "fight", "stop", "remove", "rename", "list"));
        } else if (a.length == 2 && (a[0].equals("remove") || a[0].equals("rename"))) {
            out.addAll(bots.names());
        } else if (a.length == 2 && a[0].equals("attack")) {
            return null;
        } else if (a.length == 3 && a[0].equals("spawn")) {
            out.addAll(kits.all.keySet());
        } else if (a.length == 4 && a[0].equals("spawn")) {
            for (Bots.Type t : Bots.Type.values()) out.add(t.name().toLowerCase());
        }
        out.removeIf(x -> !x.toLowerCase().startsWith(a[a.length - 1].toLowerCase()));
        return out;
    }
}
