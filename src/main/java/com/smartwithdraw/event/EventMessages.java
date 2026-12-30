package com.smartwithdraw.event;

import com.smartwithdraw.SmartWithdraw;
import com.smartwithdraw.gui.Theme;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/** Reads the event.messages section (MiniMessage) and sends it. */
final class EventMessages {

    private static final MiniMessage MM = MiniMessage.miniMessage();

    private EventMessages() {
    }

    static boolean has(String key) {
        return SmartWithdraw.getInstance().getConfig()
                .getString("event.messages." + key) != null;
    }

    static Component msg(String key, List<TagResolver> resolvers) {

        String raw = SmartWithdraw.getInstance().getConfig()
                .getString("event.messages." + key);

        if (raw == null) {
            raw = "<red>[Missing event message: " + key + "]</red>";
        }

        return MM.deserialize(raw, resolvers.toArray(new TagResolver[0]));
    }

    static Component prefixed(String key, List<TagResolver> resolvers) {
        return msg("prefix", List.of()).append(msg(key, resolvers));
    }

    static void send(CommandSender to, String key, TagResolver... resolvers) {
        to.sendMessage(prefixed(key, List.of(resolvers)));
    }

    static void broadcast(Collection<? extends Player> targets, Component component) {
        for (Player p : targets) p.sendMessage(component);
    }

    // ── Placeholders ──────────────────────────────────────────────────

    static TagResolver text(String name, String value) {
        return Placeholder.unparsed(name, value == null ? "" : value);
    }

    static String titleText(EventType type) {
        return SmartWithdraw.getInstance().getConfig()
                .getString("event.titles." + type.id(), type.id());
    }

    /** The event name as a gradient, usable as the <title> placeholder. */
    static TagResolver title(EventType type) {
        return Placeholder.component("title",
                Theme.gradient(Theme.NEW_YEAR, titleText(type), true));
    }

    static List<TagResolver> list(TagResolver... resolvers) {
        return new ArrayList<>(List.of(resolvers));
    }
}
