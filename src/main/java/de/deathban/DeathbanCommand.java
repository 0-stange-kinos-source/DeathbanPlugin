package de.deathban;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** /deathban <enable|disable|time|status|unban|bypass> */
public final class DeathbanCommand implements CommandExecutor, TabCompleter {

    private final Deathban plugin;

    public DeathbanCommand(Deathban plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("deathban.admin")) {
            plugin.say(sender, "no-permission");
            return true;
        }
        if (args.length == 0) {
            plugin.say(sender, "usage");
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "enable", "disable" -> {
                boolean enable = args[0].equalsIgnoreCase("enable");
                plugin.getConfig().set("deathban.enabled", enable);
                plugin.saveConfig();
                plugin.say(sender, enable ? "deathban-enabled" : "deathban-disabled");
            }
            case "time" -> {
                long seconds = args.length > 1 ? Deathban.parse(args[1]) : -1L;
                if (seconds < 0L) {
                    plugin.say(sender, "time-invalid");
                    return true;
                }
                plugin.getConfig().set("deathban.duration", args[1].toLowerCase(Locale.ROOT));
                plugin.saveConfig();
                plugin.say(sender, "time-set", "%time%", Deathban.fmt(seconds));
            }
            case "status" -> {
                long seconds = Deathban.parse(plugin.getConfig().getString("deathban.duration", "1d"));
                String state = plugin.raw(plugin.getConfig().getBoolean("deathban.enabled") ? "state-on" : "state-off");
                plugin.say(sender, "status",
                        "%state%", state,
                        "%time%", Deathban.fmt(seconds < 0L ? 86400L : seconds),
                        "%count%", String.valueOf(plugin.bypass.size()));
            }
            case "unban" -> {
                if (args.length < 2) {
                    plugin.say(sender, "usage");
                    return true;
                }
                plugin.say(sender, unban(args[1]) ? "unbanned" : "not-banned", "%player%", args[1]);
            }
            case "bypass" -> bypass(sender, args);
            default -> plugin.say(sender, "usage");
        }
        return true;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private boolean unban(String name) {
        boolean done = false;
        BanList bans = Deathban.profileBans();

        for (Object entry : new ArrayList(bans.getBanEntries())) {
            Object target = ((BanEntry) entry).getBanTarget();
            String targetName = Deathban.targetName(target);
            if (targetName != null && targetName.equalsIgnoreCase(name)) {
                bans.pardon(target);
                done = true;
            }
        }

        if (!done) {
            UUID uuid = plugin.resolve(name);
            if (uuid != null) {
                Object profile = Bukkit.createProfile(uuid, name);
                if (bans.isBanned(profile)) {
                    bans.pardon(profile);
                    done = true;
                }
            }
        }
        return pardonName(name) || done;
    }

    /** Also removes a classic name ban, if there is one. */
    @SuppressWarnings({"rawtypes", "unchecked"})
    private boolean pardonName(String name) {
        try {
            BanList list = Bukkit.getBanList(BanList.Type.NAME);
            if (list.isBanned(name)) {
                list.pardon(name);
                return true;
            }
        } catch (Throwable ignored) {
            // NAME bans may not exist on every server version
        }
        return false;
    }

    private List<String> bypassNames() {
        List<String> out = new ArrayList<>();
        for (UUID uuid : plugin.bypass) {
            out.add(plugin.known.getOrDefault(uuid, uuid.toString()));
        }
        Collections.sort(out);
        return out;
    }

    private void bypass(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.say(sender, "usage");
            return;
        }
        String sub = args[1].toLowerCase(Locale.ROOT);
        if (sub.equals("list")) {
            List<String> names = bypassNames();
            plugin.say(sender, "bypass-list", "%list%", names.isEmpty() ? "-" : String.join(", ", names));
            return;
        }
        if (args.length < 3 || (!sub.equals("add") && !sub.equals("remove"))) {
            plugin.say(sender, "usage");
            return;
        }

        UUID uuid = plugin.resolve(args[2]);
        if (uuid == null) {
            plugin.say(sender, "unknown-player", "%player%", args[2]);
            return;
        }
        String name = plugin.known.getOrDefault(uuid, args[2]);

        if (sub.equals("add")) {
            if (plugin.bypass.add(uuid)) {
                plugin.save(true);
                plugin.say(sender, "bypass-added", "%player%", name);
            } else {
                plugin.say(sender, "bypass-already", "%player%", name);
            }
        } else if (plugin.bypass.remove(uuid)) {
            plugin.save(true);
            plugin.say(sender, "bypass-removed", "%player%", name);
        } else {
            plugin.say(sender, "bypass-not", "%player%", name);
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("deathban.admin")) {
            return List.of();
        }
        if (args.length == 1) {
            return plugin.match(args[0], List.of("enable", "disable", "time", "status", "unban", "bypass"));
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2) {
            switch (sub) {
                case "time":
                    return plugin.match(args[1], List.of("30s", "15m", "2h", "1d"));
                case "bypass":
                    return plugin.match(args[1], List.of("add", "remove", "list"));
                case "unban": {
                    List<String> names = new ArrayList<>();
                    for (Object entry : Deathban.profileBans().getBanEntries()) {
                        String name = Deathban.targetName(((BanEntry) entry).getBanTarget());
                        if (name != null) {
                            names.add(name);
                        }
                    }
                    return plugin.match(args[1], names);
                }
                default:
                    return List.of();
            }
        }

        if (args.length == 3 && sub.equals("bypass")) {
            if (args[1].equalsIgnoreCase("add")) {
                List<String> names = new ArrayList<>();
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (!Deathban.isBot(online)) {
                        names.add(online.getName());
                    }
                }
                return plugin.match(args[2], names);
            }
            if (args[1].equalsIgnoreCase("remove")) {
                return plugin.match(args[2], bypassNames());
            }
        }
        return List.of();
    }
}
