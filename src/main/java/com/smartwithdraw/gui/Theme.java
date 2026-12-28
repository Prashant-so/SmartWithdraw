package com.smartwithdraw.gui;

import com.smartwithdraw.SmartWithdraw;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Colours and text styling for every menu. All gradients come from the
 * "theme:" section of config.yml, with safe built-in fallbacks, so owners
 * can restyle everything by editing hex codes.
 */
public final class Theme {

    public static final String MAIN     = "main-title";
    public static final String NEW_YEAR = "new-year-title";
    public static final String TREASURY = "treasury-bar";
    public static final String SUCCESS  = "success";
    public static final String DANGER   = "danger";
    public static final String WARNING  = "warning";
    public static final String BUTTONS  = "button-names";

    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final Pattern HEX = Pattern.compile("^#[0-9a-fA-F]{6}$");

    private static final Map<String, String[]> DEFAULTS = new HashMap<>();

    static {
        DEFAULTS.put(MAIN,     new String[]{"#E8B225", "#ECD4A6"});
        DEFAULTS.put(NEW_YEAR, new String[]{"#6D28D4", "#EAB1E0"});
        DEFAULTS.put(TREASURY, new String[]{"#FFD4A8", "#C46B3B"});
        DEFAULTS.put(SUCCESS,  new String[]{"#C5E8A4", "#49893F"});
        DEFAULTS.put(DANGER,   new String[]{"#FFB199", "#D7261E"});
        DEFAULTS.put(WARNING,  new String[]{"#FF1744", "#FF9518"});
        DEFAULTS.put(BUTTONS,  new String[]{"#DDD6FE", "#93C5FD"});
    }

    // a-z in small capitals (written as escapes so file encoding never matters)
    private static final String SMALL_CAPS =
            "\u1D00\u0299\u1D04\u1D05\u1D07\uA730\u0262\u029C\u026A\u1D0A"
                    + "\u1D0B\u029F\u1D0D\u0274\u1D0F\u1D18\u01EB\u0280\uA731\u1D1B"
                    + "\u1D1C\u1D20\u1D21x\u028F\u1D22";

    private Theme() {
    }

    // ── Colours ───────────────────────────────────────────────────────

    /** The configured hex colours for a theme key (always at least two). */
    public static String[] colors(String key) {

        List<String> valid = new ArrayList<>();

        for (String s : SmartWithdraw.getInstance().getConfig()
                .getStringList("theme." + key)) {
            if (s != null && HEX.matcher(s.trim()).matches()) {
                valid.add(s.trim());
            }
        }

        if (valid.size() < 2) {
            String[] fallback = DEFAULTS.get(key);
            return fallback != null ? fallback : DEFAULTS.get(MAIN);
        }

        return valid.toArray(new String[0]);
    }

    /** The brightest colour of a theme key, for plain (non-gradient) text. */
    public static TextColor textColor(String key) {

        String best = null;
        double bestLum = -1;

        for (String hex : colors(key)) {
            int rgb = Integer.parseInt(hex.substring(1), 16);
            double lum = 0.2126 * ((rgb >> 16) & 0xFF)
                    + 0.7152 * ((rgb >> 8) & 0xFF)
                    + 0.0722 * (rgb & 0xFF);
            if (lum > bestLum) {
                bestLum = lum;
                best = hex;
            }
        }

        TextColor color = best == null ? null : TextColor.fromHexString(best);
        return color != null ? color : NamedTextColor.WHITE;
    }

    private static String darken(String hex, double amount) {
        int rgb = Integer.parseInt(hex.substring(1), 16);
        int r = (int) (((rgb >> 16) & 0xFF) * (1 - amount));
        int g = (int) (((rgb >> 8) & 0xFF) * (1 - amount));
        int b = (int) ((rgb & 0xFF) * (1 - amount));
        return String.format(Locale.ROOT, "#%02X%02X%02X", r, g, b);
    }

    // ── Gradient text ─────────────────────────────────────────────────

    public static Component gradient(String key, String text, boolean bold) {
        return build(colors(key), text, bold);
    }

    /**
     * Darkened gradient for inventory titles: the title bar is light gray,
     * so the normal pale gradients would be hard to read there.
     */
    public static Component gradientDark(String key, String text, boolean bold) {

        String[] src = colors(key);
        String[] dark = new String[src.length];
        for (int i = 0; i < src.length; i++) dark[i] = darken(src[i], 0.45);

        return build(dark, text, bold);
    }

    private static Component build(String[] colors, String text, boolean bold) {

        StringBuilder mini = new StringBuilder();
        if (bold) mini.append("<bold>");
        mini.append("<gradient");
        for (String c : colors) mini.append(':').append(c);
        mini.append("><t></gradient>");
        if (bold) mini.append("</bold>");

        return MM.deserialize(mini.toString(), Placeholder.unparsed("t", text))
                .decoration(TextDecoration.ITALIC, false);
    }

    // ── Plain text helpers (never italic) ─────────────────────────────

    public static Component colored(String text, TextColor color, boolean bold) {
        return Component.text(text, color)
                .decoration(TextDecoration.BOLD, bold)
                .decoration(TextDecoration.ITALIC, false);
    }

    public static Component gray(String text) {
        return colored(text, NamedTextColor.GRAY, false);
    }

    public static Component dark(String text) {
        return colored(text, NamedTextColor.DARK_GRAY, false);
    }

    /** "Label: value" with a gray label and a coloured value. */
    public static Component kv(String label, String value, TextColor valueColor) {
        return Component.text(label + ": ", NamedTextColor.GRAY)
                .append(Component.text(value, valueColor))
                .decoration(TextDecoration.ITALIC, false);
    }

    public static Component divider() {
        return dark("\u25AC".repeat(14));
    }

    public static Component blank() {
        return Component.text(" ").decoration(TextDecoration.ITALIC, false);
    }

    // ── Misc ──────────────────────────────────────────────────────────

    public static String smallCaps(String text) {

        StringBuilder out = new StringBuilder(text.length());

        for (char c : text.toCharArray()) {
            char lower = Character.toLowerCase(c);
            if (lower >= 'a' && lower <= 'z') {
                out.append(SMALL_CAPS.charAt(lower - 'a'));
            } else {
                out.append(c);
            }
        }

        return out.toString();
    }

    /** 5.0 -> "5", 2.5 -> "2.5" */
    public static String percent(double value) {
        if (value == Math.floor(value)) return String.valueOf((long) value) + "%";
        return value + "%";
    }

    /** Soft click for menu navigation. Respects sounds.enabled. */
    public static void click(Player player) {

        SmartWithdraw plugin = SmartWithdraw.getInstance();

        if (!plugin.getConfig().getBoolean("sounds.enabled", true)) return;

        String name = plugin.getConfig()
                .getString("sounds.menu-click", "UI_BUTTON_CLICK");
        if (name == null || name.isBlank()) return;

        try {
            Sound sound = Sound.valueOf(name.toUpperCase(Locale.ROOT));
            player.playSound(player.getLocation(), sound, 0.6f, 1.4f);
        } catch (IllegalArgumentException ignored) {
        }
    }
}
