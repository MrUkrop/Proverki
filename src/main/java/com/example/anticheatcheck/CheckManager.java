package com.example.anticheatcheck;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.BanList;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;

import java.time.Duration;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class CheckManager implements CommandExecutor, Listener {

    private final AntiCheatCheck plugin;
    private final Map<UUID, CheckSession> sessions = new HashMap<>();

    // Координаты точки проверки: -118 68 -198
    private final Location checkLocation;

    // Причина и срок бана при истечении времени проверки
    private static final String BAN_REASON = "Неявка на проверку / отказ от проверки на читы";
    private static final long BAN_DURATION_MILLIS = 30L * 24L * 60L * 60L * 1000L; // 30 дней

    public CheckManager(AntiCheatCheck plugin) {
        this.plugin = plugin;
        World world = Bukkit.getWorlds().get(0); // первый мир сервера
        this.checkLocation = new Location(world, -118.5, 68.0, -198.5);
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
                             @NotNull String label, @NotNull String[] args) {
        // Доступ только для OP
        if (!(sender instanceof Player inspector) || !inspector.isOp()) {
            sender.sendMessage("§cЭта команда доступна только операторам (OP).");
            return true;
        }

        if (args.length < 1) {
            sender.sendMessage("§cИспользование: /" + label + " <игрок>");
            return true;
        }

        Player target = Bukkit.getPlayerExact(args[0]);
        if (target == null) {
            sender.sendMessage("§cИгрок не найден.");
            return true;
        }

        if (label.equalsIgnoreCase("check")) {
            if (target.equals(inspector)) {
                sender.sendMessage("§cНельзя вызвать самого себя.");
                return true;
            }
            startCheck(target, inspector);
            sender.sendMessage("§aИгрок " + target.getName() + " вызван на проверку.");
        } else if (label.equalsIgnoreCase("uncheck")) {
            endCheck(target, true);
            sender.sendMessage("§aИгрок " + target.getName() + " освобождён.");
        } else if (label.equalsIgnoreCase("checkstop")) {
            CheckSession session = sessions.get(target.getUniqueId());
            if (session == null) {
                sender.sendMessage("§cИгрок не находится на проверке.");
                return true;
            }
            // Остановить таймер может только проверяющий или OP
            if (!inspector.getUniqueId().equals(session.inspector.getUniqueId())) {
                sender.sendMessage("§cОстановить таймер может только проверяющий.");
                return true;
            }
            session.stopTimer();
            sender.sendMessage("§aТаймер проверки для " + target.getName() + " остановлен.");
        }
        return true;
    }

    public void startCheck(Player player, Player inspector) {
        UUID uuid = player.getUniqueId();

        if (sessions.containsKey(uuid)) {
            return;
        }

        // Телепортация на точку проверки
        player.teleport(checkLocation);

        // Создаём сессию с привязкой к проверяющему
        CheckSession session = new CheckSession(player, inspector, 300); // 5 минут
        sessions.put(uuid, session);

        // Эффект слепоты максимального уровня
        player.addPotionEffect(new PotionEffect(
                PotionEffectType.BLINDNESS,
                Integer.MAX_VALUE,
                255,
                false,
                false,
                false
        ));

        // Автоматическое сообщение в чат
        player.sendMessage("§c§lВы были вызваны на проверку. Скиньте свой AnyDesk.");
        player.sendMessage("§eВы можете общаться только с проверяющим через /msg "
                + inspector.getName() + " <сообщение>");
        player.sendMessage("§c§lВнимание: если вы не пройдёте проверку за 5 минут — вы будете забанены!");

        // Заголовок на экране
        player.showTitle(Title.title(
                Component.text("ПРОВЕРКА", NamedTextColor.RED),
                Component.text("Скиньте AnyDesk", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofSeconds(1), Duration.ofSeconds(5), Duration.ofSeconds(1))
        ));

        session.startBossBar();
    }

    public void endCheck(Player player, boolean removeEffects) {
        CheckSession session = sessions.remove(player.getUniqueId());
        if (session == null) return;

        session.stopBossBar();

        if (removeEffects) {
            player.removePotionEffect(PotionEffectType.BLINDNESS);
        }
    }

    /**
     * Бан игрока за неявку на проверку.
     */
    private void banForTimeout(Player player) {
        UUID uuid = player.getUniqueId();
        String name = player.getName();

        // Убираем сессию и эффекты
        sessions.remove(uuid);
        player.removePotionEffect(PotionEffectType.BLINDNESS);

        // Выдаём бан через BanList
        Date expires = new Date(System.currentTimeMillis() + BAN_DURATION_MILLIS);
        Bukkit.getBanList(BanList.Type.NAME).addBan(name, BAN_REASON, expires, "AntiCheatCheck");

        // Кикаем игрока с сервера
        player.kick(Component.text("§c§lВы забанены за неявку на проверку!\n§eПричина: " + BAN_REASON));

        // Уведомляем онлайн-OP
        for (Player online : Bukkit.getOnlinePlayers()) {
            if (online.isOp()) {
                online.sendMessage("§c[AntiCheatCheck] §eИгрок §c" + name
                        + " §eбыл автоматически забанен за неявку на проверку.");
            }
        }
        plugin.getLogger().info("Игрок " + name + " автоматически забанен за неявку на проверку.");
    }

    public void cleanupAll() {
        for (UUID uuid : new HashMap<>(sessions).keySet()) {
            Player player = Bukkit.getPlayer(uuid);
            if (player != null) {
                endCheck(player, true);
            }
        }
        sessions.clear();
    }

    // ========== Заморозка и ограничения ==========

    @EventHandler
    public void onPlayerMove(PlayerMoveEvent event) {
        CheckSession session = sessions.get(event.getPlayer().getUniqueId());
        if (session == null) return;

        Location from = event.getFrom();
        Location to = event.getTo();
        if (to == null) return;

        if (from.getBlockX() != to.getBlockX()
                || from.getBlockY() != to.getBlockY()
                || from.getBlockZ() != to.getBlockZ()) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPlayerTeleport(PlayerTeleportEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            if (event.getCause() != PlayerTeleportEvent.TeleportCause.PLUGIN) {
                event.setCancelled(true);
            }
        }
    }

    @EventHandler
    public void onChat(AsyncPlayerChatEvent event) {
        if (sessions.containsKey(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
            event.getPlayer().sendMessage(
                    "§cВы на проверке. Используйте /msg для общения с проверяющим.");
        }
    }

    @EventHandler
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        CheckSession session = sessions.get(player.getUniqueId());
        if (session == null) return;

        String raw = event.getMessage();
        String lower = raw.toLowerCase();

        String[] msgPrefixes = {"/msg ", "/tell ", "/w ",
                "/minecraft:msg ", "/minecraft:tell ", "/minecraft:w "};
        String matchedPrefix = null;
        for (String prefix : msgPrefixes) {
            if (lower.startsWith(prefix)) {
                matchedPrefix = prefix;
                break;
            }
        }

        if (matchedPrefix == null) {
            event.setCancelled(true);
            player.sendMessage("§cВо время проверки разрешено только общение через /msg с проверяющим.");
            return;
        }

        String rest = raw.substring(matchedPrefix.length()).trim();
        if (rest.isEmpty()) {
            event.setCancelled(true);
            player.sendMessage("§cИспользуйте: /msg " + session.inspector.getName() + " <сообщение>");
            return;
        }

        String recipientName = rest.split("\\s+", 2)[0];
        Player recipient = Bukkit.getPlayerExact(recipientName);

        if (recipient == null || !recipient.getUniqueId().equals(session.inspector.getUniqueId())) {
            event.setCancelled(true);
            player.sendMessage("§cВо время проверки вы можете писать только проверяющему: "
                    + session.inspector.getName());
        }
    }

    // ========== Внутренний класс сессии ==========

    private class CheckSession {
        private final Player player;
        private final Player inspector;
        private int secondsLeft;
        private BossBar bossBar;
        private BukkitRunnable task;
        private boolean timerRunning = true;

        CheckSession(Player player, Player inspector, int seconds) {
            this.player = player;
            this.inspector = inspector;
            this.secondsLeft = seconds;
        }

        void startBossBar() {
            this.bossBar = BossBar.bossBar(
                    Component.text("Проверка: осталось " + formatTime(secondsLeft)),
                    1.0f,
                    BossBar.Color.RED,
                    BossBar.Overlay.PROGRESS
            );

            player.showBossBar(bossBar);

            task = new BukkitRunnable() {
                @Override
                public void run() {
                    if (secondsLeft <= 0) {
                        banForTimeout(player);
                        this.cancel();
                        return;
                    }

                    secondsLeft--;

                    float progress = Math.max(0f, (float) secondsLeft / 300f);
                    bossBar.progress(progress);
                    bossBar.name(Component.text("Проверка: осталось " + formatTime(secondsLeft)));

                    if (secondsLeft % 30 == 0 && secondsLeft > 0) {
                        player.sendMessage("§c§lДо конца проверки осталось: " + formatTime(secondsLeft)
                                + " — иначе вы будете забанены!");
                    }
                }
            };
            task.runTaskTimer(plugin, 20L, 20L);
        }

        void stopTimer() {
            if (!timerRunning) return;
            timerRunning = false;

            if (task != null) {
                task.cancel();
                task = null;
            }

            if (bossBar != null) {
                bossBar.progress(1.0f);
                bossBar.name(Component.text("Идёт проверка"));
                bossBar.color(BossBar.Color.BLUE);
            }

            player.sendMessage("§eТаймер проверки остановлен. Проверка продолжается.");
            player.sendMessage("§eВы можете быть освобождены проверяющим.");
        }

        void stopBossBar() {
            if (task != null) {
                task.cancel();
                task = null;
            }
            if (bossBar != null) {
                player.hideBossBar(bossBar);
                bossBar = null;
            }
        }

        private String formatTime(int totalSeconds) {
            int minutes = totalSeconds / 60;
            int seconds = totalSeconds % 60;
            return String.format("%d:%02d", minutes, seconds);
        }
    }
}
