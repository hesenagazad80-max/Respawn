package me.genpvp.spawnfener;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class SpawnFener extends JavaPlugin implements Listener, CommandExecutor {

    private NamespacedKey itemKey;
    private File dataFile;
    private final Map<UUID, Location> lanterns = new HashMap<>();
    private final Map<UUID, BukkitTask> pending = new HashMap<>();

    /** Menüyü tanımak için kullanılan holder */
    public static class Menu implements InventoryHolder {
        private Inventory inv;

        @Override
        public Inventory getInventory() {
            return inv;
        }
    }

    // ------------------------------------------------------------------
    // Açılış / kapanış
    // ------------------------------------------------------------------

    @Override
    public void onEnable() {
        saveDefaultConfig();
        itemKey = new NamespacedKey(this, "spawn_fener");
        loadData();
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("respawn").setExecutor(this);
        getCommand("fener").setExecutor(this);
    }

    @Override
    public void onDisable() {
        for (BukkitTask t : pending.values()) {
            t.cancel();
        }
        pending.clear();
    }

    // ------------------------------------------------------------------
    // Yardımcılar
    // ------------------------------------------------------------------

    private String color(String s) {
        return ChatColor.translateAlternateColorCodes('&', s);
    }

    private String msg(String key) {
        return color(getConfig().getString("messages." + key, key));
    }

    /** Özel feneri oluşturur. Shop eklentileri / başka pluginler de bunu kullanabilir. */
    public ItemStack createFener(int amount) {
        ItemStack item = new ItemStack(Material.LANTERN, amount);
        ItemMeta meta = item.getItemMeta();
        meta.setDisplayName(color(getConfig().getString("item.name", "&6Spawn Feneri")));
        List<String> lore = new ArrayList<>();
        for (String l : getConfig().getStringList("item.lore")) {
            lore.add(color(l));
        }
        meta.setLore(lore);
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    private boolean isFener(ItemStack item) {
        if (item == null || item.getType() != Material.LANTERN || !item.hasItemMeta()) {
            return false;
        }
        return item.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    private ItemStack named(Material m, String name) {
        ItemStack i = new ItemStack(m);
        ItemMeta meta = i.getItemMeta();
        meta.setDisplayName(name);
        i.setItemMeta(meta);
        return i;
    }

    /** Fenerin üstünde en az 1 blok boşluk var mı? */
    private boolean hasSpace(Block lantern) {
        Block up = lantern.getRelative(BlockFace.UP);
        return up.isPassable() && up.getType() != Material.LAVA;
    }

    private boolean sameBlock(Location a, Location b) {
        return a.getWorld() != null && a.getWorld().equals(b.getWorld())
                && a.getBlockX() == b.getBlockX()
                && a.getBlockY() == b.getBlockY()
                && a.getBlockZ() == b.getBlockZ();
    }

    private UUID ownerAt(Location l) {
        for (Map.Entry<UUID, Location> en : lanterns.entrySet()) {
            if (sameBlock(en.getValue(), l)) {
                return en.getKey();
            }
        }
        return null;
    }

    /** Oyuncunun konulmuş ve hala duran feneri varsa konumunu verir, yoksa null. */
    private Location validLantern(UUID id) {
        Location l = lanterns.get(id);
        if (l == null) {
            return null;
        }
        if (l.getWorld() == null || l.getBlock().getType() != Material.LANTERN) {
            lanterns.remove(id);
            saveData();
            return null;
        }
        return l;
    }

    // ------------------------------------------------------------------
    // Veri kaydetme / yükleme
    // ------------------------------------------------------------------

    private void loadData() {
        dataFile = new File(getDataFolder(), "data.yml");
        YamlConfiguration data = YamlConfiguration.loadConfiguration(dataFile);
        if (data.getConfigurationSection("lanterns") == null) {
            return;
        }
        for (String k : data.getConfigurationSection("lanterns").getKeys(false)) {
            World w = Bukkit.getWorld(data.getString("lanterns." + k + ".world", ""));
            if (w == null) {
                continue;
            }
            int x = data.getInt("lanterns." + k + ".x");
            int y = data.getInt("lanterns." + k + ".y");
            int z = data.getInt("lanterns." + k + ".z");
            lanterns.put(UUID.fromString(k), new Location(w, x, y, z));
        }
    }

    private void saveData() {
        YamlConfiguration data = new YamlConfiguration();
        for (Map.Entry<UUID, Location> en : lanterns.entrySet()) {
            Location l = en.getValue();
            String p = "lanterns." + en.getKey();
            data.set(p + ".world", l.getWorld().getName());
            data.set(p + ".x", l.getBlockX());
            data.set(p + ".y", l.getBlockY());
            data.set(p + ".z", l.getBlockZ());
        }
        try {
            data.save(dataFile);
        } catch (IOException ex) {
            getLogger().warning("data.yml kaydedilemedi: " + ex.getMessage());
        }
    }

    // ------------------------------------------------------------------
    // Komutlar
    // ------------------------------------------------------------------

    @Override
    public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (c.getName().equalsIgnoreCase("fener")) {
            if (!s.hasPermission("spawnfener.admin")) {
                s.sendMessage(msg("no-permission"));
                return true;
            }
            if (a.length >= 2 && a[0].equalsIgnoreCase("ver")) {
                final Player t = Bukkit.getPlayerExact(a[1]);
                if (t == null) {
                    s.sendMessage(msg("player-not-found"));
                    return true;
                }
                int amount = 1;
                if (a.length >= 3) {
                    try {
                        amount = Math.max(1, Math.min(64, Integer.parseInt(a[2])));
                    } catch (NumberFormatException ex) {
                        amount = 1;
                    }
                }
                Map<Integer, ItemStack> left = t.getInventory().addItem(createFener(amount));
                for (ItemStack i : left.values()) {
                    t.getWorld().dropItemNaturally(t.getLocation(), i);
                }
                s.sendMessage(msg("given").replace("%player%", t.getName()).replace("%amount%", String.valueOf(amount)));
            } else {
                s.sendMessage(color("&e/fener ver <oyuncu> [adet]"));
            }
            return true;
        }

        // /respawn ve /beacon
        if (!(s instanceof Player)) {
            s.sendMessage(msg("player-only"));
            return true;
        }
        openMenu((Player) s);
        return true;
    }

    // ------------------------------------------------------------------
    // Menü
    // ------------------------------------------------------------------

    private void openMenu(Player p) {
        Menu holder = new Menu();
        Inventory inv = Bukkit.createInventory(holder, 9, color(getConfig().getString("menu.title", "&cRespawn Menüsü")));
        holder.inv = inv;

        ItemStack filler = named(Material.GRAY_STAINED_GLASS_PANE, " ");
        for (int i = 0; i < 9; i++) {
            inv.setItem(i, filler);
        }

        inv.setItem(3, named(Material.RED_BED, color(getConfig().getString("menu.bed-name", "&c&lSpawn'a Işınlan"))));

        if (validLantern(p.getUniqueId()) != null) {
            inv.setItem(5, named(Material.LANTERN, color(getConfig().getString("menu.lantern-name", "&6&lFenerine Işınlan"))));
        }

        p.openInventory(inv);
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu)) {
            return;
        }
        e.setCancelled(true);
        if (e.getClickedInventory() != e.getInventory()) {
            return;
        }
        if (!(e.getWhoClicked() instanceof Player)) {
            return;
        }
        final Player p = (Player) e.getWhoClicked();
        final int slot = e.getSlot();
        ItemStack clicked = e.getCurrentItem();
        Material type = clicked == null ? Material.AIR : clicked.getType();

        if (slot == 3 && type == Material.RED_BED) {
            Bukkit.getScheduler().runTask(this, () -> {
                p.closeInventory();
                startBed(p);
            });
        } else if (slot == 5 && type == Material.LANTERN) {
            Bukkit.getScheduler().runTask(this, () -> {
                p.closeInventory();
                startLantern(p);
            });
        }
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Menu) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------------
    // Işınlanma
    // ------------------------------------------------------------------

    private void startBed(Player p) {
        final String cmd = getConfig().getString("bed.command", "spawn");
        countdown(p, getConfig().getInt("bed.delay", 0), () -> p.performCommand(cmd));
    }

    private void startLantern(Player p) {
        if (validLantern(p.getUniqueId()) == null) {
            p.sendMessage(msg("no-lantern"));
            return;
        }
        countdown(p, getConfig().getInt("lantern.delay", 5), () -> teleportToLantern(p));
    }

    private void teleportToLantern(Player p) {
        Location l = validLantern(p.getUniqueId());
        if (l == null) {
            p.sendMessage(msg("no-lantern"));
            return;
        }
        if (!hasSpace(l.getBlock())) {
            p.sendMessage(msg("no-space-teleport"));
            return;
        }
        // Fenerin hemen üstündeki bloğa ışınla. 1 blokluk boşluksa Minecraft
        // oyuncuyu otomatik olarak yatık (sürünme) pozuna sokar, sıkışmaz.
        Location target = l.clone().add(0.5, 1.0, 0.5);
        target.setYaw(p.getLocation().getYaw());
        target.setPitch(p.getLocation().getPitch());
        p.teleport(target);
        p.sendMessage(msg("teleported"));
    }

    private void countdown(final Player p, final int seconds, final Runnable done) {
        final UUID id = p.getUniqueId();
        if (pending.containsKey(id)) {
            p.sendMessage(msg("already-teleporting"));
            return;
        }
        if (seconds <= 0) {
            done.run();
            return;
        }
        BukkitTask task = new BukkitRunnable() {
            int left = seconds;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead()) {
                    pending.remove(id);
                    cancel();
                    return;
                }
                if (left <= 0) {
                    pending.remove(id);
                    cancel();
                    done.run();
                    return;
                }
                p.sendTitle(
                        color(getConfig().getString("countdown.title", "&6Respawn'a ışınlanıyorsun")),
                        color("&e" + left),
                        0, 25, 0);
                left--;
            }
        }.runTaskTimer(this, 0L, 20L);
        pending.put(id, task);
    }

    private void cancelPending(Player p) {
        BukkitTask t = pending.remove(p.getUniqueId());
        if (t == null) {
            return;
        }
        t.cancel();
        p.sendTitle(msg("cancelled"), "", 0, 30, 10);
        p.sendMessage(msg("cancelled"));
    }

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (!pending.containsKey(e.getPlayer().getUniqueId())) {
            return;
        }
        Location a = e.getFrom();
        Location b = e.getTo();
        if (b == null) {
            return;
        }
        if (a.getX() != b.getX() || a.getY() != b.getY() || a.getZ() != b.getZ()) {
            cancelPending(e.getPlayer());
        }
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player && getConfig().getBoolean("cancel-on-damage", true)) {
            cancelPending((Player) e.getEntity());
        }
    }

    // ------------------------------------------------------------------
    // Fener koyma / kırma
    // ------------------------------------------------------------------

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!isFener(e.getItemInHand())) {
            return;
        }
        Player p = e.getPlayer();
        Block b = e.getBlockPlaced();

        if (validLantern(p.getUniqueId()) != null) {
            e.setCancelled(true);
            p.sendMessage(msg("already-placed"));
            return;
        }
        if (!hasSpace(b)) {
            e.setCancelled(true);
            p.sendMessage(msg("no-space"));
            return;
        }
        lanterns.put(p.getUniqueId(), b.getLocation());
        saveData();
        p.sendMessage(msg("placed"));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        UUID owner = ownerAt(e.getBlock().getLocation());
        if (owner == null) {
            return;
        }
        lanterns.remove(owner);
        saveData();
        e.setDropItems(false);
        if (e.getPlayer().getGameMode() != GameMode.CREATIVE) {
            Location drop = e.getBlock().getLocation().add(0.5, 0.5, 0.5);
            e.getBlock().getWorld().dropItemNaturally(drop, createFener(1));
        }
        Player o = Bukkit.getPlayer(owner);
        if (o != null) {
            o.sendMessage(msg("destroyed"));
        }
    }

    // Patlamalar özel fenerleri yok edemesin
    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> ownerAt(b.getLocation()) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> ownerAt(b.getLocation()) != null);
    }
}
