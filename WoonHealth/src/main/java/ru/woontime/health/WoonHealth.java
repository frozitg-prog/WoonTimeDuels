package ru.woontime.health;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.ScoreboardManager;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Set;

public final class WoonHealth extends JavaPlugin implements Listener {
    private static final String OBJECTIVE_NAME = "woonhealth_hp";
    private static final Component HEART = Component.text("❤", NamedTextColor.RED);

    /*
     * Показывается суммарный запас: обычное здоровье + absorption.
     * Значение округляется вверх до целого, например 16.2 HP -> 17 ❤.
     *
     * Используется DUMMY, а не Criteria.HEALTH, потому что стандартный
     * критерий здоровья не включает absorption. Мы обновляем значения сами.
     */
    private final Set<Scoreboard> trackedScoreboards =
            Collections.newSetFromMap(new IdentityHashMap<>());

    @Override
    public void onEnable() {
        Bukkit.getPluginManager().registerEvents(this, this);

        // Первичная синхронизация после загрузки плагинов и игроков.
        Bukkit.getScheduler().runTask(this, this::updateAllScoreboards);

        // Периодическая синхронизация также ловит изменения от других плагинов,
        // эффектов и нестандартных способов лечения/изменения absorption.
        Bukkit.getScheduler().runTaskTimer(this, this::updateAllScoreboards, 10L, 10L);

        getLogger().info("WoonHealth включён. Под ником отображается HP + absorption.");
    }

    @Override
    public void onDisable() {
        for (Scoreboard scoreboard : trackedScoreboards) {
            Objective objective = scoreboard.getObjective(OBJECTIVE_NAME);
            if (objective != null) {
                objective.unregister();
            }
        }
        trackedScoreboards.clear();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        updateSoon();
    }

    @EventHandler
    public void onDamage(EntityDamageEvent event) {
        if (event.getEntity() instanceof Player) {
            updateSoon();
        }
    }

    @EventHandler
    public void onRegain(EntityRegainHealthEvent event) {
        if (event.getEntity() instanceof Player) {
            updateSoon();
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent event) {
        updateSoon();
    }

    private void updateSoon() {
        Bukkit.getScheduler().runTask(this, this::updateAllScoreboards);
    }

    private void updateAllScoreboards() {
        if (!isEnabled()) {
            return;
        }

        ScoreboardManager manager = Bukkit.getScoreboardManager();
        if (manager == null) {
            return;
        }

        // Main scoreboard используется как общий, а также подключаем objective
        // к персональным scoreboard других плагинов, чтобы BELOW_NAME был виден.
        trackedScoreboards.add(manager.getMainScoreboard());

        for (Player viewer : Bukkit.getOnlinePlayers()) {
            trackedScoreboards.add(viewer.getScoreboard());
        }

        for (Scoreboard scoreboard : trackedScoreboards) {
            Objective objective = scoreboard.getObjective(OBJECTIVE_NAME);
            if (objective == null) {
                objective = scoreboard.registerNewObjective(
                        OBJECTIVE_NAME,
                        Criteria.DUMMY,
                        HEART
                );
            } else {
                objective.displayName(HEART);
            }
            objective.setDisplaySlot(DisplaySlot.BELOW_NAME);

            // Каждый зрительский scoreboard получает актуальное HP всех игроков.
            for (Player target : Bukkit.getOnlinePlayers()) {
                double totalHealth = Math.max(0.0,
                        target.getHealth() + target.getAbsorptionAmount());
                int displayedHealth = (int) Math.ceil(totalHealth);
                objective.getScore(target.getName()).setScore(displayedHealth);
            }
        }
    }
}
