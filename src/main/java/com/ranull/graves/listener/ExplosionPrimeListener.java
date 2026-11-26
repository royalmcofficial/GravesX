package com.ranull.graves.listener;

import com.ranull.graves.Graves;
import com.ranull.graves.type.Grave;
import dev.cwhead.GravesX.event.GravePreExplodeEvent;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ExplosionPrimeEvent;

import java.util.List;
import java.util.Objects;

/**
 * Listens for ExplosionPrimeEvent to notify when an explosion will affect graves.
 * Fires a GravePreExplodeEvent once for each grave that will be inside the blast radius.
 *
 * <p>Listeners of GravePreExplodeEvent can:</p>
 * <ul>
 *     <li>Cancel the event to cancel the explosion entirely.</li>
 *     <li>Modify the explosion radius.</li>
 *     <li>Modify the explosion location/world.</li>
 * </ul>
 *
 * <p>Any changes to radius/location/world are propagated back to the original
 * ExplosionPrimeEvent and the source entity.</p>
 * <p>Location redirects are synchronous and require a non-Folia tick thread
 * and an already loaded destination chunk. Unsupported or failed redirects
 * cancel the original explosion.</p>
 */
public class ExplosionPrimeListener implements Listener {

    private final Graves plugin;

    /**
     * Constructs a new ExplosionPrimeListener with the specified Graves plugin.
     *
     * @param plugin The Graves plugin instance.
     */
    public ExplosionPrimeListener(Graves plugin) {
        this.plugin = plugin;
    }

    /**
     * Handles ExplosionPrimeEvent to notify when an explosion will affect graves.
     *
     * @param event The ExplosionPrimeEvent to handle.
     */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplosionPrime(ExplosionPrimeEvent event) {
        Entity sourceEntity = event.getEntity();

        Location explosionLocation = sourceEntity.getLocation().clone();

        Iterable<Grave> allGraves = plugin.getCacheManager().graves();

        float blastRadius = event.getRadius();
        float blastRadiusSquared = blastRadius * blastRadius;

        boolean cancelExplosion = false;

        for (Grave grave : allGraves) {
            Location graveLocation = grave.getLocationDeath();
            if (graveLocation == null) {
                continue;
            }

            if (!Objects.equals(graveLocation.getWorld(), explosionLocation.getWorld())) {
                continue;
            }

            if (explosionLocation.distanceSquared(graveLocation) <= blastRadiusSquared) {
                GravePreExplodeEvent preEvent = new GravePreExplodeEvent(grave, explosionLocation, sourceEntity, blastRadius);

                plugin.getServer().getPluginManager().callEvent(preEvent);

                if (preEvent.isCancelled()) {
                    cancelExplosion = true;
                    break;
                }

                float newRadius = preEvent.getRadius();
                if (newRadius != blastRadius) {
                    blastRadius = newRadius;
                    blastRadiusSquared = newRadius * newRadius;
                    event.setRadius(newRadius);
                }

                Location newExplosionLocation = preEvent.getExplosionLocation();
                if (newExplosionLocation == null || !newExplosionLocation.equals(explosionLocation)) {
                    if (!redirectImmediately(sourceEntity, newExplosionLocation)) {
                        event.setCancelled(true);
                        return;
                    }

                    explosionLocation = newExplosionLocation.clone();
                }
            }
        }

        if (cancelExplosion) {
            event.setCancelled(true);
        }
    }

    /**
     * Redirects an explosion source only when it can be moved safely inside this event.
     * Folia, off-tick-thread, unloaded-chunk, and failed teleports fail closed.
     */
    private boolean redirectImmediately(Entity sourceEntity, Location target) {
        String reason;
        try {
            if (target == null || target.getWorld() == null
                    || !Double.isFinite(target.getX())
                    || !Double.isFinite(target.getY())
                    || !Double.isFinite(target.getZ())
                    || !Float.isFinite(target.getYaw())
                    || !Float.isFinite(target.getPitch())) {
                reason = "invalid destination";
            } else if (plugin.getVersionManager().isFolia()) {
                reason = "unsupported Folia destination";
            } else if (!plugin.getSchedulerManager().isTickThread()) {
                reason = "not on the server tick thread";
            } else if (!target.getWorld().isChunkLoaded(target.getBlockX() >> 4, target.getBlockZ() >> 4)) {
                reason = "destination chunk is not loaded";
            } else {
                boolean teleported = sourceEntity.teleport(target);
                Location actual = sourceEntity.getLocation();
                if (teleported && actual != null
                        && target.getWorld().equals(actual.getWorld())
                        && actual.distanceSquared(target) <= 0.01D) {
                    return true;
                }
                reason = "synchronous teleport did not reach destination";
            }
        } catch (RuntimeException | LinkageError exception) {
            reason = "redirect failed due to runtime/API error";
        }

        // Keep the debug detail bounded and avoid logging an exception trace for each priming event.
        plugin.debugMessage("Cancelled explosion after redirect failure: " + reason, 1);
        return false;
    }
}
