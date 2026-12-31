package com.smp.headsplitter;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class AbilityListener implements Listener {

    private static final long SHIELD_BREAK_CD_MS = 30_000L;
    private static final long VENOM_STRIKE_CD_MS = 25_000L;
    private static final long GRAVITY_PULL_CD_MS = 35_000L;

    private static final Particle.DustOptions DARK_GREEN_DUST =
            new Particle.DustOptions(Color.fromRGB(10, 110, 45), 1.6f);
    private static final Particle.DustOptions BRIGHT_GREEN_DUST =
            new Particle.DustOptions(Color.fromRGB(26, 215, 111), 1.2f);

    private final HeadSplitterPlugin plugin;
    private final Map<UUID, Long> shieldBreakCd = new HashMap<>();
    private final Map<UUID, Long> venomStrikeCd = new HashMap<>();
    private final Map<UUID, Long> gravityPullCd = new HashMap<>();

    public AbilityListener(HeadSplitterPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.NORMAL, ignoreCancelled = true)
    public void onShieldBreak(EntityDamageByEntityEvent event) {
        if (!(event.getDamager() instanceof Player attacker)) return;
        if (!(event.getEntity() instanceof Player victim)) return;
        if (!HeadSplitterItem.isHeadSplitter(plugin, attacker.getInventory().getItemInMainHand())) return;
        if (!victim.isBlocking()) return;

        if (isOnCooldown(attacker, shieldBreakCd, "Shield Breaker")) return;

        victim.setCooldown(Material.SHIELD, 300);
        setCooldown(attacker, shieldBreakCd, SHIELD_BREAK_CD_MS);

        World world = victim.getWorld();
        Location loc = victim.getLocation().add(0, 1.0, 0);
        world.playSound(loc, Sound.ITEM_SHIELD_BREAK, 1.4f, 0.55f);
        world.playSound(loc, Sound.ENTITY_WITHER_BREAK_BLOCK, 0.7f, 0.6f);
        world.spawnParticle(Particle.DUST, loc, 45, 0.5, 0.6, 0.5, DARK_GREEN_DUST);
        world.spawnParticle(Particle.CRIT, loc, 20, 0.4, 0.5, 0.4, 0.15);

        attacker.sendActionBar(Component.text("SHIELD SHATTERED (15s)!", NamedTextColor.GREEN));
        victim.sendActionBar(Component.text("Your shield was disabled for 15s!", NamedTextColor.DARK_GREEN));
    }

    @EventHandler
    public void onInteract(PlayerInteractEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;

        Player player = event.getPlayer();
        if (!HeadSplitterItem.isHeadSplitter(plugin, player.getInventory().getItemInMainHand())) return;

        if (player.isSneaking()) {
            triggerGravitationalPull(player);
        } else {
            triggerVenomStrike(player);
        }
    }

    private void triggerVenomStrike(Player attacker) {
        if (isOnCooldown(attacker, venomStrikeCd, "Venom Strike")) return;

        World world = attacker.getWorld();
        Location eye = attacker.getEyeLocation();
        Vector direction = eye.getDirection();

        RayTraceResult result = world.rayTraceEntities(
                eye, direction, 6.0, 0.65,
                entity -> entity instanceof LivingEntity && !entity.getUniqueId().equals(attacker.getUniqueId())
        );

        if (result == null || !(result.getHitEntity() instanceof LivingEntity target)) {
            attacker.sendActionBar(Component.text("No target in range for Venom Strike.", NamedTextColor.GRAY));
            return;
        }

        setCooldown(attacker, venomStrikeCd, VENOM_STRIKE_CD_MS);

        double newHealth = Math.max(0.0, target.getHealth() - 10.0);
        if (newHealth <= 0.0) {
            target.damage(1000.0, attacker);
        } else {
            target.setHealth(newHealth);
            target.playHurtAnimation(0f);
        }

        target.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 120, 1, false, true, true));

        drawBeam(eye.clone().add(direction.clone().multiply(0.8)), target.getLocation().add(0, 1.0, 0));
        Location hitLoc = target.getLocation().add(0, 1.0, 0);
        world.spawnParticle(Particle.DUST, hitLoc, 50, 0.45, 0.6, 0.45, DARK_GREEN_DUST);
        world.spawnParticle(Particle.DUST, hitLoc, 25, 0.3, 0.4, 0.3, BRIGHT_GREEN_DUST);
        world.playSound(hitLoc, Sound.ENTITY_SPIDER_DEATH, 1.2f, 0.5f);
        world.playSound(hitLoc, Sound.ENTITY_PLAYER_ATTACK_CRIT, 1.0f, 0.65f);

        attacker.sendActionBar(Component.text("VENOM STRIKE landed (-5♥ True Damage)!", NamedTextColor.GREEN));
        if (target instanceof Player victim) {
            victim.sendActionBar(Component.text("Struck by Venom Strike!", NamedTextColor.DARK_GREEN));
        }
    }

    private void triggerGravitationalPull(Player caster) {
        if (isOnCooldown(caster, gravityPullCd, "Gravitational Pull")) return;

        double radius = 10.0;
        Location center = caster.getLocation().add(0, 1.0, 0);
        World world = caster.getWorld();

        int pulledCount = 0;
        for (Entity entity : world.getNearbyEntities(center, radius, radius, radius)) {
            if (!(entity instanceof Player target)) continue;
            if (target.getUniqueId().equals(caster.getUniqueId())) continue;

            Vector pull = center.toVector().subtract(target.getLocation().toVector());
            double distance = pull.length();
            if (distance < 0.5) continue;

            pull.normalize().multiply(Math.min(1.6, distance * 0.25)).setY(0.32);
            target.setVelocity(pull);

            target.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 100, 1, false, true, true));

            drawBeam(target.getLocation().add(0, 1.0, 0), center);
            target.sendActionBar(Component.text("Pulled by HEAD SPLITTER!", NamedTextColor.DARK_GREEN));
            pulledCount++;
        }

        if (pulledCount == 0) {
            caster.sendActionBar(Component.text("No nearby players to pull.", NamedTextColor.GRAY));
            return;
        }

        setCooldown(caster, gravityPullCd, GRAVITY_PULL_CD_MS);
        world.playSound(center, Sound.ENTITY_ENDERMAN_TELEPORT, 1.3f, 0.45f);
        world.playSound(center, Sound.BLOCK_BEACON_DEACTIVATE, 1.0f, 0.6f);
        world.spawnParticle(Particle.DUST, center, 60, 2.2, 0.6, 2.2, DARK_GREEN_DUST);
        caster.sendActionBar(Component.text("GRAVITATIONAL PULL (" + pulledCount + " hit)!", NamedTextColor.GREEN));
    }

    private void drawBeam(Location from, Location to) {
        World world = from.getWorld();
        if (world == null) return;
        Vector step = to.toVector().subtract(from.toVector());
        int points = Math.max(8, (int) (step.length() * 3));
        step.multiply(1.0 / points);

        Location current = from.clone();
        for (int i = 0; i <= points; i++) {
            world.spawnParticle(Particle.DUST, current, 1, 0.05, 0.05, 0.05, BRIGHT_GREEN_DUST);
            current.add(step);
        }
    }

    private boolean isOnCooldown(Player player, Map<UUID, Long> map, String abilityName) {
        long now = System.currentTimeMillis();
        long expires = map.getOrDefault(player.getUniqueId(), 0L);
        if (now < expires) {
            long secondsLeft = (expires - now + 999) / 1000;
            player.sendActionBar(Component.text(abilityName + " on cooldown: " + secondsLeft + "s", NamedTextColor.RED));
            return true;
        }
        return false;
    }

    private void setCooldown(Player player, Map<UUID, Long> map, long durationMs) {
        map.put(player.getUniqueId(), System.currentTimeMillis() + durationMs);
    }
}
