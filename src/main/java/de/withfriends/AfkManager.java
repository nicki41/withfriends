package de.withfriends;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

/**
 * Knows who is AFK - after a while without activity, or by /afk - and what that changes for a player.
 */
final class AfkManager {
    // Player-vs-player pushing is predicted client-side from the scoreboard team collision rule -
    // Entity#setCollidable alone does not stop players from shoving an AFK player around.
    private static final String NOCOLLIDE_TEAM = "wf_afk_nocollide";

    private final WithFriendsPlugin plugin;
    private final Map<UUID, Long> lastActivity = new HashMap<>();
    /** The AFK players with their reason, which is empty if they gave none. */
    private final Map<UUID, String> afkPlayers = new HashMap<>();

    AfkManager(WithFriendsPlugin plugin) {
        this.plugin = plugin;
    }

    /** Nobody is AFK when the plugin starts, but the scoreboard may still know who was before. */
    void start() {
        Team team = team();
        team.removeEntries(team.getEntries());
        Bukkit.getOnlinePlayers().forEach(this::joined);
    }

    void stop() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isAfk(player)) {
                setCollision(player, true);
            }
        }
        afkPlayers.clear();
    }

    /** Applies changed settings to everyone who is AFK right now. */
    void reload() {
        if (!plugin.configValues().enabled("afk")) {
            stop();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (isAfk(player)) {
                setCollision(player, !plugin.configValues().afkCollisionImmunity());
            }
        }
    }

    void joined(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
    }

    void left(Player player) {
        if (isAfk(player)) {
            setCollision(player, true);
        }
        lastActivity.remove(player.getUniqueId());
        afkPlayers.remove(player.getUniqueId());
    }

    /** Runs every second. */
    void tick() {
        if (!plugin.configValues().enabled("afk")) {
            return;
        }
        long timeoutMillis = Math.max(30, plugin.configValues().afkTimeoutSeconds()) * 1000L;
        long now = System.currentTimeMillis();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!isAfk(player) && now - lastActivity.getOrDefault(player.getUniqueId(), now) >= timeoutMillis) {
                setAfk(player, "");
            }
        }
    }

    void markActive(Player player) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
        if (isAfk(player)) {
            setBack(player);
        }
    }

    boolean isAfk(Player player) {
        return afkPlayers.containsKey(player.getUniqueId());
    }

    /**
     * Whether the damage and knockback protection applies. It starts a few seconds after the last
     * activity - otherwise /afk would end every fight.
     */
    boolean isProtected(Player player) {
        return isAfk(player) && isProtected(lastActivity.getOrDefault(player.getUniqueId(), 0L),
                System.currentTimeMillis(), plugin.configValues().afkProtectionDelaySeconds());
    }

    static boolean isProtected(long lastActivity, long now, int delaySeconds) {
        return now - lastActivity >= delaySeconds * 1000L;
    }

    /** /afk: marks the player as AFK, or as back if they already are. */
    void toggle(Player player, String reason) {
        lastActivity.put(player.getUniqueId(), System.currentTimeMillis());
        if (isAfk(player) && reason.isEmpty()) {
            setBack(player);
        } else {
            setAfk(player, reason);
        }
    }

    private void setAfk(Player player, String reason) {
        afkPlayers.put(player.getUniqueId(), reason);
        if (plugin.configValues().afkCollisionImmunity()) {
            setCollision(player, false);
        }
        String text = reason.isEmpty() ? "afk.now" : "afk.now-reason";
        String fallback = reason.isEmpty() ? "<gray>{player} is now AFK.</gray>" : "<gray>{player} is now AFK: {reason}</gray>";
        announce(player, text, fallback, reason);
    }

    private void setBack(Player player) {
        afkPlayers.remove(player.getUniqueId());
        setCollision(player, true);
        announce(player, "afk.back", "<gray>{player} is no longer AFK.</gray>", "");
    }

    private void announce(Player player, String text, String fallback, String reason) {
        plugin.updateTabName(player);
        // Someone may have been waiting in bed for exactly this player.
        plugin.sleepVote().checkLater(false);
        if (plugin.configValues().afkAnnouncements()) {
            plugin.broadcastFrom(player, plugin.configValues().message(text, fallback,
                    Map.of("player", player.getName(), "reason", ConfigValues.escape(reason)), false));
        }
    }

    private void setCollision(Player player, boolean collidable) {
        player.setCollidable(collidable);
        Team team = team();
        if (collidable) {
            team.removeEntry(player.getName());
        } else if (Bukkit.getScoreboardManager().getMainScoreboard().getEntryTeam(player.getName()) == null) {
            // A player can only be in one team. One that another plugin or /team put them in decides
            // about their name color and prefix, so it is left alone.
            team.addEntry(player.getName());
        }
    }

    private Team team() {
        Scoreboard scoreboard = Bukkit.getScoreboardManager().getMainScoreboard();
        Team team = scoreboard.getTeam(NOCOLLIDE_TEAM);
        if (team == null) {
            team = scoreboard.registerNewTeam(NOCOLLIDE_TEAM);
        }
        team.setOption(Team.Option.COLLISION_RULE, Team.OptionStatus.NEVER);
        return team;
    }
}
