package de.example.banplugin;

import org.bukkit.BanEntry;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.ChatColor;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.plugin.java.JavaPlugin;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@SuppressWarnings({"deprecation", "rawtypes", "unchecked"})
public class BanPlugin extends JavaPlugin implements CommandExecutor, TabCompleter, Listener {

    private static final Pattern DURATION = Pattern.compile("^(\\d+)([smhdw])$");
    private static final List<String> DURATIONS = List.of("30m", "1h", "12h", "1d", "7d", "30d");

    @Override
    public void onEnable() {
        saveDefaultConfig();
        for (String c : new String[]{"ban", "unban"}) {
            getCommand(c).setExecutor(this);
            getCommand(c).setTabCompleter(this);
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("BanPlugin aktiviert.");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        if (cmd.getName().equalsIgnoreCase("ban")) return handleBan(sender, args);
        if (cmd.getName().equalsIgnoreCase("unban")) return handleUnban(sender, args);
        return false;
    }

    /** Aufbau: /ban <Spieler> <Grund> [Dauer] */
    private boolean handleBan(CommandSender sender, String[] args) {
        if (args.length < 1) {
            sender.sendMessage(ChatColor.RED + "Benutzung: /ban <Spieler> <Grund> [Dauer, z.B. 30m, 2h, 7d]");
            return true;
        }

        String name = args[0];
        Date expires = null;
        int end = args.length;

        if (args.length >= 2) {
            long millis = parseDuration(args[args.length - 1]);
            if (millis > 0) {
                expires = new Date(System.currentTimeMillis() + millis);
                end = args.length - 1;
            }
        }

        String reason = end > 1
                ? String.join(" ", Arrays.copyOfRange(args, 1, end)).replace('_', ' ')
                : "Kein Grund angegeben";

        BanList banList = Bukkit.getBanList(BanList.Type.NAME);
        if (banList.isBanned(name)) {
            sender.sendMessage(ChatColor.RED + name + " ist bereits gebannt.");
            return true;
        }

        banList.addBan(name, reason, expires, sender.getName());

        boolean xmas = getConfig().getBoolean("christmas", true);
        String screen = buildScreen(reason, expires, sender.getName());

        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            if (xmas) {
                playChristmasEffect(online);
                Bukkit.getScheduler().runTaskLater(this, () -> {
                    if (online.isOnline()) online.kickPlayer(screen);
                }, 50L);
            } else {
                online.kickPlayer(screen);
            }
        }

        if (xmas) {
            Bukkit.broadcastMessage(ChatColor.GREEN + "\u2603 " + ChatColor.RED + name
                    + ChatColor.WHITE + " steht jetzt auf der Unartig-Liste vom Weihnachtsmann! "
                    + ChatColor.GRAY + "Grund: " + ChatColor.WHITE + reason
                    + ChatColor.GRAY + " | Dauer: " + ChatColor.WHITE + formatRemaining(expires));
        } else {
            Bukkit.broadcastMessage(ChatColor.RED + name + " wurde gebannt. "
                    + ChatColor.GRAY + "Grund: " + ChatColor.WHITE + reason
                    + ChatColor.GRAY + " | Dauer: " + ChatColor.WHITE + formatRemaining(expires));
        }
        return true;
    }

    private boolean handleUnban(CommandSender sender, String[] args) {
        if (args.length != 1) {
            sender.sendMessage(ChatColor.RED + "Benutzung: /unban <Spieler>");
            return true;
        }
        BanList banList = Bukkit.getBanList(BanList.Type.NAME);
        if (!banList.isBanned(args[0])) {
            sender.sendMessage(ChatColor.RED + args[0] + " ist nicht gebannt.");
            return true;
        }
        banList.pardon(args[0]);
        sender.sendMessage(ChatColor.GREEN + args[0] + " wurde entbannt.");
        return true;
    }

    /** Schnee, Feuerwerk in Rot und Grün, Glocken und Titel, bevor der Spieler rausfliegt. */
    private void playChristmasEffect(Player p) {
        Location loc = p.getLocation();
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 10, false, false));
        p.sendTitle(ChatColor.RED + "\u2744 " + ChatColor.GREEN + "Unartig!" + ChatColor.RED + " \u2744",
                ChatColor.WHITE + "Der Weihnachtsmann hat dich gesehen", 5, 40, 10);
        p.getWorld().spawnParticle(Particle.SNOWFLAKE, loc.clone().add(0, 1, 0), 300, 1.2, 1.5, 1.2, 0.05);
        p.getWorld().playSound(loc, Sound.BLOCK_BELL_USE, 1.5f, 1.0f);

        Firework fw = p.getWorld().spawn(loc.clone().add(0, 1, 0), Firework.class);
        FireworkMeta meta = fw.getFireworkMeta();
        meta.addEffect(FireworkEffect.builder()
                .with(FireworkEffect.Type.STAR)
                .withColor(Color.RED, Color.GREEN)
                .withFade(Color.WHITE)
                .trail(true)
                .flicker(true)
                .build());
        fw.setFireworkMeta(meta);
        Bukkit.getScheduler().runTaskLater(this, fw::detonate, 2L);
    }

    /** Gleicher Bildschirm, wenn ein gebannter Spieler erneut joinen will. */
    @EventHandler
    public void onLogin(PlayerLoginEvent event) {
        if (event.getResult() != PlayerLoginEvent.Result.KICK_BANNED) return;
        BanEntry entry = Bukkit.getBanList(BanList.Type.NAME).getBanEntry(event.getPlayer().getName());
        if (entry == null) return;
        String reason = entry.getReason() != null ? entry.getReason() : "Kein Grund angegeben";
        String by = entry.getSource() != null ? entry.getSource() : "Server";
        event.disallow(PlayerLoginEvent.Result.KICK_BANNED, buildScreen(reason, entry.getExpiration(), by));
    }

    private String buildScreen(String reason, Date expires, String by) {
        String expiresText = "Nie";
        if (expires != null) {
            ZoneId zone;
            try {
                zone = ZoneId.of(getConfig().getString("timezone", "Europe/Berlin"));
            } catch (Exception e) {
                zone = ZoneId.of("Europe/Berlin");
            }
            expiresText = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm")
                    .withZone(zone).format(expires.toInstant()) + " Uhr";
        }

        List<String> lines = getConfig().getStringList(
                getConfig().getBoolean("christmas", true) ? "screen-christmas" : "screen");
        List<String> out = new ArrayList<>();
        for (String line : lines) {
            out.add(ChatColor.translateAlternateColorCodes('&', line
                    .replace("{reason}", reason)
                    .replace("{duration}", formatRemaining(expires))
                    .replace("{expires}", expiresText)
                    .replace("{by}", by)
                    .replace("{appeal}", getConfig().getString("appeal", ""))));
        }
        return String.join("\n", out);
    }

    /** Verbleibende Zeit als Text, z.B. "6 Tage 23 Std". */
    private String formatRemaining(Date expires) {
        if (expires == null) return "Permanent";
        long minutes = Math.max(1, (expires.getTime() - System.currentTimeMillis() + 59_999L) / 60_000L);
        long d = minutes / 1440;
        long h = (minutes % 1440) / 60;
        long m = minutes % 60;
        List<String> parts = new ArrayList<>();
        if (d > 0) parts.add(d + (d == 1 ? " Tag" : " Tage"));
        if (h > 0) parts.add(h + " Std");
        if (m > 0) parts.add(m + " Min");
        return String.join(" ", parts);
    }

    /** Wandelt z.B. "30m", "2h", "7d" in Millisekunden um. -1 bei ungültiger Eingabe. */
    private long parseDuration(String input) {
        Matcher m = DURATION.matcher(input.toLowerCase());
        if (!m.matches()) return -1;
        long value = Long.parseLong(m.group(1));
        return switch (m.group(2)) {
            case "s" -> value * 1000L;
            case "m" -> value * 60_000L;
            case "h" -> value * 3_600_000L;
            case "d" -> value * 86_400_000L;
            case "w" -> value * 604_800_000L;
            default -> -1;
        };
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        BanList banList = Bukkit.getBanList(BanList.Type.NAME);
        String prefix = args[args.length - 1].toLowerCase();

        if (cmd.getName().equalsIgnoreCase("unban")) {
            if (args.length == 1) {
                for (Object o : banList.getBanEntries()) {
                                        String t = ((BanEntry) o).getTarget(); = ((BanEntry) o).getTarget();;
                    if (t != null && t.toLowerCase().startsWith(prefix)) out.add(t);
                }
            }
            return out;
        }

        if (args.length == 1) {
            Set<String> names = new LinkedHashSet<>();
            for (Player p : Bukkit.getOnlinePlayers()) names.add(p.getName());
            for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
                if (op.getName() != null) names.add(op.getName());
            }
            for (String n : names) {
                if (n.toLowerCase().startsWith(prefix) && !banList.isBanned(n)) out.add(n);
            }
        } else if (args.length == 2) {
            for (String r : getConfig().getStringList("reasons")) {
                if (r.toLowerCase().startsWith(prefix)) out.add(r);
            }
        } else {
            for (String d : DURATIONS) {
                if (d.startsWith(prefix)) out.add(d);
            }
        }
        return out;
    }
}
