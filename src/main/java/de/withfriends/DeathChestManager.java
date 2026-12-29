package de.withfriends;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;

/**
 * Places a player's dropped items into a chest on death instead of scattering them on the ground.
 * Supports an "always"/"lava-only" trigger and a "permanent"/"timed" persistence mode, both configurable.
 */
final class DeathChestManager {
    private static final Type JSON_TYPE = new TypeToken<Map<String, ChestRecord>>() { }.getType();
    private static final BlockFace[] HORIZONTAL_FACES = {BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST};
    private static final int SINGLE_CHEST_SIZE = 27;

    private final WithFriendsPlugin plugin;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();
    private final Path file;
    private final Map<String, ChestRecord> records = new HashMap<>();
    /** The other half of double chests: its position to the key of the record. */
    private final Map<String, String> secondaryIndex = new HashMap<>();
    private final Map<String, BukkitTask> expiryTasks = new HashMap<>();
    private final Map<String, BukkitTask> warningTasks = new HashMap<>();
    /** Where every online player last stood on solid ground. */
    private final Map<UUID, Location> lastGround = new HashMap<>();

    DeathChestManager(WithFriendsPlugin plugin) {
        this.plugin = plugin;
        this.file = plugin.getDataFolder().toPath().resolve("deathchests.json");
    }

    void load() {
        if (!Files.exists(file)) {
            return;
        }
        try {
            String json = Files.readString(file, StandardCharsets.UTF_8);
            Map<String, ChestRecord> loaded = gson.fromJson(json, JSON_TYPE);
            if (loaded == null) {
                return;
            }
            long now = System.currentTimeMillis();
            loaded.forEach((key, record) -> {
                if (record == null || record.world == null || record.ownerId == null) {
                    return;
                }
                records.put(key, record);
                if (record.hasSecondary()) {
                    secondaryIndex.put(record.secondaryKey(), key);
                }
                if (record.expireAt > 0) {
                    long remaining = Math.max(0, record.expireAt - now);
                    Bukkit.getScheduler().runTask(plugin, () -> scheduleExpiry(key, remaining));
                }
            });
        } catch (IOException | RuntimeException exception) {
            plugin.getLogger().warning("Could not read deathchests.json" + PlayerDataStore.keepBrokenFile(file) + ": " + exception.getMessage());
        }
    }

    void save() {
        try {
            Files.createDirectories(file.getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, gson.toJson(records), StandardCharsets.UTF_8);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException exception) {
            plugin.getLogger().warning("Could not save deathchests.json: " + exception.getMessage());
        }
    }

    /** Remembers where players stand, for those who fall into the void. Runs every second. */
    void trackGround() {
        if (!plugin.configValues().enabled("death-chest") || !plugin.configValues().deathChestVoidRescue()) {
            lastGround.clear();
            return;
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!player.isFlying() && !player.isDead()
                    && player.getLocation().subtract(0, 0.5, 0).getBlock().isSolid()) {
                lastGround.put(player.getUniqueId(), player.getLocation());
            }
        }
    }

    void left(Player player) {
        lastGround.remove(player.getUniqueId());
    }

    void handleDeath(PlayerDeathEvent event) {
        if (event.getKeepInventory() || event.getDrops().isEmpty()) {
            return;
        }
        ConfigValues values = plugin.configValues();
        Player player = event.getEntity();
        Location chestLocation = chestLocation(player, values);
        if (chestLocation == null) {
            return;
        }

        List<ItemStack> items = event.getDrops().stream().filter(item -> item != null && !item.isEmpty()).toList();
        Placement placement = findPlacement(chestLocation, items.size() > SINGLE_CHEST_SIZE, values.deathChestSearchRadius(),
                horizontalFacing(player));
        Inventory inventory = placement == null ? null : placeChests(placement);
        if (inventory == null) {
            player.sendMessage(values.message("death-chest.no-space",
                    "<red>No free spot was found for a death chest - your items dropped instead.</red>", Map.of()));
            return;
        }

        // Only now that the chest is really there: whatever it does not take stays a regular drop.
        event.getDrops().clear();
        for (ItemStack item : items) {
            event.getDrops().addAll(inventory.addItem(item).values());
        }

        registerChest(placement, player, values);

        Block primary = placement.primary();
        player.sendMessage(values.message("death-chest.placed",
                "<gray>[</gray><gold>⛃</gold><gray>]</gray> <gray>Your items were placed in a chest at </gray><yellow>{coordinates}</yellow> {world}",
                Map.of("coordinates", primary.getX() + " " + primary.getY() + " " + primary.getZ(),
                        "world", plugin.worldTagText(primary.getWorld())), false));
    }

    /** Where the chest for this death belongs, or null if the items are to drop as usual. */
    private Location chestLocation(Player player, ConfigValues values) {
        Location death = player.getLocation();
        if (death.getY() < death.getWorld().getMinHeight()) {
            Location ground = lastGround.get(player.getUniqueId());
            boolean known = ground != null && death.getWorld().equals(ground.getWorld());
            return values.deathChestVoidRescue() && known ? ground : null;
        }
        if (values.deathChestMode().equals("lava-only") && !hasLavaNearby(death, values.deathChestLavaRadius())) {
            return null;
        }
        return death;
    }

    /** The death chest at this block, or null if there is none. */
    private ChestRecord recordAt(Block block) {
        String key = keyAt(block);
        return key == null ? null : records.get(key);
    }

    private String keyAt(Block block) {
        if (records.isEmpty()) {
            return null;
        }
        String key = key(block);
        return records.containsKey(key) ? key : secondaryIndex.get(key);
    }

    private boolean mayUse(ChestRecord record, Player player) {
        return !plugin.configValues().deathChestOwnerOnly() || record.ownerId.equals(player.getUniqueId().toString())
                || player.hasPermission(WithFriendsPlugin.ADMIN_PERMISSION);
    }

    private void denyIfLocked(ChestRecord record, Player player, Cancellable event) {
        if (record != null && !mayUse(record, player)) {
            event.setCancelled(true);
            player.sendMessage(plugin.configValues().message("death-chest.locked",
                    "<red>This death chest belongs to </red><white>{player}</white><red> - you may not open it.</red>",
                    Map.of("player", String.valueOf(record.ownerName))));
        }
    }

    void onInventoryOpen(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player) {
            String key = trackedKeyFor(event.getInventory());
            denyIfLocked(key == null ? null : records.get(key), player, event);
        }
    }

    /** Breaking a locked chest would drop its items for everyone. */
    void onBreak(Block block, Player player, Cancellable event) {
        denyIfLocked(recordAt(block), player, event);
    }

    /** Hoppers would empty a locked chest. */
    void onItemMove(InventoryMoveItemEvent event) {
        if (!records.isEmpty() && event.getSource().getType() == InventoryType.CHEST && plugin.configValues().deathChestOwnerOnly()
                && trackedKeyFor(event.getSource()) != null) {
            event.setCancelled(true);
        }
    }

    /** Keeps death chests out of the blocks an explosion destroys. */
    void onExplosion(List<Block> blocks) {
        if (!records.isEmpty() && plugin.configValues().deathChestExplosionProof()) {
            blocks.removeIf(block -> keyAt(block) != null);
        }
    }

    void onEntityChange(EntityChangeBlockEvent event) {
        if (keyAt(event.getBlock()) == null) {
            return;
        }
        if (plugin.configValues().deathChestExplosionProof()) {
            event.setCancelled(true);
        } else {
            onBlockGone(event.getBlock());
        }
    }

    /**
     * A chest block that was broken, blown up or replaced is no death chest any more - a chest that is
     * placed there later belongs to someone else. The other half of a double chest stays one.
     */
    void onBlockGone(Block block) {
        String key = keyAt(block);
        if (key == null) {
            return;
        }
        ChestRecord record = forget(key);
        if (record.hasSecondary()) {
            if (key.equals(key(block))) {
                record.x = record.x2;
                record.y = record.y2;
                record.z = record.z2;
            }
            record.x2 = Integer.MIN_VALUE;
            records.put(record.key(), record);
            if (record.expireAt > 0) {
                scheduleExpiry(record.key(), Math.max(0, record.expireAt - System.currentTimeMillis()));
            }
        }
        save();
    }

    void onInventoryClose(InventoryCloseEvent event) {
        if (!plugin.configValues().deathChestRemoveWhenEmpty()) {
            return;
        }
        String key = trackedKeyFor(event.getInventory());
        ChestRecord record = key == null ? null : records.get(key);
        // Both halves: up to version 1.0.5 they were two separate chests.
        if (record != null && chestsOf(record).stream().allMatch(chest -> chest.getBlockInventory().isEmpty())) {
            forget(key);
            removeChests(record);
            save();
        }
    }

    /** The death chests of a player, newest first. */
    List<ChestRecord> chestsOf(UUID owner) {
        return records.values().stream()
                .filter(record -> record.ownerId.equals(owner.toString()))
                .sorted(Comparator.comparingLong((ChestRecord record) -> record.createdAt).reversed())
                .toList();
    }

    private void registerChest(Placement placement, Player player, ConfigValues values) {
        ChestRecord record = new ChestRecord();
        Block primary = placement.primary();
        record.world = primary.getWorld().getName();
        record.x = primary.getX();
        record.y = primary.getY();
        record.z = primary.getZ();
        if (placement.secondary() != null) {
            Block secondary = placement.secondary();
            record.x2 = secondary.getX();
            record.y2 = secondary.getY();
            record.z2 = secondary.getZ();
        }
        record.ownerId = player.getUniqueId().toString();
        record.ownerName = player.getName();
        record.createdAt = System.currentTimeMillis();

        String key = record.key();
        long expireMillis = Math.max(1, values.deathChestExpireSeconds()) * 1000L;
        boolean timed = values.deathChestPersistence().equals("timed");
        record.expireAt = timed ? record.createdAt + expireMillis : 0L;

        records.put(key, record);
        if (record.hasSecondary()) {
            secondaryIndex.put(record.secondaryKey(), key);
        }
        save();
        if (timed) {
            scheduleExpiry(key, expireMillis);
        }
    }

    /** Schedules the end of a timed chest and the warning before it, if there is still time for one. */
    private void scheduleExpiry(String key, long delayMillis) {
        if (!records.containsKey(key)) {
            return;
        }
        expiryTasks.put(key, Bukkit.getScheduler().runTaskLater(plugin, () -> expireChest(key), ticks(delayMillis)));
        int warnSeconds = plugin.configValues().deathChestWarnBeforeExpireSeconds();
        long warnDelay = delayMillis - warnSeconds * 1000L;
        if (warnSeconds > 0 && warnDelay > 0) {
            warningTasks.put(key, Bukkit.getScheduler().runTaskLater(plugin, () -> sendExpireWarning(key, warnSeconds), ticks(warnDelay)));
        }
    }

    private static long ticks(long millis) {
        return Math.max(1, millis / 50L);
    }

    private void sendExpireWarning(String key, int warnSeconds) {
        warningTasks.remove(key);
        ChestRecord record = records.get(key);
        Player owner = record == null ? null : Bukkit.getPlayer(UUID.fromString(record.ownerId));
        if (owner != null) {
            owner.sendMessage(plugin.configValues().message("death-chest.expire-warning",
                    "<gray>[</gray><gold>⛃</gold><gray>]</gray> <gray>Your death chest at </gray><yellow>{coordinates}</yellow><gray> will expire in </gray><yellow>{seconds}s</yellow><gray>!</gray>",
                    Map.of("coordinates", record.coordinates(), "seconds", String.valueOf(warnSeconds)), false));
        }
    }

    private void expireChest(String key) {
        ChestRecord record = forget(key);
        if (record == null) {
            return;
        }
        for (Chest chest : chestsOf(record)) {
            Inventory inventory = chest.getBlockInventory();
            // Nobody may still take an item out that also drops.
            List.copyOf(chest.getInventory().getViewers()).forEach(HumanEntity::closeInventory);
            for (ItemStack item : inventory.getContents()) {
                if (item != null && !item.isEmpty()) {
                    chest.getWorld().dropItemNaturally(chest.getLocation().add(0.5, 0.5, 0.5), item);
                }
            }
            inventory.clear();
        }
        removeChests(record);
        save();

        Player owner = Bukkit.getPlayer(UUID.fromString(record.ownerId));
        if (owner != null) {
            owner.sendMessage(plugin.configValues().message("death-chest.expired",
                    "<gray>[</gray><gold>⛃</gold><gray>]</gray> <gray>Your death chest at </gray><yellow>{coordinates}</yellow><gray> expired, its items dropped on the ground.</gray>",
                    Map.of("coordinates", record.coordinates()), false));
        }
    }

    /** Stops tracking a chest; its blocks are not touched. */
    private ChestRecord forget(String key) {
        ChestRecord record = records.remove(key);
        if (record != null && record.hasSecondary()) {
            secondaryIndex.remove(record.secondaryKey());
        }
        cancel(expiryTasks.remove(key));
        cancel(warningTasks.remove(key));
        return record;
    }

    private static void cancel(BukkitTask task) {
        if (task != null) {
            task.cancel();
        }
    }

    /** The one or two chest blocks of a record that still exist. */
    private static List<Chest> chestsOf(ChestRecord record) {
        List<Chest> chests = new ArrayList<>();
        World world = Bukkit.getWorld(record.world);
        if (world != null) {
            if (world.getBlockAt(record.x, record.y, record.z).getState() instanceof Chest chest) {
                chests.add(chest);
            }
            if (record.hasSecondary() && world.getBlockAt(record.x2, record.y2, record.z2).getState() instanceof Chest chest) {
                chests.add(chest);
            }
        }
        return chests;
    }

    private static void removeChests(ChestRecord record) {
        for (Chest chest : chestsOf(record)) {
            boolean inWater = ((org.bukkit.block.data.type.Chest) chest.getBlockData()).isWaterlogged();
            chest.getBlock().setType(inWater ? Material.WATER : Material.AIR);
        }
    }

    private String trackedKeyFor(Inventory inventory) {
        if (records.isEmpty()) {
            return null;
        }
        // Without a snapshot of the chest and its items: hoppers ask several times per second.
        InventoryHolder holder = inventory.getHolder(false);
        if (holder instanceof Chest chest) {
            return keyAt(chest.getBlock());
        }
        if (holder instanceof DoubleChest doubleChest) {
            String left = doubleChest.getLeftSide(false) instanceof Chest chest ? keyAt(chest.getBlock()) : null;
            return left != null || !(doubleChest.getRightSide(false) instanceof Chest right) ? left : keyAt(right.getBlock());
        }
        return null;
    }

    private Placement findPlacement(Location location, boolean needsDouble, int radius, BlockFace preferredFacing) {
        Block origin = location.getBlock();
        List<Block> candidates = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    Block block = origin.getRelative(dx, dy, dz);
                    if (isFree(block)) {
                        candidates.add(block);
                    }
                }
            }
        }
        candidates.sort(Comparator.comparingDouble(block -> block.getLocation().distanceSquared(location)));

        if (needsDouble) {
            for (Block candidate : candidates) {
                for (BlockFace face : HORIZONTAL_FACES) {
                    Block neighbor = candidate.getRelative(face);
                    if (isFree(neighbor)) {
                        return new Placement(candidate, neighbor, doubleChestFacing(face, preferredFacing));
                    }
                }
            }
        }
        return candidates.isEmpty() ? null : new Placement(candidates.getFirst(), null, preferredFacing);
    }

    private static boolean isFree(Block block) {
        World world = block.getWorld();
        return block.getY() >= world.getMinHeight() && block.getY() < world.getMaxHeight()
                && (block.isEmpty() || block.isLiquid())
                && world.getWorldBorder().isInside(block.getLocation());
    }

    /** The two halves of a double chest are beside each other, so it faces across that direction. */
    static BlockFace doubleChestFacing(BlockFace towardsSecondary, BlockFace preferred) {
        boolean sameAxis = preferred == towardsSecondary || preferred == towardsSecondary.getOppositeFace();
        return sameAxis ? clockwise(preferred) : preferred;
    }

    /** Which half the first chest is: the other one of a LEFT half is clockwise from where the chest faces. */
    static org.bukkit.block.data.type.Chest.Type primaryType(BlockFace facing, BlockFace towardsSecondary) {
        return clockwise(facing) == towardsSecondary
                ? org.bukkit.block.data.type.Chest.Type.LEFT : org.bukkit.block.data.type.Chest.Type.RIGHT;
    }

    private static BlockFace clockwise(BlockFace face) {
        return switch (face) {
            case NORTH -> BlockFace.EAST;
            case EAST -> BlockFace.SOUTH;
            case SOUTH -> BlockFace.WEST;
            default -> BlockFace.NORTH;
        };
    }

    private static boolean hasLavaNearby(Location location, int radius) {
        Block center = location.getBlock();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (center.getRelative(dx, dy, dz).getType() == Material.LAVA) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** Places the chest and returns its inventory, or null if the server did not let it be placed. */
    private static Inventory placeChests(Placement placement) {
        Block primary = placement.primary();
        Block secondary = placement.secondary();
        if (secondary == null) {
            placeChestBlock(primary, placement.facing(), org.bukkit.block.data.type.Chest.Type.SINGLE);
        } else {
            BlockFace towardsSecondary = primary.getFace(secondary);
            boolean left = primaryType(placement.facing(), towardsSecondary) == org.bukkit.block.data.type.Chest.Type.LEFT;
            placeChestBlock(primary, placement.facing(), left
                    ? org.bukkit.block.data.type.Chest.Type.LEFT : org.bukkit.block.data.type.Chest.Type.RIGHT);
            placeChestBlock(secondary, placement.facing(), left
                    ? org.bukkit.block.data.type.Chest.Type.RIGHT : org.bukkit.block.data.type.Chest.Type.LEFT);
        }
        return primary.getState() instanceof Chest chest ? chest.getInventory() : null;
    }

    private static void placeChestBlock(Block block, BlockFace facing, org.bukkit.block.data.type.Chest.Type type) {
        boolean inWater = block.getType() == Material.WATER
                && block.getBlockData() instanceof Levelled water && water.getLevel() == 0;
        var data = (org.bukkit.block.data.type.Chest) Material.CHEST.createBlockData();
        data.setFacing(facing);
        data.setType(type);
        data.setWaterlogged(inWater);
        // Without physics: the neighbours of the first half would turn it into a single chest again.
        block.setBlockData(data, false);
    }

    private static BlockFace horizontalFacing(Player player) {
        float yaw = (player.getLocation().getYaw() % 360 + 360) % 360;
        if (yaw >= 45 && yaw < 135) {
            return BlockFace.WEST;
        }
        if (yaw >= 135 && yaw < 225) {
            return BlockFace.NORTH;
        }
        if (yaw >= 225 && yaw < 315) {
            return BlockFace.EAST;
        }
        return BlockFace.SOUTH;
    }

    private static String key(Block block) {
        return key(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
    }

    private static String key(String world, int x, int y, int z) {
        return world + "," + x + "," + y + "," + z;
    }

    private record Placement(Block primary, Block secondary, BlockFace facing) {
    }

    static final class ChestRecord {
        String world;
        int x;
        int y;
        int z;
        int x2 = Integer.MIN_VALUE;
        int y2;
        int z2;
        String ownerId;
        String ownerName;
        long createdAt;
        long expireAt;

        String key() {
            return DeathChestManager.key(world, x, y, z);
        }

        boolean hasSecondary() {
            return x2 != Integer.MIN_VALUE;
        }

        String secondaryKey() {
            return DeathChestManager.key(world, x2, y2, z2);
        }

        String coordinates() {
            return x + " " + y + " " + z;
        }
    }
}
