package de.withfriends;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Stairs;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;

/**
 * Lets players sit on slabs and stairs: they ride an invisible armor stand in the block.
 */
final class SeatManager {
    private final WithFriendsPlugin plugin;
    private final Map<UUID, Seat> seats = new HashMap<>();

    SeatManager(WithFriendsPlugin plugin) {
        this.plugin = plugin;
    }

    static boolean isSeat(BlockData data) {
        return data instanceof Slab || data instanceof Stairs;
    }

    /** Whether the seat is free and has room for a player above it. */
    boolean canSit(Block block) {
        return block.getRelative(BlockFace.UP).isPassable()
                && seats.values().stream().noneMatch(seat -> seat.block().equals(block));
    }

    void sit(Player player, Block block) {
        removeSeat(player.getUniqueId());
        BlockData data = block.getBlockData();
        double surface = surface(data);
        double height = surface - (data instanceof Slab ? 0.35 : 0.45);
        // The player keeps looking where they looked, a new seat would turn them to the south.
        Location location = block.getLocation().add(0.5, height, 0.5);
        location.setYaw(player.getLocation().getYaw());
        ArmorStand stand = block.getWorld().spawn(location, ArmorStand.class, entity -> {
            entity.setVisible(false);
            entity.setMarker(true);
            entity.setGravity(false);
            entity.setInvulnerable(true);
            entity.setPersistent(false);
        });
        stand.addPassenger(player);
        seats.put(player.getUniqueId(), new Seat(stand, block, surface));
    }

    /** How high the seat is above the bottom of its block. */
    static double surface(BlockData data) {
        boolean lower = data instanceof Slab slab
                ? slab.getType() == Slab.Type.BOTTOM
                : data instanceof Stairs stairs && stairs.getHalf() == Bisected.Half.BOTTOM;
        return lower ? 0.5 : 1.0;
    }

    /** Puts a player who stands up on top of the seat; the game leaves them stuck inside of it. */
    void stoodUp(Entity entity, Entity vehicle) {
        Seat seat = seats.get(entity.getUniqueId());
        if (seat == null || !seat.stand().equals(vehicle) || !(entity instanceof Player player)) {
            return;
        }
        seats.remove(player.getUniqueId());
        seat.stand().remove();
        if (!plugin.isEnabled()) {
            return;
        }
        Bukkit.getScheduler().runTask(plugin, () -> {
            Location location = player.getLocation();
            boolean stillThere = player.isOnline() && !player.isDead() && !player.isInsideVehicle()
                    && location.getWorld().equals(seat.block().getWorld())
                    && location.distanceSquared(seat.block().getLocation().add(0.5, 0.5, 0.5)) < 4;
            if (stillThere) {
                Location top = seat.block().getLocation().add(0.5, seat.surface(), 0.5);
                top.setYaw(location.getYaw());
                top.setPitch(location.getPitch());
                player.teleport(top);
            }
        });
    }

    /** Removes seats nobody sits on any more, or whose block is gone. Runs every second. */
    void cleanup() {
        seats.entrySet().removeIf(entry -> {
            Seat seat = entry.getValue();
            Player player = Bukkit.getPlayer(entry.getKey());
            if (player == null || !seat.stand().isValid() || !seat.stand().getPassengers().contains(player)) {
                seat.stand().remove();
                return true;
            }
            return false;
        });
        for (Seat seat : List.copyOf(seats.values())) {
            if (!isSeat(seat.block().getBlockData())) {
                seat.stand().eject();
            }
        }
    }

    void removeSeat(UUID playerId) {
        Seat seat = seats.remove(playerId);
        if (seat != null) {
            seat.stand().remove();
        }
    }

    void removeAll() {
        List<Seat> all = List.copyOf(seats.values());
        seats.clear();
        all.forEach(seat -> seat.stand().remove());
    }

    private record Seat(ArmorStand stand, Block block, double surface) {
    }
}
