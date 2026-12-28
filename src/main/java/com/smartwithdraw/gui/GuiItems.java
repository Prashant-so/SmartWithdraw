package com.smartwithdraw.gui;

import com.smartwithdraw.SmartWithdraw;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.profile.PlayerProfile;
import org.bukkit.profile.PlayerTextures;

import java.net.MalformedURLException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Builds menu items (Adventure components, no italics) and paints frames. */
public final class GuiItems {

    // Decoded head profiles are cached so a menu refresh does not rebuild them.
    private static final Map<String, PlayerProfile> PROFILES = new ConcurrentHashMap<>();

    private GuiItems() {
    }

    public static NamespacedKey actionKey() {
        return new NamespacedKey(SmartWithdraw.getInstance(), BankMenu.ACTION_KEY);
    }

    public static ItemStack item(Material material, Component name,
                                 List<Component> lore, String action, boolean glow) {

        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();

        if (meta == null) return item;

        apply(meta, name, lore, action, glow);
        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack skull(String texture, Component name,
                                  List<Component> lore, String action, boolean glow) {

        ItemStack item = new ItemStack(Material.PLAYER_HEAD);
        ItemMeta base = item.getItemMeta();

        if (!(base instanceof SkullMeta meta)) return item;

        PlayerProfile profile = profile(texture);
        if (profile != null) meta.setOwnerProfile(profile);

        apply(meta, name, lore, action, glow);
        item.setItemMeta(meta);
        return item;
    }

    public static ItemStack pane(Material material) {
        return item(material,
                Component.text(" ").decoration(TextDecoration.ITALIC, false),
                List.of(), null, false);
    }

    /** Black bezel around a gray inner well - the depth effect. */
    public static void paintFrame(Inventory inv) {

        ItemStack black = pane(Material.BLACK_STAINED_GLASS_PANE);
        ItemStack gray  = pane(Material.GRAY_STAINED_GLASS_PANE);

        for (int slot = 0; slot < inv.getSize(); slot++) {
            int row = slot / 9;
            int col = slot % 9;
            boolean bezel = row == 0 || row == inv.getSize() / 9 - 1
                    || col == 0 || col == 8;
            inv.setItem(slot, bezel ? black : gray);
        }
    }

    private static void apply(ItemMeta meta, Component name, List<Component> lore,
                              String action, boolean glow) {

        meta.displayName(name);
        meta.lore(lore);

        if (action != null) {
            meta.getPersistentDataContainer().set(
                    actionKey(), PersistentDataType.STRING, action);
        }

        if (glow) meta.setEnchantmentGlintOverride(true);
    }

    private static PlayerProfile profile(String textureValue) {

        if (textureValue == null || textureValue.isBlank()) return null;

        PlayerProfile cached = PROFILES.get(textureValue);
        if (cached != null) return cached;

        try {
            String decoded = new String(
                    Base64.getDecoder().decode(textureValue), StandardCharsets.UTF_8);

            int urlStart = decoded.indexOf("\"url\":\"") + 7;
            int urlEnd   = decoded.indexOf("\"", urlStart);

            if (urlStart < 7 || urlEnd <= urlStart) return null;

            String skinUrl = decoded.substring(urlStart, urlEnd);
            UUID uuid = UUID.nameUUIDFromBytes(
                    textureValue.getBytes(StandardCharsets.UTF_8));

            PlayerProfile profile = SmartWithdraw.getInstance()
                    .getServer().createPlayerProfile(uuid, "SmartWithdraw");
            PlayerTextures textures = profile.getTextures();
            textures.setSkin(new URL(skinUrl));
            profile.setTextures(textures);

            PROFILES.put(textureValue, profile);
            return profile;

        } catch (MalformedURLException | IllegalArgumentException e) {
            return null;
        }
    }
}
