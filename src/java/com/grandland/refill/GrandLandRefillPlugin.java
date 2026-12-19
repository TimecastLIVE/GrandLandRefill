package com.grandland.refill;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerCommandSendEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemBreakEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class GrandLandRefillPlugin extends JavaPlugin implements Listener, CommandExecutor, TabCompleter {

    private boolean requirePermission = true;
    private boolean defaultEnabled = true;
    private boolean refillMainHand = true;
    private boolean refillOffHand = true;
    private boolean refillBrokenTools = true;
    private boolean pullFromHotbar = false;
    private boolean playSound = true;
    private float soundVolume = 0.25f;
    private float soundPitch = 1.4f;
    private final Set<String> blacklist = new HashSet<>();

    // Stores players whose setting differs from defaultEnabled (or explicit overrides)
    private final Set<UUID> toggledOff = ConcurrentHashMap.newKeySet();
    private final Set<UUID> toggledOn = ConcurrentHashMap.newKeySet();
    private final Set<UUID> scheduled = ConcurrentHashMap.newKeySet();

    private File playersFile;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        loadSettings();
        playersFile = new File(getDataFolder(), "players.yml");
        loadPlayerPrefs();

        if (getCommand("autorefill") != null) {
            getCommand("autorefill").setExecutor(this);
            getCommand("autorefill").setTabCompleter(this);
        }
        Bukkit.getPluginManager().registerEvents(this, this);
        getLogger().info("GrandLandRefill enabled (default=" + (defaultEnabled ? "ON" : "OFF")
                + ", tools=" + refillBrokenTools + ", blacklist=" + blacklist.size() + ").");
    }

    @Override
    public void onDisable() {
        savePlayerPrefs();
    }

    private void loadSettings() {
        reloadConfig();
        requirePermission = getConfig().getBoolean("require-permission", true);
        defaultEnabled = getConfig().getBoolean("default-enabled", true);
        refillMainHand = getConfig().getBoolean("refill-main-hand", true);
        refillOffHand = getConfig().getBoolean("refill-off-hand", true);
        refillBrokenTools = getConfig().getBoolean("refill-broken-tools", true);
        pullFromHotbar = getConfig().getBoolean("pull-from-hotbar", false);
        playSound = getConfig().getBoolean("play-sound", true);
        soundVolume = (float) getConfig().getDouble("sound-volume", 0.25);
        soundPitch = (float) getConfig().getDouble("sound-pitch", 1.4);

        blacklist.clear();
        for (String name : getConfig().getStringList("blacklist")) {
            if (name == null || name.isBlank()) continue;
            blacklist.add(name.trim().toUpperCase(Locale.ROOT));
        }
    }

    private void loadPlayerPrefs() {
        toggledOff.clear();
        toggledOn.clear();
        if (!playersFile.exists()) return;
        YamlConfiguration cfg = YamlConfiguration.loadConfiguration(playersFile);
        for (String s : cfg.getStringList("disabled")) {
            try { toggledOff.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) {}
        }
        for (String s : cfg.getStringList("enabled")) {
            try { toggledOn.add(UUID.fromString(s)); } catch (IllegalArgumentException ignored) {}
        }
    }

    private void savePlayerPrefs() {
        if (playersFile == null) return;
        YamlConfiguration cfg = new YamlConfiguration();
        List<String> off = new ArrayList<>();
        for (UUID u : toggledOff) off.add(u.toString());
        List<String> on = new ArrayList<>();
        for (UUID u : toggledOn) on.add(u.toString());
        cfg.set("disabled", off);
        cfg.set("enabled", on);
        try {
            if (!getDataFolder().exists()) getDataFolder().mkdirs();
            cfg.save(playersFile);
        } catch (IOException e) {
            getLogger().warning("Could not save players.yml: " + e.getMessage());
        }
    }

    private boolean isEnabledFor(Player player) {
        if (requirePermission && !player.hasPermission("grandlandrefill.use") && !player.isOp()) {
            return false;
        }
        UUID uuid = player.getUniqueId();
        if (toggledOff.contains(uuid)) return false;
        if (toggledOn.contains(uuid)) return true;
        return defaultEnabled;
    }

    private boolean isEligible(Player player, EquipmentSlot hand) {
        if (player == null || !player.isOnline() || player.isDead()) return false;
        GameMode gm = player.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) return false;
        if (hand == EquipmentSlot.HAND && !refillMainHand) return false;
        if (hand == EquipmentSlot.OFF_HAND && !refillOffHand) return false;
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) return false;
        return isEnabledFor(player);
    }

    private void scheduleRefill(Player player, EquipmentSlot hand, ItemStack template, boolean matchByMaterialOnly) {
        if (template == null || template.getType().isAir()) return;
        if (blacklist.contains(template.getType().name())) return;
        if (!isEligible(player, hand)) return;

        UUID uuid = player.getUniqueId();
        if (!scheduled.add(uuid)) return;

        ItemStack snap = template.clone();
        snap.setAmount(1);
        int heldSlot = player.getInventory().getHeldItemSlot();

        Bukkit.getScheduler().runTaskLater(this, () -> {
            scheduled.remove(uuid);
            if (!isEligible(player, hand)) return;
            if (player.getOpenInventory().getTopInventory().getType() != InventoryType.CRAFTING) return;

            PlayerInventory inv = player.getInventory();
            ItemStack current = (hand == EquipmentSlot.HAND) ? inv.getItem(heldSlot) : inv.getItemInOffHand();
            if (current != null && !current.getType().isAir()) {
                return;
            }

            int bestSlot = findReplacementSlot(inv, heldSlot, snap, matchByMaterialOnly);
            if (bestSlot < 0) return;

            ItemStack replacement = inv.getItem(bestSlot);
            if (replacement == null || replacement.getType().isAir()) return;

            inv.setItem(bestSlot, null);
            if (hand == EquipmentSlot.HAND) {
                inv.setItem(heldSlot, replacement);
            } else {
                inv.setItemInOffHand(replacement);
            }

            if (playSound) {
                player.playSound(player.getLocation(), Sound.ENTITY_ITEM_PICKUP, soundVolume, soundPitch);
            }
        }, 1L);
    }

    private int findReplacementSlot(PlayerInventory inv, int heldSlot, ItemStack template, boolean matchByMaterialOnly) {
        int start = pullFromHotbar ? 0 : 9;
        int bestSlot = -1;
        int bestAmount = -1;

        for (int slot = start; slot <= 35; slot++) {
            if (slot == heldSlot) continue;
            ItemStack candidate = inv.getItem(slot);
            if (candidate == null || candidate.getType().isAir()) continue;

            boolean matches = matchByMaterialOnly
                    ? candidate.getType() == template.getType()
                    : candidate.isSimilar(template);

            if (matches && candidate.getAmount() > bestAmount) {
                bestAmount = candidate.getAmount();
                bestSlot = slot;
            }
        }
        return bestSlot;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        ItemStack inHand = event.getItemInHand();
        if (inHand.getAmount() == 1) {
            scheduleRefill(event.getPlayer(), event.getHand(), inHand, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onItemConsume(PlayerItemConsumeEvent event) {
        ItemStack item = event.getItem();
        if (item.getAmount() == 1) {
            scheduleRefill(event.getPlayer(), event.getHand(), item, false);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInteract(PlayerInteractEvent event) {
        Action action = event.getAction();
        if (action != Action.RIGHT_CLICK_AIR && action != Action.RIGHT_CLICK_BLOCK) return;
        EquipmentSlot hand = event.getHand();
        if (hand != EquipmentSlot.HAND && hand != EquipmentSlot.OFF_HAND) return;
        ItemStack item = event.getItem();
        if (item == null || item.getType().isAir() || item.getAmount() != 1) return;
        if (item.getMaxStackSize() <= 1 && !isConsumableSingle(item.getType())) return;
        scheduleRefill(event.getPlayer(), hand, item, false);
    }

    private boolean isConsumableSingle(Material mat) {
        return mat == Material.SPLASH_POTION
                || mat == Material.LINGERING_POTION
                || mat == Material.EXPERIENCE_BOTTLE;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onItemBreak(PlayerItemBreakEvent event) {
        if (!refillBrokenTools) return;
        Player player = event.getPlayer();
        ItemStack broken = event.getBrokenItem();
        PlayerInventory inv = player.getInventory();
        EquipmentSlot hand = null;
        if (broken.equals(inv.getItemInMainHand())) {
            hand = EquipmentSlot.HAND;
        } else if (broken.equals(inv.getItemInOffHand())) {
            hand = EquipmentSlot.OFF_HAND;
        }
        if (hand != null) {
            scheduleRefill(player, hand, broken, true);
        }
    }

    @EventHandler
    public void onCommandSend(PlayerCommandSendEvent event) {
        event.getCommands().removeIf(cmd -> cmd.toLowerCase(Locale.ROOT).startsWith("grandlandrefill:"));
        if (requirePermission) {
            Player p = event.getPlayer();
            if (!p.hasPermission("grandlandrefill.use") && !p.hasPermission("grandlandrefill.admin") && !p.isOp()) {
                event.getCommands().remove("autorefill");
            }
        }
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.hasPermission("grandlandrefill.admin") && !sender.isOp()) {
                sender.sendMessage(ChatColor.RED + "You do not have permission to reload GrandLandRefill.");
                return true;
            }
            loadSettings();
            sender.sendMessage(ChatColor.GREEN + "GrandLandRefill configuration reloaded.");
            return true;
        }

        if (!(sender instanceof Player player)) {
            sender.sendMessage(ChatColor.RED + "Usage: /autorefill reload");
            return true;
        }

        if (requirePermission && !player.hasPermission("grandlandrefill.use") && !player.isOp()) {
            player.sendMessage(ChatColor.RED + "You do not have permission to use /autorefill.");
            return true;
        }

        UUID uuid = player.getUniqueId();
        boolean current = isEnabledFor(player);
        String sub = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "toggle";

        if (sub.equals("status")) {
            player.sendMessage(ChatColor.GOLD + "[Refill] " + ChatColor.GRAY + "Auto hand-stack refill is currently "
                    + (current ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF") + ChatColor.GRAY + ".");
            return true;
        }

        boolean next;
        if (sub.equals("on")) {
            next = true;
        } else if (sub.equals("off")) {
            next = false;
        } else {
            next = !current;
        }

        if (next) {
            toggledOff.remove(uuid);
            toggledOn.add(uuid);
        } else {
            toggledOn.remove(uuid);
            toggledOff.add(uuid);
        }
        savePlayerPrefs();

        player.sendMessage(ChatColor.GOLD + "[Refill] " + ChatColor.GRAY + "Auto hand-stack refill turned "
                + (next ? ChatColor.GREEN + "ON" : ChatColor.RED + "OFF") + ChatColor.GRAY + ".");
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            List<String> opts = new ArrayList<>(List.of("on", "off", "status"));
            if (sender.hasPermission("grandlandrefill.admin") || sender.isOp()) {
                opts.add("reload");
            }
            String p = args[0].toLowerCase(Locale.ROOT);
            opts.removeIf(o -> !o.startsWith(p));
            return opts;
        }
        return List.of();
    }
}
