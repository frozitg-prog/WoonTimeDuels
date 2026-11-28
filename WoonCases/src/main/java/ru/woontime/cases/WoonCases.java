package ru.woontime.cases;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.util.*;

public final class WoonCases extends JavaPlugin implements Listener, CommandExecutor {
    private final MiniMessage mm = MiniMessage.miniMessage();
    private YamlConfiguration locations;
    private File locationsFile;
    private YamlConfiguration keyData;
    private File keyFile;
    private final Set<UUID> opening = new HashSet<>();
    private NamespacedKey hologramKey, hologramCaseKey, hologramLocationKey;

    @Override public void onEnable() {
        saveDefaultConfig();
        locationsFile = new File(getDataFolder(), "cases.yml");
        locations = YamlConfiguration.loadConfiguration(locationsFile);
        keyFile = new File(getDataFolder(), "keys.yml");
        keyData = YamlConfiguration.loadConfiguration(keyFile);
        hologramKey = new NamespacedKey(this, "case_hologram");
        hologramCaseKey = new NamespacedKey(this, "case_id");
        hologramLocationKey = new NamespacedKey(this, "case_location");
        Objects.requireNonNull(getCommand("wooncases")).setExecutor(this);
        Objects.requireNonNull(getCommand("case")).setExecutor(this);
        Bukkit.getPluginManager().registerEvents(this, this);
        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) new CasesExpansion(this).register();
        refreshHolograms();
    }

    private void saveLocations() {
        try { locations.save(locationsFile); }
        catch (IOException e) { getLogger().severe("Не удалось сохранить cases.yml: " + e.getMessage()); }
    }
    private void saveKeys() {
        try { keyData.save(keyFile); }
        catch (IOException e) { getLogger().severe("Не удалось сохранить keys.yml: " + e.getMessage()); }
    }
    private String locationKey(String world, int x, int y, int z) {
        return world + ";" + x + ";" + y + ";" + z;
    }
    private String entryLocationKey(String entry) {
        String[] v = entry.split(";");
        return v.length == 4 ? entry : "";
    }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equalsIgnoreCase("case")) return handleOpenCommand(s, a);
        if (!s.hasPermission("wooncases.admin")) { s.sendMessage("§cНет прав."); return true; }

        if (a.length == 1 && a[0].equalsIgnoreCase("reload")) {
            reloadConfig();
            locations = YamlConfiguration.loadConfiguration(locationsFile);
            refreshHolograms();
            s.sendMessage("§aWoonCases перезагружен.");
            return true;
        }

        if (a.length >= 2 && a[0].equalsIgnoreCase("key")) {
            if (a[1].equalsIgnoreCase("give") && a.length == 5) {
                Player target = Bukkit.getPlayerExact(a[2]);
                String id = a[3].toLowerCase(Locale.ROOT);
                int amount;
                try { amount = Integer.parseInt(a[4]); }
                catch (NumberFormatException ex) { s.sendMessage("§cКоличество должно быть числом."); return true; }
                if (target == null) { s.sendMessage("§cИгрок должен быть онлайн."); return true; }
                if (!locations.contains(id) && !getConfig().isConfigurationSection("cases." + id)) {
                    s.sendMessage("§cНеизвестный кейс: " + id); return true;
                }
                if (amount < 1 || amount > 100000) { s.sendMessage("§cКоличество должно быть от 1 до 100000."); return true; }
                addKeys(target.getUniqueId(), id, amount);
                target.sendMessage(mm.deserialize("<light_purple>✦ Тебе выдано <white>" + amount + "</white> ключей от кейса <light_purple>" + id + "</light_purple>."));
                s.sendMessage("§aВыдано " + amount + " ключей игроку " + target.getName() + ".");
                return true;
            }
            if (a[1].equalsIgnoreCase("check") && a.length == 4) {
                OfflinePlayer target = Bukkit.getOfflinePlayer(a[2]);
                String id = a[3].toLowerCase(Locale.ROOT);
                s.sendMessage("§dКлючей " + target.getName() + " для " + id + ": §f" + getKeys(target.getUniqueId(), id));
                return true;
            }
        }

        if (!(s instanceof Player p)) { s.sendMessage("Только игрок."); return true; }
        if (a.length >= 3 && a[0].equalsIgnoreCase("setblock")) {
            String id = a[1].toLowerCase(Locale.ROOT);
            Material mat = Material.matchMaterial(a[2]);
            if (mat == null || !mat.isBlock()) { p.sendMessage("§cНеизвестный материал блока."); return true; }
            Location loc = p.getLocation().getBlock().getLocation().subtract(0, 1, 0);
            loc.getBlock().setType(mat);
            String entry = locationKey(loc.getWorld().getName(), loc.getBlockX(), loc.getBlockY(), loc.getBlockZ());
            List<String> entries = locations.getStringList(id);
            if (!entries.contains(entry)) entries.add(entry);
            locations.set(id, entries);
            saveLocations();
            createHologram(id, loc);
            p.sendMessage("§aКейс §f" + id + " §aустановлен: " + mat.name());
            return true;
        }
        if (a.length == 2 && a[0].equalsIgnoreCase("remove")) {
            String id = a[1].toLowerCase(Locale.ROOT);
            if (!locations.contains(id)) { p.sendMessage("§cКейсы не найдены."); return true; }
            List<String> entries = new ArrayList<>(locations.getStringList(id));
            for (String entry : entries) removeHologramAt(id, entry);
            locations.set(id, null);
            saveLocations();
            p.sendMessage("§aКейс " + id + " и все его голограммы удалены.");
            return true;
        }

        s.sendMessage("§e/wooncases setblock <id> <MATERIAL>");
        s.sendMessage("§e/wooncases remove <id>");
        s.sendMessage("§e/wooncases key give <игрок> <id_кейса> <количество>");
        s.sendMessage("§e/wooncases key check <игрок> <id_кейса>");
        s.sendMessage("§e/wooncases reload");
        return true;
    }

    private void addKeys(UUID uuid, String caseId, int amount) {
        String path = uuid + "." + caseId;
        keyData.set(path, Math.max(0, keyData.getInt(path)) + amount);
        saveKeys();
    }
    private boolean takeKey(UUID uuid, String caseId) {
        String path = uuid + "." + caseId;
        int current = keyData.getInt(path, 0);
        if (current <= 0) return false;
        keyData.set(path, current - 1);
        saveKeys();
        return true;
    }
    private int getKeys(UUID uuid, String caseId) {
        return Math.max(0, keyData.getInt(uuid + "." + caseId, 0));
    }

    private boolean handleOpenCommand(CommandSender sender, String[] args) {
        if (!(sender instanceof Player p)) { sender.sendMessage("§cКоманда доступна только игроку."); return true; }
        if (args.length != 2 || !args[0].equalsIgnoreCase("open")) {
            p.sendMessage("§eИспользование: /case open <id>"); return true;
        }
        String id = args[1].toLowerCase(Locale.ROOT);
        Location caseLoc = findNearbyCase(p, id);
        if (caseLoc == null) {
            p.sendMessage(mm.deserialize("<red>Подойди не дальше <gold>3 блоков</gold> к кейсу, чтобы открыть его.</red>"));
            return true;
        }
        beginOpening(p, id, caseLoc.clone().add(.5, 0, .5));
        return true;
    }

    private Location findNearbyCase(Player player, String id) {
        for (String entry : locations.getStringList(id)) {
            String[] v = entry.split(";");
            if (v.length != 4 || !v[0].equals(player.getWorld().getName())) continue;
            try {
                Location loc = new Location(player.getWorld(), Integer.parseInt(v[1]) + .5, Integer.parseInt(v[2]), Integer.parseInt(v[3]) + .5);
                if (player.getLocation().distanceSquared(loc) <= 9.0) return loc;
            } catch (NumberFormatException ignored) {}
        }
        return null;
    }

    @EventHandler(ignoreCancelled = true)
    public void interact(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Block block = e.getClickedBlock();
        String found = findCaseId(block.getLocation());
        if (found == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (opening.contains(p.getUniqueId())) { p.sendMessage("§cТы уже открываешь кейс."); return; }
        if (Bukkit.getPluginManager().getPlugin("DeluxeMenus") == null) {
            p.sendMessage("§cДля открытия меню кейса нужен DeluxeMenus."); return;
        }
        String menu = getConfig().getString("cases." + found + ".menu", found);
        String command = getConfig().getString("open-menu-command", "dm open %menu% %player%")
                .replace("%menu%", menu).replace("%player%", p.getName());
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private String findCaseId(Location loc) {
        for (String id : locations.getKeys(false)) {
            for (String entry : locations.getStringList(id)) {
                String[] v = entry.split(";");
                if (v.length == 4 && v[0].equals(loc.getWorld().getName())) {
                    try {
                        if (Integer.parseInt(v[1]) == loc.getBlockX() && Integer.parseInt(v[2]) == loc.getBlockY()
                                && Integer.parseInt(v[3]) == loc.getBlockZ()) return id;
                    } catch (NumberFormatException ignored) {}
                }
            }
        }
        return null;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCaseBlockBreak(BlockBreakEvent event) {
        Block block = event.getBlock();
        String id = findCaseId(block.getLocation());
        if (id == null) return;
        String entry = locationKey(block.getWorld().getName(), block.getX(), block.getY(), block.getZ());
        List<String> entries = new ArrayList<>(locations.getStringList(id));
        entries.remove(entry);
        if (entries.isEmpty()) locations.set(id, null);
        else locations.set(id, entries);
        saveLocations();
        removeHologramAt(id, entry);
    }

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        // Old holograms whose case was removed while this chunk was unloaded are deleted as soon as it loads.
        for (Entity entity : event.getChunk().getEntities()) {
            if (!entity.getPersistentDataContainer().has(hologramKey, PersistentDataType.BYTE)) continue;
            String id = entity.getPersistentDataContainer().get(hologramCaseKey, PersistentDataType.STRING);
            String key = entity.getPersistentDataContainer().get(hologramLocationKey, PersistentDataType.STRING);
            if (id == null || key == null || !locations.getStringList(id).contains(key)) entity.remove();
        }
    }

    private void refreshHolograms() {
        for (String id : locations.getKeys(false)) {
            for (String entry : locations.getStringList(id)) {
                String[] v = entry.split(";");
                if (v.length != 4) continue;
                World world = Bukkit.getWorld(v[0]);
                if (world == null) continue;
                try {
                    int x = Integer.parseInt(v[1]), y = Integer.parseInt(v[2]), z = Integer.parseInt(v[3]);
                    Location blockLoc = new Location(world, x, y, z);
                    removeHologramAt(id, entry);
                    createHologram(id, blockLoc);
                } catch (NumberFormatException ignored) {}
            }
        }
    }

    private void createHologram(String id, Location blockLoc) {
        World world = blockLoc.getWorld();
        if (world == null) return;
        String title = getConfig().getString("cases." + id + ".title", "<gradient:#ff69b4:#ff2020><bold>Кейс титулов</bold></gradient>");
        String prompt = getConfig().getString("hologram.prompt", "<white>Нажмите, чтобы открыть</white>");
        String keyLine = getConfig().getString("hologram.keys-line", "<gray><italic>Доступно ключей: <white>0</white></italic></gray>");
        Location loc = blockLoc.clone().add(.5, 2.35, .5);
        TextDisplay display = world.spawn(loc, TextDisplay.class);
        display.text(mm.deserialize(title + "\n" + prompt + "\n" + keyLine));
        display.setBillboard(Display.Billboard.CENTER);
        display.setAlignment(TextDisplay.TextAlignment.CENTER);
        display.setSeeThrough(true);
        display.setShadowed(true);
        display.setDefaultBackground(false);
        display.setLineWidth(300);
        display.setPersistent(true);
        display.getPersistentDataContainer().set(hologramKey, PersistentDataType.BYTE, (byte) 1);
        display.getPersistentDataContainer().set(hologramCaseKey, PersistentDataType.STRING, id);
        display.getPersistentDataContainer().set(hologramLocationKey, PersistentDataType.STRING,
                locationKey(world.getName(), blockLoc.getBlockX(), blockLoc.getBlockY(), blockLoc.getBlockZ()));
    }

    private void removeHologramAt(String id, String entry) {
        String[] v = entry.split(";");
        if (v.length != 4) return;
        World world = Bukkit.getWorld(v[0]);
        if (world == null) return;
        try {
            int x = Integer.parseInt(v[1]), z = Integer.parseInt(v[3]);
            int chunkX = x >> 4, chunkZ = z >> 4;
            boolean wasLoaded = world.isChunkLoaded(chunkX, chunkZ);
            Chunk chunk = world.getChunkAt(chunkX, chunkZ);
            if (!wasLoaded) chunk.load();
            for (Entity entity : chunk.getEntities()) {
                if (!entity.getPersistentDataContainer().has(hologramKey, PersistentDataType.BYTE)) continue;
                String entityId = entity.getPersistentDataContainer().get(hologramCaseKey, PersistentDataType.STRING);
                String entityLocation = entity.getPersistentDataContainer().get(hologramLocationKey, PersistentDataType.STRING);
                if (id.equals(entityId) && entry.equals(entityLocation)) entity.remove();
            }
            if (!wasLoaded) world.unloadChunk(chunkX, chunkZ, true);
        } catch (NumberFormatException ignored) {}
    }

    private ItemDisplay spawnDye(Location location, Material material) {
        ItemDisplay display = location.getWorld().spawn(location, ItemDisplay.class);
        display.setItemStack(new ItemStack(material));
        display.setBillboard(Display.Billboard.CENTER);
        display.setPersistent(false);
        display.setInvulnerable(true);
        return display;
    }
    private void playOpeningSound(Location loc, float pitch) {
        try {
            Sound sound = Sound.valueOf(getConfig().getString("opening.sound", "BLOCK_BEACON_POWER_SELECT"));
            loc.getWorld().playSound(loc, sound, 1f, pitch);
        } catch (IllegalArgumentException ignored) {}
    }
    private void sendWinMessage(Player p, String reward) {
        String display = getConfig().getString("reward-display." + reward, reward);
        p.sendMessage(mm.deserialize(
                "<dark_purple>╔══════════════════════════════╗</dark_purple>\n" +
                "<gradient:#ff69b4:#ff2020><bold>       ПОЗДРАВЛЯЕМ!</bold></gradient>\n" +
                "<white>Ты выиграл титул:</white>\n" + display + "\n" +
                "<green>Тебе выдан титул!</green>\n" +
                "<dark_purple>╚══════════════════════════════╝</dark_purple>\n" +
                "<light_purple><bold>             WOONDUELS</bold></light_purple>"));
    }

    private boolean hasTitle(Player player, String reward) {
        Plugin prefixes = Bukkit.getPluginManager().getPlugin("WoonPrefixes");
        if (prefixes == null) return false;
        try {
            Object result = prefixes.getClass()
                    .getMethod("owns", UUID.class, String.class)
                    .invoke(prefixes, player.getUniqueId(), reward);
            return result instanceof Boolean value && value;
        } catch (ReflectiveOperationException ex) {
            getLogger().warning("Не удалось проверить владение титулом " + reward + ": " + ex.getMessage());
            return false;
        }
    }

    private void beginOpening(Player p, String id, Location loc) {
        if (!opening.add(p.getUniqueId())) return;
        if (getKeys(p.getUniqueId(), id) < 1) {
            opening.remove(p.getUniqueId());
            p.sendMessage(mm.deserialize("<red>У тебя нет ключа от этого кейса!</red>"));
            return;
        }
        List<String> rewards = getConfig().getStringList("cases." + id + ".rewards");
        List<String> available = rewards.stream().filter(r -> !hasTitle(p, r)).toList();
        if (available.isEmpty()) {
            opening.remove(p.getUniqueId());
            p.sendMessage(mm.deserialize("<yellow>У тебя уже есть все титулы из этого кейса.</yellow>"));
            return;
        }
        if (!takeKey(p.getUniqueId(), id)) {
            opening.remove(p.getUniqueId());
            p.sendMessage(mm.deserialize("<red>Не удалось списать ключ. Попробуй ещё раз.</red>"));
            return;
        }
        String reward = available.get(new Random().nextInt(available.size()));
        int duration = Math.max(20, getConfig().getInt("opening.duration-ticks", 60));
        Particle particle;
        try { particle = Particle.valueOf(getConfig().getString("opening.particle", "TOTEM_OF_UNDYING")); }
        catch (IllegalArgumentException ex) { particle = Particle.HAPPY_VILLAGER; }
        final Particle effectParticle = particle;
        final List<ItemDisplay> dyeDisplays = new ArrayList<>();
        final Material[] dyeMaterials = {Material.RED_DYE, Material.BLUE_DYE, Material.PURPLE_DYE};
        new BukkitRunnable() {
            int tick = 0;
            public void run() {
                if (!p.isOnline()) {
                    dyeDisplays.forEach(ItemDisplay::remove); opening.remove(p.getUniqueId()); cancel(); return;
                }
                for (int i = 0; i < dyeMaterials.length; i++) {
                    if (tick == i * 8) {
                        dyeDisplays.add(spawnDye(loc.clone().add(0, .75 + i * .48, 0), dyeMaterials[i]));
                        playOpeningSound(loc, .85f + i * .18f);
                    }
                }
                for (int i = 0; i < dyeDisplays.size(); i++) {
                    ItemDisplay display = dyeDisplays.get(i);
                    if (display.isValid()) display.teleport(loc.clone().add(0, .75 + i * .48 + Math.sin(tick * .18 + i) * .06, 0));
                }
                Location at = loc.clone().add(0, 1.1 + Math.sin(tick * .25) * .35, 0);
                loc.getWorld().spawnParticle(effectParticle, at, 18, .35, .35, .35, .02);
                if (tick % 10 == 0) playOpeningSound(loc, 1.1f + tick / (float) duration);
                if (tick >= duration) {
                    loc.getWorld().spawnParticle(Particle.FIREWORK, loc.clone().add(0, 1, 0), 45, .5, .5, .5, .08);
                    try { loc.getWorld().playSound(loc, Sound.valueOf(getConfig().getString("opening.finish-sound", "UI_TOAST_CHALLENGE_COMPLETE")), 1f, 1f); }
                    catch (IllegalArgumentException ignored) {}
                    Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "prefixes give " + p.getName() + " " + reward);
                    sendWinMessage(p, reward);
                    dyeDisplays.forEach(ItemDisplay::remove);
                    opening.remove(p.getUniqueId());
                    cancel();
                }
                tick++;
            }
        }.runTaskTimer(this, 0L, 2L);
    }

    private final class CasesExpansion extends PlaceholderExpansion {
        private final WoonCases plugin;
        CasesExpansion(WoonCases plugin) { this.plugin = plugin; }
        @Override public String getIdentifier() { return "wooncases"; }
        @Override public String getAuthor() { return "frozitg-prog"; }
        @Override public String getVersion() { return plugin.getDescription().getVersion(); }
        @Override public boolean persist() { return true; }
        @Override public String onPlaceholderRequest(Player player, String params) {
            if (player == null) return "";
            if (params.startsWith("keys_")) return String.valueOf(getKeys(player.getUniqueId(), params.substring(5)));
            if (params.startsWith("has_")) {
                String[] bits = params.substring(4).split("_", 2);
                return bits.length == 2 && hasTitle(player, bits[1]) ? "§aЕсть" : "§cНет";
            }
            return "";
        }
    }
}
