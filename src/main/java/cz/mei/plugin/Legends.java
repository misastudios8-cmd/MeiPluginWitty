package cz.mei.plugin;

import org.bukkit.configuration.file.YamlConfiguration;
import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** Pamatuje si padle boty (names.yml) a kdo po kom nastoupil. Prezije restart. */
final class Legends {
    private final File file;
    private final YamlConfiguration data;
    private final Set<String> fallen = new HashSet<>();

    Legends(Main plugin) {
        file = new File(plugin.getDataFolder(), "names.yml");
        data = YamlConfiguration.loadConfiguration(file);
        data.getStringList("fallen").forEach(n -> fallen.add(n.toLowerCase()));
    }

    boolean isFallen(String name) { return fallen.contains(name.toLowerCase()); }

    /** Jmeno soucasneho vudce: vro, titan, oath nebo waitfull. */
    String leader(String rank) {
        String first = switch (rank) {
            case "vro" -> "VroTitan";
            case "titan" -> "TheThroneTitan";
            case "oath" -> "OathTheBinder";
            default -> "WaitFull";
        };
        String name = data.getString("leaders." + rank, first);
        return isFallen(name) ? successor(rank) : name;
    }

    private String successor(String rank) {
        String[] a = {"Dread", "Iron", "Grim", "Ash", "Void", "Blood", "Night", "Storm", "Hollow", "Ember", "Frost", "Doom"};
        String[] b = switch (rank) {
            case "vro" -> new String[]{"Titan", "Tyrant", "Warlord", "Emperor", "Crown", "Ravager"};
            case "titan" -> new String[]{"Throne", "Sovereign", "Monarch", "Overlord", "Regent", "King"};
            case "oath" -> new String[]{"Binder", "Keeper", "Warden", "Oathkeeper", "Jailer"};
            default -> new String[]{"Mace", "Breaker", "Hunter", "Smasher", "Reaper"};
        };
        ThreadLocalRandom r = ThreadLocalRandom.current();
        String name;
        int tries = 0;
        do {
            name = a[r.nextInt(a.length)] + b[r.nextInt(b.length)];
            if (++tries > 30) name += r.nextInt(2, 999);
        } while (isFallen(name));
        data.set("leaders." + rank, name);
        save();
        return name;
    }

    List<String> fallenLeaders() { return new ArrayList<>(data.getStringList("fallen-leaders")); }

    void fell(Bots.Bot bot) {
        fallen.add(bot.name.toLowerCase());
        if (!bot.rank.isEmpty()) {
            List<String> leaders = fallenLeaders();
            leaders.add(bot.name);
            data.set("fallen-leaders", leaders);
            successor(bot.rank);
        }
        save();
    }

    private void save() {
        data.set("fallen", new ArrayList<>(fallen));
        try { data.save(file); } catch (IOException e) { e.printStackTrace(); }
    }
}
