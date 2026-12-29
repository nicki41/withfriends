package de.withfriends;

import com.destroystokyo.paper.event.player.PlayerAdvancementCriterionGrantEvent;
import de.withfriends.telemetry.TelemetryReporter;
import io.papermc.paper.event.player.AsyncChatEvent;
import io.papermc.paper.event.server.ServerResourcesReloadedEvent;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.LongFunction;
import java.util.function.ToLongFunction;
import java.util.stream.Stream;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerBedLeaveEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.RenderType;
import org.bukkit.scoreboard.Scoreboard;

public final class WithFriendsPlugin extends JavaPlugin implements Listener, TabExecutor {
    static final String ADMIN_PERMISSION = "withfriends.admin";
    private static final DateTimeFormatter SEEN_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
            .withZone(ZoneId.systemDefault());
    private static final int TOP_SIZE = 10;
    private static final int MAX_AFK_REASON_LENGTH = 100;
    private static final long AUTOSAVE_TICKS = 5L * 60 * 20;

    /** Who a player last exchanged a private message with, for /reply. */
    private final Map<UUID, UUID> messagePartners = new HashMap<>();

    // Read by the chat thread as well.
    private volatile ConfigValues configValues;
    private PlayerDataStore playerData;
    private DeathChestManager deathChestManager;
    private DeathChestHoppers deathChestHoppers;
    private AfkManager afkManager;
    private SleepVote sleepVote;
    private SeatManager seatManager;
    private StillMissing stillMissing;
    private TelemetryReporter telemetry;
    private Scoreboard scoreboard;
    private BukkitTask tablistTask;
    private boolean tabNamesSet;

    @Override
    public void onEnable() {
        playerData = new PlayerDataStore(getDataFolder().toPath().resolve("players.json"));
        try {
            playerData.load();
        } catch (IllegalStateException exception) {
            getLogger().warning(exception.getMessage() + "; starting with an empty player cache.");
        }
        deathChestManager = new DeathChestManager(this);
        deathChestManager.load();
        deathChestHoppers = new DeathChestHoppers(deathChestManager);
        afkManager = new AfkManager(this);
        sleepVote = new SleepVote(this);
        seatManager = new SeatManager(this);
        stillMissing = new StillMissing(this, playerData);
        stillMissing.load();
        telemetry = new TelemetryReporter(this);
        // Players who are online already, after /reload or a plugin manager enabled the plugin.
        Bukkit.getOnlinePlayers().forEach(playerData::joined);
        reloadWithFriends();
        afkManager.start();

        Bukkit.getPluginManager().registerEvents(this, this);
        registerCommands();
        deathChestManager.checkUnmarkedChests();
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            seatManager.cleanup();
            afkManager.tick();
            deathChestManager.trackGround();
        }, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, this::autosave, AUTOSAVE_TICKS, AUTOSAVE_TICKS);
        getLogger().info("withfriends enabled.");
    }

    @Override
    public void onDisable() {
        if (telemetry == null) {
            // Enabling failed before anything was set up - there is nothing to save.
            return;
        }
        telemetry.stop();
        ReadOnlyMenu.closeAll(Bukkit.getOnlinePlayers());
        afkManager.stop();
        seatManager.removeAll();
        playerData.closeSessions();
        savePlayerData();
        deathChestManager.save();
        stillMissing.save();
    }

    AfkManager afk() {
        return afkManager;
    }

    SleepVote sleepVote() {
        return sleepVote;
    }

    ConfigValues configValues() {
        return configValues;
    }

    private void registerCommands() {
        for (String name : List.of("withfriends", "afk", "playtime", "deaths", "seen", "coords",
                "distance", "msg", "reply", "enderchest", "deathchest", "missing")) {
            if (getCommand(name) != null) {
                getCommand(name).setExecutor(this);
                getCommand(name).setTabCompleter(this);
            }
        }
    }

    private void reloadWithFriends() {
        String bundledConfig = YamlFiles.bundledText(this, "config.yml");
        Optional<YamlConfiguration> loadedConfig = YamlFiles.loadAndComplete(getDataFolder().toPath().resolve("config.yml"),
                bundledConfig, getLogger()::warning);
        YamlConfiguration config = loadedConfig.orElseGet(() -> YamlFiles.parseBundled(bundledConfig));
        configValues = ConfigValues.from(config, loadLanguage(config.getString("general.language", "en")));
        setupScoreboard();
        restartTablistTask();
        updateAllTabNames();
        updateAllDeathScores();
        afkManager.reload();
        deathChestHoppers.configure(this, configValues.deathChestOwnerOnly());
        // A config.yml that can't be read may say "enabled: false" - nothing is sent then.
        telemetry.configure(loadedConfig.isPresent() && config.getBoolean("telemetry.enabled", true));
        stillMissing.reload();
    }

    private FileConfiguration loadLanguage(String language) {
        String code = language.trim().equalsIgnoreCase("de") ? "de" : "en";
        String bundled = YamlFiles.bundledText(this, "lang/" + code + ".yml");
        return YamlFiles.loadAndComplete(getDataFolder().toPath().resolve("lang/" + code + ".yml"), bundled, getLogger()::warning)
                .orElseGet(() -> YamlFiles.parseBundled(bundled));
    }

    private void setupScoreboard() {
        scoreboard = Bukkit.getScoreboardManager().getMainScoreboard();

        if (configValues.nametagHeartsEnabled()) {
            Objective hearts = getOrCreateObjective(configValues.heartsObjectiveName(), Criteria.HEALTH,
                    configValues.heartsDisplayName(), RenderType.HEARTS);
            hearts.setDisplaySlot(DisplaySlot.BELOW_NAME);
        } else {
            hideObjective(configValues.heartsObjectiveName());
        }

        if (configValues.deathsInTablist()) {
            Objective deaths = getOrCreateObjective(configValues.deathsTablistObjectiveName(), Criteria.DUMMY,
                    configValues.deathsDisplayName(), RenderType.INTEGER);
            deaths.setDisplaySlot(DisplaySlot.PLAYER_LIST);
        } else {
            hideObjective(configValues.deathsTablistObjectiveName());
        }

        if (configValues.deathsInScoreboard()) {
            Objective deaths = getOrCreateObjective(configValues.deathsScoreboardObjectiveName(), Criteria.DUMMY,
                    configValues.deathsDisplayName(), RenderType.INTEGER);
            deaths.setDisplaySlot(DisplaySlot.SIDEBAR);
        } else {
            hideObjective(configValues.deathsScoreboardObjectiveName());
        }
    }

    private Objective getOrCreateObjective(String name, Criteria criteria, Component displayName, RenderType renderType) {
        Objective objective = scoreboard.getObjective(name);
        if (objective != null && !objective.getTrackedCriteria().equals(criteria)) {
            objective.unregister();
            objective = null;
        }
        if (objective != null) {
            objective.displayName(displayName);
            objective.setRenderType(renderType);
            return objective;
        }
        return scoreboard.registerNewObjective(name, criteria, displayName, renderType);
    }

    private void hideObjective(String name) {
        Objective objective = scoreboard.getObjective(name);
        if (objective != null) {
            objective.setDisplaySlot(null);
        }
    }

    private void updateAllDeathScores() {
        Bukkit.getOnlinePlayers().forEach(this::updateDeathScore);
    }

    private void updateDeathScore(Player player) {
        int deaths = playerData.deaths(player.getUniqueId());
        updateObjectiveScore(configValues.deathsTablistObjectiveName(), player.getName(), deaths);
        updateObjectiveScore(configValues.deathsScoreboardObjectiveName(), player.getName(), deaths);
    }

    private void updateObjectiveScore(String objectiveName, String playerName, int value) {
        Objective objective = scoreboard.getObjective(objectiveName);
        if (objective != null) {
            objective.getScore(playerName).setScore(value);
        }
    }

    private void restartTablistTask() {
        if (tablistTask != null) {
            tablistTask.cancel();
            tablistTask = null;
        }
        long intervalTicks = Math.max(1, configValues.tablistUpdateIntervalSeconds()) * 20L;
        tablistTask = Bukkit.getScheduler().runTaskTimer(this, this::updateAllTabNames, 20L, intervalTicks);
    }

    private void updateAllTabNames() {
        if (tabNamesSet && !managesTabNames()) {
            // Take back the names set before a reload, once - from now on they belong to other plugins.
            Bukkit.getOnlinePlayers().forEach(player -> player.playerListName(null));
            tabNamesSet = false;
        }
        Bukkit.getOnlinePlayers().forEach(this::updateTabName);
    }

    private boolean managesTabNames() {
        return configValues.tablistWorldPrefixEnabled() || configValues.enabled("afk");
    }

    void updateTabName(Player player) {
        if (!managesTabNames()) {
            return;
        }
        tabNamesSet = true;
        Component name = Component.text(player.getName());
        if (configValues.tablistWorldPrefixEnabled()) {
            name = configValues.worldTag(worldKey(player.getWorld()), player.getWorld().getName()).append(name);
        }
        if (afkManager.isAfk(player)) {
            name = name.append(configValues.afkSuffix());
        }
        if (!name.equals(player.playerListName())) {
            player.playerListName(name);
        }
    }

    /** The world with this name, or null if it is not loaded. */
    World loadedWorld(String name) {
        return Bukkit.getWorld(name);
    }

    String worldKey(World world) {
        return worldKey(world.getKey());
    }

    /** The key of a world's name and tag in the configuration: one of the three normal worlds, or "custom". */
    static String worldKey(NamespacedKey world) {
        return switch (world.asString()) {
            case "minecraft:overworld" -> "overworld";
            case "minecraft:the_nether" -> "nether";
            case "minecraft:the_end" -> "end";
            default -> "custom";
        };
    }

    /** Sends a message about a player to everyone but those who must not know that the player is online. */
    void broadcastFrom(Player subject, Component message) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.canSee(subject)) {
                player.sendMessage(message);
            }
        }
        Bukkit.getConsoleSender().sendMessage(message);
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        playerData.joined(player);
        afkManager.joined(player);
        updateDeathScore(player);
        // No message at all means that another plugin hides the player, e.g. because they are vanished.
        if (configValues.joinMessageEnabled() && event.joinMessage() != null) {
            event.joinMessage(configValues.joinMessage(player));
        }
        Bukkit.getScheduler().runTaskLater(this, () -> {
            if (player.isOnline()) {
                updateTabName(player);
                sendJoinSummary(player);
            }
        }, 1L);
        stillMissing.remember(player);
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        if (configValues.leaveMessageEnabled() && event.quitMessage() != null) {
            event.quitMessage(configValues.leaveMessage(player));
        }
        seatManager.removeSeat(player.getUniqueId());
        playerData.left(player);
        savePlayerData();
        afkManager.left(player);
        deathChestManager.left(player);
        messagePartners.remove(player.getUniqueId());
        sleepVote.checkLater(true);
    }

    @EventHandler
    public void onPlayerChangedWorld(PlayerChangedWorldEvent event) {
        updateTabName(event.getPlayer());
        sleepVote.checkLater(false);
    }

    // Late, so that plugins that cancel the death, keep the inventory or take items out of the drops
    // are done - a chest filled before that would double the items.
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        if (configValues.enabled("deaths")) {
            playerData.incrementDeaths(player);
            updateDeathScore(player);
            savePlayerData();
        }
        if (configValues.enabled("death-messages")) {
            replaceDeathMessage(event);
        }
        if (configValues.enabled("death-chest")) {
            deathChestManager.handleDeath(event);
        }
    }

    private void replaceDeathMessage(PlayerDeathEvent event) {
        Player player = event.getEntity();
        Component original = event.deathMessage();
        event.deathMessage(null);
        Map<String, String> placeholders = locationPlaceholders(player.getLocation());
        placeholders.put("player", player.getName());
        placeholders.put("deaths", String.valueOf(playerData.deaths(player.getUniqueId())));
        placeholders.put("location", deathLocationSuffix(placeholders));
        Component message;
        if (configValues.deathShowCause() && original != null) {
            message = original.colorIfAbsent(NamedTextColor.GRAY).append(configValues.format(placeholders.get("location")));
        } else {
            message = configValues.message(configValues.deathMessageOnlyForPlayer() ? "death.player" : "death.server",
                    "<gray>[</gray><red>✖</red><gray>]</gray> <white>{player}</white><gray> died.</gray>{location}",
                    placeholders, false);
        }
        if (configValues.deathClickToCopy() && configValues.deathShowCoordinates()) {
            message = copyOnClick(message, placeholders.get("coordinates"));
        }
        if (configValues.deathMessageOnlyForPlayer()) {
            player.sendMessage(message);
        } else {
            broadcastFrom(player, message);
        }
    }

    private Component copyOnClick(Component message, String coordinates) {
        return message.clickEvent(ClickEvent.copyToClipboard(coordinates))
                .hoverEvent(HoverEvent.showText(Component.text(configValues.plainText("copy-hover", "Click to copy the coordinates"))));
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlayerBedEnter(PlayerBedEnterEvent event) {
        if (event.getBedEnterResult() == PlayerBedEnterEvent.BedEnterResult.OK) {
            sleepVote.checkLater(true);
        }
    }

    @EventHandler
    public void onPlayerBedLeave(PlayerBedLeaveEvent event) {
        sleepVote.checkLater(true);
    }

    @EventHandler
    public void onActivity(PlayerMoveEvent event) {
        if (event.hasChangedPosition() || event.hasChangedOrientation()) {
            afkManager.markActive(event.getPlayer());
        }
    }

    @EventHandler
    public void onActivity(PlayerInteractEvent event) {
        afkManager.markActive(event.getPlayer());
    }

    @EventHandler
    public void onActivity(PlayerCommandPreprocessEvent event) {
        String label = event.getMessage().substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        // /afk decides itself: coming back first would make it impossible to switch AFK off with it.
        if (!label.equals("afk") && !label.equals("withfriends:afk")) {
            afkManager.markActive(event.getPlayer());
        }
    }

    @EventHandler
    public void onActivity(InventoryClickEvent event) {
        if (event.getWhoClicked() instanceof Player player) {
            afkManager.markActive(player);
        }
    }

    // After protection plugins, which deny using blocks in other people's areas.
    @EventHandler(priority = EventPriority.HIGH)
    public void onSit(PlayerInteractEvent event) {
        Block block = event.getClickedBlock();
        Player player = event.getPlayer();
        if (!configValues.enabled("sitting") || block == null || event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK || event.useInteractedBlock() == Event.Result.DENY) {
            return;
        }
        if (configValues.sitOnlyEmptyHand() && event.getItem() != null && event.getItem().getType() != Material.AIR) {
            return;
        }
        if (!SeatManager.isSeat(block.getBlockData()) || player.isSneaking() || player.isInsideVehicle()
                || player.getGameMode() == GameMode.SPECTATOR || !player.hasPermission("withfriends.sit")
                || !seatManager.canSit(block)) {
            return;
        }
        event.setCancelled(true);
        seatManager.sit(player, block);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onStandUp(EntityDismountEvent event) {
        seatManager.stoodUp(event.getEntity(), event.getDismounted());
    }

    @EventHandler
    public void onAfkDamage(EntityDamageEvent event) {
        // /kill and the void still have to work.
        if (event.getCause() != EntityDamageEvent.DamageCause.KILL && event.getCause() != EntityDamageEvent.DamageCause.VOID
                && configValues.enabled("afk") && configValues.afkDamageImmunity()
                && event.getEntity() instanceof Player player && afkManager.isProtected(player)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onAfkVelocity(PlayerVelocityEvent event) {
        if (configValues.enabled("afk") && configValues.afkKnockbackImmunity() && afkManager.isProtected(event.getPlayer())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        Player player = event.getPlayer();
        Bukkit.getScheduler().runTask(this, () -> afkManager.markActive(player));
        if (configValues.enabled("chat-mentions")) {
            highlightMentions(event);
        }
        if (!configValues.enabled("custom-chat")) {
            return;
        }
        Map<String, String> hover = Map.of(
                "deaths", String.valueOf(playerData.deaths(player.getUniqueId())),
                "playtime", formatDuration(playerData.playtimeSeconds(player.getUniqueId()))
        );
        Component name = Component.text(player.getName()).hoverEvent(HoverEvent.showText(configValues.chatHover(hover)));
        String format = configValues.chatFormat();
        Component world = configValues.chatWorldPrefix(worldKey(player.getWorld()), player.getWorld().getName());
        event.renderer((source, sourceDisplayName, message, viewer) -> chatComponent(format, world, name, message));
    }

    /** Colors every @name of a player the sender can see, and plays a sound for them. */
    private void highlightMentions(AsyncChatEvent event) {
        Player sender = event.getPlayer();
        ChatMentions mentions = new ChatMentions(name -> {
            Player player = findOnline(sender, name);
            return player == null ? null : player.getName();
        }, configValues::mention);
        Component message = mentions.highlight(event.message());
        if (mentions.mentioned().isEmpty()) {
            return;
        }
        event.message(message);
        if (configValues.mentionSound()) {
            Bukkit.getScheduler().runTask(this, () -> mentions.mentioned().stream().map(Bukkit::getPlayerExact)
                    .filter(player -> player != null && !player.equals(sender))
                    .forEach(player -> player.playSound(player.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7F, 1.4F)));
        }
    }

    private Component chatComponent(String format, Component world, Component playerName, Component message) {
        String marker = "{player}";
        int playerIndex = format.indexOf(marker);
        if (playerIndex < 0) {
            return renderChatSection(format, world).append(playerName).append(Component.text(": ")).append(message);
        }
        String before = format.substring(0, playerIndex);
        String after = format.substring(playerIndex + marker.length());
        return renderChatSection(before, world)
                .append(playerName)
                .append(renderChatSection(after, world))
                .append(message);
    }

    private Component renderChatSection(String section, Component world) {
        Component result = Component.empty();
        String[] segments = section.split("\\{world\\}", -1);
        for (int index = 0; index < segments.length; index++) {
            result = result.append(configValues.format(segments[index]));
            if (index < segments.length - 1) {
                result = result.append(world);
            }
        }
        return result;
    }

    @EventHandler
    public void onReadOnlyMenuClick(InventoryClickEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof ReadOnlyMenu menu) {
            event.setCancelled(true);
            menu.clicked(event.getRawSlot());
        }
    }

    @EventHandler
    public void onReadOnlyMenuDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof ReadOnlyMenu) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProgress(PlayerAdvancementCriterionGrantEvent event) {
        stillMissing.gotCriterion(event.getPlayer(), event.getAdvancementProgress(), event.getCriterion());
    }

    /** Datapacks were loaded again, with other advancements perhaps. */
    @EventHandler
    public void onResourcesReloaded(ServerResourcesReloadedEvent event) {
        stillMissing.reload();
    }

    // Death chests that already exist stay locked and tracked when the feature is switched off.
    @EventHandler(ignoreCancelled = true)
    public void onDeathChestOpen(InventoryOpenEvent event) {
        deathChestManager.onInventoryOpen(event);
    }

    @EventHandler
    public void onDeathChestClose(InventoryCloseEvent event) {
        deathChestManager.onInventoryClose(event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDeathChestBreak(BlockBreakEvent event) {
        deathChestManager.onBreak(event.getBlock(), event.getPlayer(), event);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent event) {
        deathChestManager.onExplosion(event.blockList());
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent event) {
        deathChestManager.onExplosion(event.blockList());
    }

    // Withers break blocks without an explosion.
    @EventHandler(ignoreCancelled = true)
    public void onDeathChestEaten(EntityChangeBlockEvent event) {
        deathChestManager.onEntityChange(event);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeathChestBroken(BlockBreakEvent event) {
        deathChestManager.onBlockGone(event.getBlock());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeathChestExploded(EntityExplodeEvent event) {
        event.blockList().forEach(deathChestManager::onBlockGone);
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeathChestExploded(BlockExplodeEvent event) {
        event.blockList().forEach(deathChestManager::onBlockGone);
    }

    // Something else took the chest away, or nothing could be placed here.
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeathChestReplaced(BlockPlaceEvent event) {
        deathChestManager.onBlockGone(event.getBlock());
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        return switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "withfriends" -> handleAdminCommand(sender, label, args);
            case "afk" -> handleAfk(sender, args);
            case "playtime" -> handlePlaytime(sender, args);
            case "deaths" -> handleDeaths(sender, args);
            case "seen" -> handleSeen(sender, args);
            case "coords" -> handleCoords(sender, args);
            case "distance" -> handleDistance(sender, args);
            case "msg" -> handleMessage(sender, args);
            case "reply" -> handleReply(sender, args);
            case "enderchest" -> handleEnderChest(sender, args);
            case "deathchest" -> handleDeathChest(sender);
            case "missing" -> handleMissing(sender, args);
            default -> false;
        };
    }

    private boolean handleAdminCommand(CommandSender sender, String label, String[] args) {
        if (!sender.hasPermission(ADMIN_PERMISSION)) {
            sender.sendMessage(configValues.message("no-permission", "<red>You do not have permission to do that.</red>", Map.of()));
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("status")) {
            sender.sendMessage(configValues.message("status", "<gray>Online:</gray> <white>{online}</white> <gray>| Sleep mode:</gray> <white>{mode}</white>",
                    Map.of("online", String.valueOf(Bukkit.getOnlinePlayers().size()), "mode", configValues.sleepMode())));
            return true;
        }
        if (args[0].equalsIgnoreCase("reload")) {
            reloadWithFriends();
            sender.sendMessage(configValues.message("reload", "<green>Config reloaded.</green>", Map.of()));
            return true;
        }
        return usage(sender, "/" + label + " <reload|status>");
    }

    private boolean handleAfk(CommandSender sender, String[] args) {
        if (!configValues.enabled("afk") || !configValues.enabled("afk-command")) {
            return commandDisabled(sender);
        }
        if (!(sender instanceof Player player)) {
            return playersOnly(sender);
        }
        String reason = String.join(" ", args).trim();
        afkManager.toggle(player, reason.substring(0, Math.min(reason.length(), MAX_AFK_REASON_LENGTH)));
        return true;
    }

    private boolean handlePlaytime(CommandSender sender, String[] args) {
        if (!configValues.enabled("playtime-command")) {
            return commandDisabled(sender);
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("top")) {
            return showTop(sender, configValues.message("playtime-top", "<gray>Most playtime:</gray>", Map.of()),
                    playerData::playtimeSeconds, this::formatDuration);
        }
        UUID target = findKnown(sender, args);
        if (target == null) {
            return args.length == 0 ? usage(sender, "/playtime <player|top>") : playerNotFound(sender, args[0]);
        }
        sender.sendMessage(configValues.message("playtime", "<gray>{player}'s playtime:</gray> <white>{playtime}</white>",
                Map.of("player", playerData.data(target).name, "playtime", formatDuration(playerData.playtimeSeconds(target)))));
        return true;
    }

    private boolean handleDeaths(CommandSender sender, String[] args) {
        if (!configValues.enabled("deaths") || !configValues.enabled("deaths-command")) {
            return commandDisabled(sender);
        }
        if (args.length > 0 && args[0].equalsIgnoreCase("top")) {
            return showTop(sender, configValues.message("deaths-top", "<gray>Most deaths:</gray>", Map.of()),
                    playerData::deaths, String::valueOf);
        }
        UUID target = findKnown(sender, args);
        if (target == null) {
            return args.length == 0 ? usage(sender, "/deaths <player|top>") : playerNotFound(sender, args[0]);
        }
        sender.sendMessage(configValues.message("deaths-count", "<gray>{player}'s deaths:</gray> <white>{deaths}</white>",
                Map.of("player", playerData.data(target).name, "deaths", String.valueOf(playerData.deaths(target)))));
        return true;
    }

    private boolean showTop(CommandSender sender, Component title, ToLongFunction<UUID> value, LongFunction<String> format) {
        List<PlayerDataStore.TopEntry> entries = playerData.top(value, TOP_SIZE);
        if (entries.isEmpty()) {
            sender.sendMessage(configValues.message("top-empty", "<gray>There is nothing to show yet.</gray>", Map.of()));
            return true;
        }
        sender.sendMessage(title);
        for (int i = 0; i < entries.size(); i++) {
            sender.sendMessage(configValues.message("top-entry", "<gray>{rank}.</gray> <white>{player}</white> <gray>-</gray> <white>{value}</white>",
                    Map.of("rank", String.valueOf(i + 1), "player", entries.get(i).name(), "value", format.apply(entries.get(i).value())), false));
        }
        return true;
    }

    /** The player named in the arguments, online or not, or the sender if there is no argument. */
    private UUID findKnown(CommandSender sender, String[] args) {
        if (args.length == 0) {
            return sender instanceof Player player ? player.getUniqueId() : null;
        }
        return playerData.findByName(args[0]).orElse(null);
    }

    private boolean handleSeen(CommandSender sender, String[] args) {
        if (!configValues.enabled("seen-command")) {
            return commandDisabled(sender);
        }
        if (args.length != 1) {
            return usage(sender, "/seen <player>");
        }
        Player online = findOnline(sender, args[0]);
        if (online != null) {
            sender.sendMessage(configValues.message("seen-online", "<white>{player}</white><gray> is online right now.</gray>", Map.of("player", online.getName())));
            return true;
        }
        PlayerDataStore.PlayerRecord data = playerData.findByName(args[0]).map(playerData::data).orElse(null);
        if (data == null) {
            return playerNotFound(sender, args[0]);
        }
        String lastSeen = data.lastSeen == null ? configValues.plainText("seen-unknown-time", "unknown") : formatInstant(data.lastSeen);
        sender.sendMessage(configValues.message("seen", "<white>{player}</white><gray> was last seen:</gray> <white>{last-seen}</white>",
                Map.of("player", data.name, "last-seen", lastSeen)));
        return true;
    }

    private boolean handleCoords(CommandSender sender, String[] args) {
        if (!configValues.enabled("coords-command")) {
            return commandDisabled(sender);
        }
        if (!(sender instanceof Player player)) {
            return playersOnly(sender);
        }
        Map<String, String> placeholders = locationPlaceholders(player.getLocation());
        placeholders.put("player", player.getName());
        Component coordinates = copyOnClick(configValues.message("coords",
                "<gray>[</gray><aqua>⌖</aqua><gray>]</gray> <white>{player}</white><gray>: </gray><yellow>{coordinates}</yellow> {world}",
                placeholders, false), placeholders.get("coordinates"));
        if (args.length == 0) {
            Bukkit.broadcast(coordinates);
            return true;
        }
        Player target = findOnline(sender, args[0]);
        if (target == null) {
            return playerNotFound(sender, args[0]);
        }
        target.sendMessage(coordinates);
        sender.sendMessage(configValues.message("coords-sent", "<gray>Coordinates sent to </gray><white>{player}</white><gray>.</gray>",
                Map.of("player", target.getName())));
        return true;
    }

    private boolean handleDistance(CommandSender sender, String[] args) {
        if (!configValues.enabled("distance-command")) {
            return commandDisabled(sender);
        }
        if (!(sender instanceof Player player)) {
            return playersOnly(sender);
        }
        if (args.length != 1) {
            return usage(sender, "/distance <player>");
        }
        Player target = findOnline(sender, args[0]);
        if (target == null) {
            return playerNotFound(sender, args[0]);
        }
        if (!target.getWorld().equals(player.getWorld())) {
            sender.sendMessage(configValues.message("distance-different-world", "<white>{player}</white><gray> is in another dimension.</gray>",
                    Map.of("player", target.getName())));
            return true;
        }
        int distance = (int) Math.round(player.getLocation().distance(target.getLocation()));
        sender.sendMessage(configValues.message("distance", "<gray>Distance to </gray><white>{player}</white><gray>:</gray> <yellow>{distance} blocks</yellow>",
                Map.of("player", target.getName(), "distance", String.valueOf(distance))));
        return true;
    }

    private boolean handleMessage(CommandSender sender, String[] args) {
        if (!configValues.enabled("private-messages")) {
            return commandDisabled(sender);
        }
        if (args.length < 2) {
            return usage(sender, "/msg <player> <message>");
        }
        Player target = findOnline(sender, args[0]);
        if (target == null) {
            return playerNotFound(sender, args[0]);
        }
        sendPrivateMessage(sender, target, String.join(" ", Arrays.copyOfRange(args, 1, args.length)));
        return true;
    }

    private boolean handleReply(CommandSender sender, String[] args) {
        if (!configValues.enabled("private-messages")) {
            return commandDisabled(sender);
        }
        if (!(sender instanceof Player player)) {
            return playersOnly(sender);
        }
        if (args.length == 0) {
            return usage(sender, "/reply <message>");
        }
        UUID partner = messagePartners.get(player.getUniqueId());
        Player target = partner == null ? null : Bukkit.getPlayer(partner);
        if (target == null) {
            sender.sendMessage(configValues.message("reply-nobody", "<gray>There is nobody to reply to.</gray>", Map.of()));
            return true;
        }
        sendPrivateMessage(sender, target, String.join(" ", args));
        return true;
    }

    private void sendPrivateMessage(CommandSender sender, Player target, String text) {
        // Shown identically to both sides: [world][sender -> recipient]: message - same world tag
        // style as the tab list, chat and /coords.
        Component full = configValues.message("msg",
                "{world}<gray>[</gray><white>{sender}</white><gray> -> </gray><white>{recipient}</white><gray>]</gray><dark_gray>:</dark_gray> ",
                Map.of("world", sender instanceof Player player ? worldTagText(player.getWorld()) : "",
                        "sender", sender.getName(), "recipient", target.getName()), false)
                .append(Component.text(text));
        target.sendMessage(full);
        if (!target.equals(sender)) {
            sender.sendMessage(full);
        }
        if (sender instanceof Player player) {
            messagePartners.put(player.getUniqueId(), target.getUniqueId());
            messagePartners.put(target.getUniqueId(), player.getUniqueId());
        }
        if (afkManager.isAfk(target)) {
            sender.sendMessage(configValues.message("msg-afk", "<white>{player}</white><gray> is AFK and may not see this.</gray>",
                    Map.of("player", target.getName())));
        }
    }

    private boolean handleEnderChest(CommandSender sender, String[] args) {
        if (!configValues.enabled("enderchest")) {
            return commandDisabled(sender);
        }
        if (!(sender instanceof Player player)) {
            return playersOnly(sender);
        }
        Player target = args.length == 0 ? player : findOnline(sender, args[0]);
        if (target == null) {
            return playerNotFound(sender, args[0]);
        }
        boolean ownChest = target.equals(player);
        if (!ownChest && !player.hasPermission("withfriends.enderchest.others")) {
            sender.sendMessage(configValues.message("no-permission", "<red>You do not have permission to do that.</red>", Map.of()));
        } else if (ownChest && configValues.enderChestEditable()) {
            player.openInventory(player.getEnderChest());
        } else {
            player.openInventory(new EnderChestViewer(target.getEnderChest(), configValues.enderChestTitle(target)).getInventory());
        }
        return true;
    }

    private boolean handleDeathChest(CommandSender sender) {
        if (!configValues.enabled("death-chest") || !configValues.enabled("deathchest-command")) {
            return commandDisabled(sender);
        }
        if (!(sender instanceof Player player)) {
            return playersOnly(sender);
        }
        List<DeathChestManager.ChestRecord> chests = deathChestManager.chestsOf(player.getUniqueId());
        if (chests.isEmpty()) {
            player.sendMessage(configValues.message("death-chest.list-empty", "<gray>You have no death chest.</gray>", Map.of()));
            return true;
        }
        player.sendMessage(configValues.message("death-chest.list", "<gray>Your death chests:</gray>", Map.of()));
        for (DeathChestManager.ChestRecord chest : chests) {
            World world = loadedWorld(chest.world);
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("coordinates", chest.coordinates());
            placeholders.put("world", world == null ? chest.world + " " : worldTagText(world));
            boolean timed = chest.expireAt > 0;
            if (timed) {
                placeholders.put("time", formatCountdown(Math.max(0, chest.expireAt - System.currentTimeMillis()) / 1000));
            }
            player.sendMessage(copyOnClick(configValues.message(timed ? "death-chest.list-entry-timed" : "death-chest.list-entry",
                    "<white>{coordinates}</white> {world}", placeholders, false), chest.coordinates()));
        }
        return true;
    }

    private boolean handleMissing(CommandSender sender, String[] args) {
        if (!configValues.enabled("missing")) {
            return commandDisabled(sender);
        }
        if (!(sender instanceof Player player)) {
            return playersOnly(sender);
        }
        if (args.length == 0) {
            if (!stillMissing.open(player)) {
                player.sendMessage(configValues.message("missing.empty", "<gray>There is nothing to show here.</gray>", Map.of()));
            }
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "quiet" -> player.sendMessage(stillMissing.toggleQuiet(player)
                    ? configValues.message("missing.quiet-on", "<gray>No line above the hotbar any more.</gray>", Map.of())
                    : configValues.message("missing.quiet-off", "<gray>The line above the hotbar is back.</gray>", Map.of()));
            case "private" -> player.sendMessage(stillMissing.togglePrivate(player)
                    ? configValues.message("missing.private-on", "<gray>Others don't see any more what you have.</gray>", Map.of())
                    : configValues.message("missing.private-off", "<gray>Others see what you have again.</gray>", Map.of()));
            default -> usage(sender, "/missing [quiet|private]");
        }
        return true;
    }

    private void sendJoinSummary(Player player) {
        if (!configValues.enabled("join-summary")) {
            return;
        }
        List<String> onlinePlayers = visiblePlayers(player).map(Player::getName).sorted().toList();
        int maxNames = Math.max(0, configValues.joinSummaryMaxNames());
        String online = onlinePlayers.stream().limit(maxNames).reduce((left, right) -> left + ", " + right).orElse("-");
        if (onlinePlayers.size() > maxNames) {
            online += " +" + (onlinePlayers.size() - maxNames);
        }
        if (configValues.joinSummaryOnline()) {
            player.sendMessage(configValues.message("join-summary.online", "<gray>Online </gray><white>{count}</white><gray>:</gray> <white>{players}</white>",
                    Map.of("count", String.valueOf(onlinePlayers.size()), "players", online), false));
        }
        long time = player.getWorld().getTime();
        int hour = (int) ((time / 1000 + 6) % 24);
        int minute = (int) ((time % 1000) * 60 / 1000);
        long day = player.getWorld().getFullTime() / 24000 + 1;
        if (configValues.joinSummaryTime()) {
            player.sendMessage(configValues.message("join-summary.time", "<gray>Day </gray><white>{day}</white><gray>, </gray><white>{time}</white>",
                    Map.of("day", String.valueOf(day), "time", String.format(Locale.ROOT, "%02d:%02d", hour, minute)), false));
        }
        if (configValues.joinSummaryDeaths()) {
            player.sendMessage(configValues.message("join-summary.deaths", "<gray>Deaths:</gray> <white>{deaths}</white>",
                    Map.of("deaths", String.valueOf(playerData.deaths(player.getUniqueId()))), false));
        }
    }

    private Map<String, String> locationPlaceholders(Location location) {
        Map<String, String> values = new HashMap<>();
        values.put("coordinates", location.getBlockX() + " " + location.getBlockY() + " " + location.getBlockZ());
        values.put("x", String.valueOf(location.getBlockX()));
        values.put("y", String.valueOf(location.getBlockY()));
        values.put("z", String.valueOf(location.getBlockZ()));
        values.put("dimension", friendlyWorldName(location.getWorld()));
        values.put("world", worldTagText(location.getWorld()));
        return values;
    }

    private String deathLocationSuffix(Map<String, String> placeholders) {
        String suffix = "";
        if (configValues.deathShowDimension()) {
            suffix += configValues.plainText("death.in-world", " <gray>in </gray>{world}")
                    .replace("{world}", placeholders.get("world").stripTrailing());
        }
        if (configValues.deathShowCoordinates()) {
            suffix += configValues.plainText("death.at-coordinates", " <gray>at </gray><yellow>{coordinates}</yellow>")
                    .replace("{coordinates}", placeholders.get("coordinates"));
        }
        return suffix;
    }

    private String friendlyWorldName(World world) {
        return configValues.worldLabel(worldKey(world), world.getName());
    }

    /** Raw, unparsed MiniMessage text for the colored world tag - see {@link ConfigValues#worldTagText}. */
    String worldTagText(World world) {
        return configValues.worldTagText(worldKey(world), world.getName());
    }

    private String formatDuration(long seconds) {
        long hours = seconds / 3600;
        long minutes = (seconds % 3600) / 60;
        return hours + "h " + minutes + "m";
    }

    private static String formatCountdown(long seconds) {
        return seconds / 60 + ":" + String.format(Locale.ROOT, "%02d", seconds % 60);
    }

    private String formatInstant(String instant) {
        try {
            return SEEN_FORMAT.format(Instant.parse(instant));
        } catch (RuntimeException ignored) {
            return instant;
        }
    }

    /** An online player by name, or null - also if the sender must not know that they are online. */
    private static Player findOnline(CommandSender sender, String name) {
        Player player = Bukkit.getPlayerExact(name);
        return player != null && sender instanceof Player viewer && !viewer.canSee(player) ? null : player;
    }

    private static Stream<? extends Player> visiblePlayers(CommandSender sender) {
        return Bukkit.getOnlinePlayers().stream().filter(player -> !(sender instanceof Player viewer) || viewer.canSee(player));
    }

    private boolean playersOnly(CommandSender sender) {
        sender.sendMessage(configValues.message("players-only", "<red>Only players can use this command.</red>", Map.of()));
        return true;
    }

    private boolean usage(CommandSender sender, String usage) {
        sender.sendMessage(configValues.message("usage", "<gray>Usage: </gray><white>{usage}</white>",
                Map.of("usage", ConfigValues.escape(usage))));
        return true;
    }

    private boolean commandDisabled(CommandSender sender) {
        sender.sendMessage(configValues.message("command-disabled", "<red>This feature is currently disabled.</red>", Map.of()));
        return true;
    }

    private boolean playerNotFound(CommandSender sender, String name) {
        sender.sendMessage(configValues.message("player-not-found", "<red>Player </red><white>{player}</white><red> was not found.</red>",
                Map.of("player", ConfigValues.escape(name))));
        return true;
    }

    private void autosave() {
        try {
            playerData.saveSessions();
        } catch (IllegalStateException exception) {
            getLogger().warning(exception.getMessage());
        }
        stillMissing.save();
    }

    private void savePlayerData() {
        try {
            playerData.save();
        } catch (IllegalStateException exception) {
            getLogger().warning(exception.getMessage());
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length != 1) {
            return List.of();
        }
        Stream<String> options = switch (command.getName().toLowerCase(Locale.ROOT)) {
            case "withfriends" -> sender.hasPermission(ADMIN_PERMISSION) ? Stream.of("reload", "status") : Stream.empty();
            case "missing" -> Stream.of("quiet", "private");
            case "playtime", "deaths" -> Stream.concat(Stream.of("top"), visiblePlayers(sender).map(Player::getName));
            case "seen", "coords", "distance", "msg", "enderchest" -> visiblePlayers(sender).map(Player::getName);
            default -> Stream.empty();
        };
        String typed = args[0].toLowerCase(Locale.ROOT);
        return options.filter(option -> option.toLowerCase(Locale.ROOT).startsWith(typed)).sorted().toList();
    }
}
