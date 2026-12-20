package de.deathban;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.profile.PlayerProfile;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Temporary deathbans. Works with NickPlugin: bans and permissions always use the real
 * UUID / real name of a player, which NickPlugin never changes.
 * There is no broadcast message when a player is deathbanned.
 */
public final class Deathban extends JavaPlugin implements Listener {

    static final LegacyComponentSerializer LS = LegacyComponentSerializer.legacyAmpersand();

    /** Players that are not banned on death. */
    final Set<UUID> bypass = ConcurrentHashMap.newKeySet();
    /** UUID -> real name of every player we know. */
    final Map<UUID, String> known = new ConcurrentHashMap<>();
    private final Object io = new Object();
    private File dataFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        dataFile = new File(getDataFolder(), "data.yml");

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(dataFile);
        for (String id : yaml.getStringList("bypass")) {
            try {
                bypass.add(UUID.fromString(id));
            } catch (IllegalArgumentException ignored) {
                // skip invalid entries
            }
        }

        for (OfflinePlayer offline : Bukkit.getOfflinePlayers()) {
            if (offline.getName() != null) {
                known.put(offline.getUniqueId(), offline.getName());
            }
        }

        Bukkit.getPluginManager().registerEvents(this, this);

        DeathbanCommand command = new DeathbanCommand(this);
        getCommand("deathban").setExecutor(command);
        getCommand("deathban").setTabCompleter(command);
    }

    @Override
    public void onDisable() {
        save(false);
    }

    // ------------------------------------------------------------------
    // Events
    // ------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!isBot(player)) {
            known.put(player.getUniqueId(), player.getName());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        if (!getConfig().getBoolean("deathban.enabled")) {
            return;
        }
        Player player = event.getPlayer();

        // Bots (e.g. VexBot): only run the remove command, no message
        if (isBot(player)) {
            String name = player.getName();
            String command = getConfig().getString("vexbot.remove-command", "");
            if (!command.isBlank()) {
                Bukkit.getScheduler().runTaskLater(this, () ->
                        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command.replace("%bot%", name)), 1L);
            }
            return;
        }

        if (player.hasPermission("deathban.bypass") || bypass.contains(player.getUniqueId())) {
            return;
        }

        long parsed = parse(getConfig().getString("deathban.duration", "1d"));
        long seconds = parsed < 0L ? 86400L : parsed;

        // Always the REAL uuid and name, never the nickname
        addBan(Bukkit.createProfile(player.getUniqueId(), player.getName()), Duration.ofSeconds(seconds));

        Bukkit.getScheduler().runTask(this, () -> {
            if (player.isOnline()) {
                player.kick(comp("kick-message", "%time%", fmt(seconds)));
            }
        });
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    static boolean isBot(Player player) {
        return player.hasMetadata("NPC") || Bukkit.getPlayer(player.getUniqueId()) == null;
    }

    @SuppressWarnings("rawtypes")
    static BanList profileBans() {
        return Bukkit.getBanList(BanList.Type.PROFILE);
    }

    static String targetName(Object target) {
        return target instanceof PlayerProfile profile ? profile.getName() : null;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void addBan(Object profile, Duration duration) {
        profileBans().addBan(profile, raw("ban-reason"), duration, "Deathban");
    }

    Player findPlayer(String name) {
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (!isBot(online) && online.getName().equalsIgnoreCase(name)) {
                return online;
            }
        }
        return null;
    }

    UUID resolve(String name) {
        Player player = findPlayer(name);
        if (player != null) {
            return player.getUniqueId();
        }
        for (Map.Entry<UUID, String> entry : known.entrySet()) {
            if (entry.getValue().equalsIgnoreCase(name)) {
                return entry.getKey();
            }
        }
        OfflinePlayer cached = Bukkit.getOfflinePlayerIfCached(name);
        if (cached != null) {
            return cached.getUniqueId();
        }
        try {
            return UUID.fromString(name);
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    List<String> match(String prefix, Collection<String> options) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        List<String> out = new ArrayList<>();
        for (String option : options) {
            if (option.toLowerCase(Locale.ROOT).startsWith(lower)) {
                out.add(option);
            }
        }
        Collections.sort(out);
        return out;
    }

    void save(boolean async) {
        List<String> ids = bypass.stream().map(UUID::toString).toList();
        Runnable task = () -> {
            YamlConfiguration yaml = new YamlConfiguration();
            yaml.set("bypass", ids);
            synchronized (io) {
                try {
                    getDataFolder().mkdirs();
                    yaml.save(dataFile);
                } catch (IOException ex) {
                    getLogger().warning("Could not save data.yml: " + ex.getMessage());
                }
            }
        };
        if (async) {
            Bukkit.getScheduler().runTaskAsynchronously(this, task);
        } else {
            task.run();
        }
    }

    String raw(String key, String... kv) {
        String text = getConfig().getString("messages." + key, key);
        for (int i = 0; i + 1 < kv.length; i += 2) {
            text = text.replace(kv[i], kv[i + 1]);
        }
        return text;
    }

    Component comp(String key, String... kv) {
        return LS.deserialize(raw(key, kv));
    }

    void say(CommandSender sender, String key, String... kv) {
        sender.sendMessage(LS.deserialize(raw("prefix") + raw(key, kv)));
    }

    /** Parses 30s, 15m, 2h, 1d or plain seconds. Returns -1 if invalid. */
    static long parse(String input) {
        String s = input.trim().toLowerCase(Locale.ROOT);
        if (s.isEmpty()) {
            return -1L;
        }
        long multiplier = 1L;
        char last = s.charAt(s.length() - 1);
        if (!Character.isDigit(last)) {
            switch (last) {
                case 's' -> multiplier = 1L;
                case 'm' -> multiplier = 60L;
                case 'h' -> multiplier = 3600L;
                case 'd' -> multiplier = 86400L;
                default -> {
                    return -1L;
                }
            }
            s = s.substring(0, s.length() - 1);
        }
        try {
            long value = Long.parseLong(s);
            return value > 0L && value <= 1000000000L ? value * multiplier : -1L;
        } catch (NumberFormatException ex) {
            return -1L;
        }
    }

    static String fmt(long total) {
        long d = total / 86400L;
        long h = total % 86400L / 3600L;
        long m = total % 3600L / 60L;
        long s = total % 60L;
        StringBuilder b = new StringBuilder();
        if (d > 0L) {
            b.append(d).append("d ");
        }
        if (h > 0L) {
            b.append(h).append("h ");
        }
        if (m > 0L) {
            b.append(m).append("m ");
        }
        if (s > 0L || b.isEmpty()) {
            b.append(s).append("s");
        }
        return b.toString().trim();
    }
}
