package elite;

import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;

/** KillAura listener adapted from the supplied check. Lifecycle resets are owned by ElitePlugin. */
public final class KillAuraCheck implements Listener {
    private final ElitePlugin plugin;
    public KillAuraCheck(ElitePlugin plugin) { this.plugin = plugin; }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent event) {
        // Exclude sweep damage and indirect damage; one swing may hit multiple entities legitimately.
        if (!(event.getDamager() instanceof Player player)
                || !(event.getEntity() instanceof LivingEntity target)
                || event.getCause() != EntityDamageEvent.DamageCause.ENTITY_ATTACK) return;
        plugin.observeKillAura(player, target.getUniqueId(), System.nanoTime());
    }
}
