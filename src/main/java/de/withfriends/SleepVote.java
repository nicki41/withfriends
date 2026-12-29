package de.withfriends;

import java.util.Map;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Statistic;
import org.bukkit.World;
import org.bukkit.entity.Player;

/**
 * Skips the night or a thunderstorm as soon as enough players are in bed.
 */
final class SleepVote {
    private static final int NIGHT_START = 12542;

    private final WithFriendsPlugin plugin;

    SleepVote(WithFriendsPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Counts again in the next tick, when the change that caused it is done.
     *
     * @param announceProgress whether the players are told how many are still missing
     */
    void checkLater(boolean announceProgress) {
        if (plugin.isEnabled()) {
            Bukkit.getScheduler().runTask(plugin, () -> check(announceProgress));
        }
    }

    private void check(boolean announceProgress) {
        ConfigValues values = plugin.configValues();
        if (!values.enabled("sleep")) {
            return;
        }
        for (World world : Bukkit.getWorlds()) {
            boolean night = world.getTime() >= NIGHT_START;
            boolean endStorm = values.clearWeather() && world.isThundering();
            if (world.getEnvironment() != World.Environment.NORMAL || !night && !endStorm) {
                continue;
            }

            int total = 0;
            int sleeping = 0;
            for (Player player : world.getPlayers()) {
                if (!counts(player)) {
                    continue;
                }
                total++;
                if (player.isSleeping()) {
                    sleeping++;
                }
            }

            int required = required(total, values.sleepMode(), values.sleepPercent(), values.fixedSleepers());
            if (sleeping == 0) {
                continue;
            }
            if (sleeping >= required) {
                resetPhantoms(world);
                playAnimation(world);
                skip(world, night);
                if (values.announceSleepSuccess()) {
                    world.sendMessage(values.message("sleep.skipped", "<gold>Good morning!</gold>", Map.of(), true));
                }
            } else if (announceProgress && values.announceSleepProgress()) {
                world.sendMessage(values.message("sleep.progress",
                        "<yellow>{sleeping}/{required}</yellow> <gray>players are sleeping. </gray><yellow>{remaining}</yellow><gray> remaining.</gray>",
                        Map.of("sleeping", String.valueOf(sleeping), "required", String.valueOf(required),
                                "remaining", String.valueOf(required - sleeping)), true));
            }
        }
    }

    private boolean counts(Player player) {
        if (player.isSleepingIgnored()) {
            return false;
        }
        // Whoever is in bed takes part, no matter how long they have been lying there.
        if (plugin.configValues().afkIgnoredBySleep() && plugin.afk().isAfk(player) && !player.isSleeping()) {
            return false;
        }
        return !plugin.configValues().ignoreSpectators() || player.getGameMode() != GameMode.SPECTATOR;
    }

    static int required(int totalPlayers, String mode, int percent, int fixedPlayers) {
        if (totalPlayers <= 0) {
            return 0;
        }
        if (mode.equals("fixed")) {
            return Math.max(1, Math.min(totalPlayers, fixedPlayers));
        }
        int validPercent = Math.max(1, Math.min(100, percent));
        return Math.max(1, (int) Math.ceil(totalPlayers * (validPercent / 100.0)));
    }

    private void skip(World world, boolean night) {
        if (night) {
            world.setTime(0);
        }
        if (plugin.configValues().clearWeather()) {
            world.setStorm(false);
            world.setThundering(false);
        }
    }

    private void resetPhantoms(World world) {
        String mode = plugin.configValues().phantomResetMode();
        if (mode.equals("none")) {
            return;
        }
        for (Player player : mode.equals("all") ? Bukkit.getOnlinePlayers() : world.getPlayers()) {
            if (mode.equals("sleeping") && !player.isSleeping()) {
                continue;
            }
            player.setStatistic(Statistic.TIME_SINCE_REST, 0);
        }
    }

    private void playAnimation(World world) {
        if (!plugin.configValues().sleepAnimationEnabled()) {
            return;
        }
        int particles = Math.max(1, Math.min(1000, plugin.configValues().sleepAnimationParticles()));
        for (Player player : world.getPlayers()) {
            if (!player.isSleeping()) {
                continue;
            }
            Location location = player.getLocation().add(0, 1, 0);
            world.spawnParticle(Particle.END_ROD, location, particles, 0.7, 0.5, 0.7, 0.03);
            player.playSound(location, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7F, 1.4F);
        }
    }
}
