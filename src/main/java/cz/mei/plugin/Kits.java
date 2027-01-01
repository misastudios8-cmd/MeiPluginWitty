package cz.mei.plugin;

import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import java.io.File;
import java.io.IOException;
import java.util.*;

final class Kits {
    enum Style { SWORD, AXE, MACE, INVIS }

    static final class Kit {
        String name;
        Style style = Style.SWORD;
        /** 0 helma, 1 hrudnik, 2 kalhoty, 3 boty, 4 ruka, 5 druha ruka, 6 jablka */
        ItemStack[] items = new ItemStack[7];
        Kit(String name) { this.name = name; }
        Kit copy() {
            Kit k = new Kit(name);
            k.style = style;
            for (int i = 0; i < 7; i++) k.items[i] = items[i] == null ? null : items[i].clone();
            return k;
        }
    }

    final Map<String, Kit> all = new LinkedHashMap<>();
    private final File file;

    Kits(Main plugin) {
        file = new File(plugin.getDataFolder(), "kits.yml");
        if (file.exists()) load();
        if (all.isEmpty()) {
            add("sword", Style.SWORD, "DIAMOND", Material.DIAMOND_SWORD, Material.SHIELD, 8);
            add("mace", Style.MACE, "NETHERITE", Material.MACE, Material.TOTEM_OF_UNDYING, 8);
            add("null", Style.SWORD, "NETHERITE", Material.NETHERITE_SWORD, Material.TOTEM_OF_UNDYING, 16);
            add("clownpierce", Style.MACE, "NETHERITE", Material.MACE, Material.TOTEM_OF_UNDYING, 32);
            add("soldier", Style.AXE, "DIAMOND", Material.NETHERITE_AXE, Material.SHIELD, 6);
            save();
        }
        boolean old = all.remove("mafia") != null | all.remove("invis") != null;
        if (!all.containsKey("invismafia")) {
            add("invismafia", Style.INVIS, "NETHERITE", Material.NETHERITE_SWORD, Material.SHIELD, 8);
            all.get("invismafia").items[5].addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
            old = true;
        }
        if (old) save();
        for (Kit k : all.values()) {
            if (k.items[4] == null || k.items[4].getType() != Material.MACE) continue;
            k.items[4].addUnsafeEnchantment(Enchantment.DENSITY, 5);
            k.items[4].addUnsafeEnchantment(Enchantment.MENDING, 1);
            k.items[4].addUnsafeEnchantment(Enchantment.UNBREAKING, 3);
        }
        if (!all.containsKey("endguardian")) {
            add("endguardian", Style.SWORD, "NETHERITE", Material.NETHERITE_SWORD, Material.SHIELD, 16);
            save();
        }
        if (!all.containsKey("soulkeeper")) {
            add("soulkeeper", Style.SWORD, "NETHERITE", Material.NETHERITE_SWORD, Material.SHIELD, 8);
            save();
        }
    }

    private void add(String name, Style style, String armor, Material weapon, Material off, int apples) {
        Kit k = new Kit(name);
        k.style = style;
        if (armor != null) {
            String[] parts = {"HELMET", "CHESTPLATE", "LEGGINGS", "BOOTS"};
            for (int i = 0; i < 4; i++) {
                k.items[i] = new ItemStack(Material.valueOf(armor + "_" + parts[i]));
                k.items[i].addUnsafeEnchantment(Enchantment.PROTECTION, 2);
            }
        }
        k.items[4] = new ItemStack(weapon);
        k.items[4].addUnsafeEnchantment(weapon == Material.MACE ? Enchantment.DENSITY : Enchantment.SHARPNESS, 3);
        if (off != null) k.items[5] = new ItemStack(off);
        k.items[6] = new ItemStack(Material.GOLDEN_APPLE, apples);
        all.put(name, k);
    }

    Kit get(String name) { return all.get(name.toLowerCase()); }

    void put(Kit k) { all.put(k.name, k); save(); }

    private void load() {
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        for (String name : y.getKeys(false)) {
            Kit k = new Kit(name);
            k.style = Style.valueOf(y.getString(name + ".style", "SWORD"));
            for (int i = 0; i < 7; i++) k.items[i] = y.getItemStack(name + "." + i);
            all.put(name, k);
        }
    }

    void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Kit k : all.values()) {
            y.set(k.name + ".style", k.style.name());
            for (int i = 0; i < 7; i++) y.set(k.name + "." + i, k.items[i]);
        }
        try { y.save(file); } catch (IOException e) { e.printStackTrace(); }
    }
}
