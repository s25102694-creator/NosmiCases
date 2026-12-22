package ru.nosmiworld.nosmicases;

import net.md_5.bungee.api.ChatColor;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitRunnable;

import java.io.File;
import java.io.IOException;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NosmiCases extends JavaPlugin implements Listener, TabCompleter {

    private static final Pattern HEX = Pattern.compile("&#([A-Fa-f0-9]{6})");
    private static final String MENU_TITLE = "§8» §6§lКейсы NosmiWorld";
    private static final String SPIN_TITLE = "§8» §e§lОткрытие кейса...";

    private Permission perms;
    private File dataFile;
    private YamlConfiguration dataConfig;
    private NamespacedKey caseKey;
    private final Set<UUID> spinningPlayers = ConcurrentHashMap.newKeySet();

    private static final Map<String, Integer> RANK_WEIGHTS = Map.ofEntries(
            Map.entry("player", 10), Map.entry("strag", 20), Map.entry("dyavol", 30),
            Map.entry("alhimik", 40), Map.entry("hranitel", 50), Map.entry("magistr", 60),
            Map.entry("feim", 70), Map.entry("nosmik", 80), Map.entry("toper", 90),
            Map.entry("sponsor", 100), Map.entry("media", 110), Map.entry("custom", 120),
            Map.entry("downer", 125), Map.entry("dedmoroz", 125), Map.entry("helper", 130),
            Map.entry("moderator", 140), Map.entry("admin", 150), Map.entry("kurator", 160),
            Map.entry("kuratormedia", 170), Map.entry("owner", 200)
    );

    public record Reward(String display, Material icon, int chance, String type, String value, int weight) {}

    private final Map<String, List<Reward>> caseRewards = new LinkedHashMap<>();

    @Override
    public void onEnable() {
        RegisteredServiceProvider<Permission> rsp = Bukkit.getServicesManager().getRegistration(Permission.class);
        if (rsp != null) perms = rsp.getProvider();

        caseKey = new NamespacedKey(this, "case_id");
        loadData();
        initRewards();
        Bukkit.getPluginManager().registerEvents(this, this);

        if (getCommand("ncase") != null) getCommand("ncase").setTabCompleter(this);
    }

    @Override
    public void onDisable() {
        saveData();
    }

    private void initRewards() {
        // 1. Бесплатный ДК (от Стража до Хранителя)
        caseRewards.put("freedk", List.of(
                new Reward("&f\uE001", Material.IRON_CHESTPLATE, 45, "rank", "Strag", 20),
                new Reward("&f\uE002", Material.BLAZE_POWDER, 28, "rank", "Dyavol", 30),
                new Reward("&f\uE003", Material.BREWING_STAND, 17, "rank", "Alhimik", 40),
                new Reward("&f\uE004", Material.SHIELD, 10, "rank", "Hranitel", 50)
        ));

        // 2. Платный ДК (от Магистра до Топера)
        caseRewards.put("platdk", List.of(
                new Reward("&f\uE005", Material.ENCHANTED_BOOK, 45, "rank", "Magistr", 60),
                new Reward("&f\uE006", Material.AMETHYST_SHARD, 28, "rank", "Feim", 70),
                new Reward("&f\uE007", Material.EMERALD, 17, "rank", "Nosmik", 80),
                new Reward("&f\uE008", Material.TOTEM_OF_UNDYING, 10, "rank", "Toper", 90)
        ));

        // 3. Кейс с Носмиками (от 500 до 15 000 ✪)
        caseRewards.put("nosmiki", List.of(
                new Reward("&#FFD700&l500 Носмиков ✪", Material.GOLD_NUGGET, 30, "nosmiki", "500", 0),
                new Reward("&#FFD700&l1 000 Носмиков ✪", Material.GOLD_INGOT, 25, "nosmiki", "1000", 0),
                new Reward("&#FFD700&l2 500 Носмиков ✪", Material.RAW_GOLD, 20, "nosmiki", "2500", 0),
                new Reward("&#FFAA00&l5 000 Носмиков ✪", Material.GOLD_BLOCK, 13, "nosmiki", "5000", 0),
                new Reward("&#FF6A00&l10 000 Носмиков ✪", Material.ENCHANTED_GOLDEN_APPLE, 8, "nosmiki", "10000", 0),
                new Reward("&#FF3B3B&l15 000 Носмиков ✪", Material.NETHER_STAR, 4, "nosmiki", "15000", 0)
        ));
    }
    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);

        if (name.equals("cases")) {
            if (!(sender instanceof Player p)) {
                sender.sendMessage("Только для игроков!");
                return true;
            }
            openCasesMenu(p);
            return true;
        }

        if (name.equals("ncase")) {
            if (!sender.hasPermission("nosmicases.admin")) {
                sender.sendMessage(color("&cУ вас нет прав!"));
                return true;
            }
            if (args.length == 0) {
                sender.sendMessage(color("&#FFB700Использование:"));
                sender.sendMessage(color(" &#FFD700/ncase give <ник> <freedk|platdk|nosmiki> <кол-во>"));
                sender.sendMessage(color(" &#FFD700/ncase setblock &7— установить блок кейсов"));
                return true;
            }

            if (args[0].equalsIgnoreCase("setblock")) {
                if (!(sender instanceof Player p)) return true;
                Block b = p.getTargetBlockExact(5);
                if (b == null) {
                    p.sendMessage(color("&cПосмотрите на блок (не дальше 5 блоков)!"));
                    return true;
                }
                Location loc = b.getLocation();
                dataConfig.set("block.world", loc.getWorld().getName());
                dataConfig.set("block.x", loc.getBlockX());
                dataConfig.set("block.y", loc.getBlockY());
                dataConfig.set("block.z", loc.getBlockZ());
                saveData();
                p.sendMessage(color("&#55FF55✔ Блок кейсов успешно установлен!"));
                return true;
            }

            if (args[0].equalsIgnoreCase("give")) {
                if (args.length < 4) {
                    sender.sendMessage(color("&cИспользование: /ncase give <ник> <freedk|platdk|nosmiki> <кол-во>"));
                    return true;
                }
                String targetName = args[1];
                String cid = args[2].toLowerCase(Locale.ROOT);
                if (!caseRewards.containsKey(cid)) {
                    sender.sendMessage(color("&cНеверный кейс! Доступны: &efreedk&c, &dplatdk&c, &6nosmiki"));
                    return true;
                }
                int amount;
                try {
                    amount = Integer.parseInt(args[3]);
                    if (amount <= 0) throw new NumberFormatException();
                } catch (NumberFormatException e) {
                    sender.sendMessage(color("&cУкажите корректное количество!"));
                    return true;
                }
                setKeys(targetName, cid, getKeys(targetName, cid) + amount);
                sender.sendMessage(color("&#55FF55✔ Выдано &e" + amount + " &aключей (&f" + getCaseTitle(cid) + "&a) игроку &f" + targetName));

                Player online = Bukkit.getPlayerExact(targetName);
                if (online != null && online.isOnline()) {
                    online.sendMessage(color("&#FFB700[Кейсы] &fВам начислено &#FFD700+" + amount + " &fключей от " + getCaseTitle(cid) + "&f!"));
                }
                return true;
            }
        }
        return true;
    }

    private void openCasesMenu(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, MENU_TITLE);
        ItemStack glass = makeBtn(Material.BLACK_STAINED_GLASS_PANE, " ", List.of(), null);
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        // 1. Бесплатный ДК (слот 11)
        inv.setItem(11, buildCaseIcon(p, "freedk", Material.CHEST, List.of(
                "&7Бесплатный донат-кейс с базовыми",
                "&7и средними привилегиями сервера:",
                "",
                "&fВозможный дроп:",
                " &8▪ &f\uE001 &7— &a45%",
                " &8▪ &f\uE002 &7— &e28%",
                " &8▪ &f\uE003 &7— &617%",
                " &8▪ &f\uE004 &7— &c10%"
        )));

        // 2. Платный ДК (слот 13)
        inv.setItem(13, buildCaseIcon(p, "platdk", Material.ENDER_CHEST, List.of(
                "&7Премиальный донат-кейс с высокими",
                "&7привилегиями и крутыми правами:",
                "",
                "&fВозможный дроп:",
                " &8▪ &f\uE005 &7— &a45%",
                " &8▪ &f\uE006 &7— &e28%",
                " &8▪ &f\uE007 &7— &617%",
                " &8▪ &f\uE008 &7— &c10%"
        )));

        // 3. Кейс с Носмиками (слот 15)
        inv.setItem(15, buildCaseIcon(p, "nosmiki", Material.GOLD_BLOCK, List.of(
                "&7Валютный кейс с шансом выбить",
                "&7крупную сумму донат-валюты:",
                "",
                "&fВозможный дроп:",
                " &8▪ &#FFD700500 — 2 500 ✪ &7(Часто)",
                " &8▪ &#FFAA005 000 — 10 000 ✪ &7(Редко)",
                " &8▪ &#FF3B3B15 000 ✪ &7(Джекпот!)"
        )));

        p.openInventory(inv);
    }

    private ItemStack buildCaseIcon(Player p, String cid, Material mat, List<String> desc) {
        int keys = getKeys(p.getName(), cid);
        List<String> lore = new ArrayList<>();
        lore.add("");
        for (String line : desc) lore.add(color(line));
        lore.add("");
        lore.add(color("&#FFB700╔════════════════════════════╗"));
        lore.add(color("&#FFD700║ &fВаших ключей: &#55FF55&l" + keys + " шт."));
        lore.add(color("&#FFB700╚════════════════════════════╝"));
        lore.add(keys > 0 ? color("&a▶ Нажмите, чтобы крутить рулетку!") : color("&c✖ У вас нет ключей от этого кейса"));
        return makeBtn(mat, getCaseTitle(cid), lore, cid);
    }

    @EventHandler
    public void onBlockInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK && e.getAction() != Action.LEFT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        if (b == null || !dataConfig.contains("block.world")) return;

        if (b.getWorld().getName().equals(dataConfig.getString("block.world"))
                && b.getX() == dataConfig.getInt("block.x")
                && b.getY() == dataConfig.getInt("block.y")
                && b.getZ() == dataConfig.getInt("block.z")) {
            e.setCancelled(true);
            openCasesMenu(e.getPlayer());
        }
    }

    @EventHandler
    public void onInvClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        String title = e.getView().getTitle();
        if (!title.equals(MENU_TITLE) && !title.equals(SPIN_TITLE)) return;

        e.setCancelled(true);
        if (title.equals(SPIN_TITLE)) return;

        ItemStack clicked = e.getCurrentItem();
        if (clicked == null || !clicked.hasItemMeta()) return;
        String cid = clicked.getItemMeta().getPersistentDataContainer().get(caseKey, PersistentDataType.STRING);
        if (cid == null || !caseRewards.containsKey(cid)) return;

        if (spinningPlayers.contains(p.getUniqueId())) {
            p.sendMessage(color("&cВы уже открываете кейс!"));
            return;
        }
        int keys = getKeys(p.getName(), cid);
        if (keys <= 0) {
            p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
            p.sendMessage(color("&cУ вас нет ключей от " + getCaseTitle(cid) + "&c!"));
            return;
        }

        setKeys(p.getName(), cid, keys - 1);
        startGuiRoulette(p, cid);
    }

    @EventHandler
    public void onInvDrag(InventoryDragEvent e) {
        String title = e.getView().getTitle();
        if (title.equals(MENU_TITLE) || title.equals(SPIN_TITLE)) e.setCancelled(true);
    }
    private void startGuiRoulette(Player p, String cid) {
        List<Reward> pool = caseRewards.get(cid);
        Reward winner = pickWeighted(pool);

        // Генерируем ленту из 45 элементов, где победитель встает ровно на 38-ю позицию (центр на 35-м шаге)
        List<Reward> tape = new ArrayList<>();
        for (int i = 0; i < 45; i++) {
            tape.add(i == 38 ? winner : pool.get(ThreadLocalRandom.current().nextInt(pool.size())));
        }

        Inventory inv = Bukkit.createInventory(null, 27, SPIN_TITLE);
        ItemStack frame = makeBtn(Material.ORANGE_STAINED_GLASS_PANE, " ", List.of(), null);
        ItemStack pointer = makeBtn(Material.LIME_STAINED_GLASS_PANE, "&#55FF55&l▼ ВАШ ПРИЗ ▼", List.of(), null);
        ItemStack pointerBot = makeBtn(Material.LIME_STAINED_GLASS_PANE, "&#55FF55&l▲ ВАШ ПРИЗ ▲", List.of(), null);

        for (int i = 0; i < 27; i++) {
            if (i < 10 || i > 16) inv.setItem(i, frame);
        }
        inv.setItem(4, pointer);
        inv.setItem(22, pointerBot);

        spinningPlayers.add(p.getUniqueId());
        p.openInventory(inv);

        new BukkitRunnable() {
            int step = 0;
            int waitTicks = 0;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    spinningPlayers.remove(p.getUniqueId());
                    giveRewardLocal(p, cid, winner);
                    cancel();
                    return;
                }

                // Плавное замедление прокрутки под конец рулетки
                if (waitTicks > 0) {
                    waitTicks--;
                    return;
                }

                if (step <= 35) {
                    for (int i = 0; i < 7; i++) {
                        Reward r = tape.get(step + i);
                        inv.setItem(10 + i, makeBtn(r.icon(), color(r.display()), List.of(), null));
                    }
                    // Переливание рамки
                    Material glassMat = (step % 2 == 0) ? Material.ORANGE_STAINED_GLASS_PANE : Material.YELLOW_STAINED_GLASS_PANE;
                    ItemStack animFrame = makeBtn(glassMat, " ", List.of(), null);
                    for (int s : List.of(0, 1, 2, 3, 5, 6, 7, 8, 9, 17, 18, 19, 20, 21, 23, 24, 25, 26)) {
                        inv.setItem(s, animFrame);
                    }

                    p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.9f + (step / 40.0f));

                    if (step > 28) waitTicks = 4;
                    else if (step > 22) waitTicks = 2;
                    else if (step > 15) waitTicks = 1;

                    step++;
                } else {
                    spinningPlayers.remove(p.getUniqueId());
                    p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.3f);
                    giveRewardLocal(p, cid, winner);

                    // Закрываем меню через 1.5 секунды после остановки
                    Bukkit.getScheduler().runTaskLater(NosmiCases.this, () -> {
                        if (p.isOnline() && p.getOpenInventory().getTitle().equals(SPIN_TITLE)) {
                            p.closeInventory();
                        }
                    }, 30L);
                    cancel();
                }
            }
        }.runTaskTimer(this, 0L, 1L);
    }

    private void giveRewardLocal(Player p, String cid, Reward reward) {
        String cTitle = getCaseTitle(cid);
        String rDisplay = color(reward.display());

        if (reward.type().equals("nosmiki")) {
            long amount = Long.parseLong(reward.value());
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "nosmiki give " + p.getName() + " " + amount);

            p.sendMessage("");
            p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
            p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
            p.sendMessage(color("&#FFD700║  &fВаш выигрыш: " + rDisplay));
            p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
            p.sendMessage("");
            return;
        }

        if (reward.type().equals("rank")) {
            int curWeight = getPlayerRankWeight(p);
            if (curWeight >= reward.weight()) {
                // Защита: если донат выше или такой же — НЕ понижаем и НЕ выдаем
                p.sendMessage("");
                p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
                p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
                p.sendMessage(color("&#FFD700║  &fВыпал донат: " + rDisplay));
                p.sendMessage(color("&#FFD700║  &cПривилегия не выдана — у вас ранг выше!"));
                p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
                p.sendMessage("");
                return;
            }

            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rp setrank " + p.getName() + " " + reward.value());
            p.sendMessage("");
            p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
            p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
            p.sendMessage(color("&#FFD700║  &fВы выиграли привилегию: " + rDisplay + "&f!"));
            p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
            p.sendMessage("");
        }
    }

    private int getPlayerRankWeight(Player p) {
        if (p.isOp()) return 999;
        int max = 10;
        if (perms != null) {
            String primary = perms.getPrimaryGroup(p);
            if (primary != null) {
                max = Math.max(max, RANK_WEIGHTS.getOrDefault(primary.toLowerCase(Locale.ROOT), 10));
            }
            for (String g : perms.getPlayerGroups(p)) {
                max = Math.max(max, RANK_WEIGHTS.getOrDefault(g.toLowerCase(Locale.ROOT), 10));
            }
        }
        return max;
    }

    private Reward pickWeighted(List<Reward> list) {
        int total = 0;
        for (Reward r : list) total += Math.max(1, r.chance());
        int roll = ThreadLocalRandom.current().nextInt(total);
        int cur = 0;
        for (Reward r : list) {
            cur += Math.max(1, r.chance());
            if (roll < cur) return r;
        }
        return list.get(0);
    }

    private String getCaseTitle(String cid) {
        return switch (cid) {
            case "freedk" -> color("&#55FF55&lБесплатный ДК");
            case "platdk" -> color("&#FF55FF&lПлатный ДК");
            case "nosmiki" -> color("&#FFD700&lКейс с Носмиками");
            default -> cid;
        };
    }

    private int getKeys(String name, String cid) {
        return dataConfig.getInt("keys." + name.toLowerCase(Locale.ROOT) + "." + cid, 0);
    }

    private void setKeys(String name, String cid, int val) {
        dataConfig.set("keys." + name.toLowerCase(Locale.ROOT) + "." + cid, Math.max(0, val));
        saveData();
    }

    private ItemStack makeBtn(Material mat, String name, List<String> lore, String cid) {
        ItemStack is = new ItemStack(mat);
        ItemMeta meta = is.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(name);
            if (!lore.isEmpty()) meta.setLore(lore);
            meta.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ENCHANTS);
            if (cid != null) meta.getPersistentDataContainer().set(caseKey, PersistentDataType.STRING, cid);
            is.setItemMeta(meta);
        }
        return is;
    }

    private void loadData() {
        dataFile = new File(getDataFolder(), "cases_data.yml");
        if (!dataFile.exists()) {
            dataFile.getParentFile().mkdirs();
            try { dataFile.createNewFile(); } catch (IOException ignored) {}
        }
        dataConfig = YamlConfiguration.loadConfiguration(dataFile);
    }

    private synchronized void saveData() {
        if (dataFile == null) return;
        try { dataConfig.save(dataFile); } catch (IOException ignored) {}
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.hasPermission("nosmicases.admin")) return List.of();
        if (args.length == 1) return List.of("give", "setblock");
        if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
            List<String> list = new ArrayList<>();
            for (Player p : Bukkit.getOnlinePlayers()) list.add(p.getName());
            return list;
        }
        if (args.length == 3 && args[0].equalsIgnoreCase("give")) return List.of("freedk", "platdk", "nosmiki");
        if (args.length == 4 && args[0].equalsIgnoreCase("give")) return List.of("1", "3", "5", "10");
        return List.of();
    }

    private String color(String text) {
        Matcher matcher = HEX.matcher(text);
        StringBuffer buffer = new StringBuffer();
        while (matcher.find()) {
            matcher.appendReplacement(buffer, ChatColor.of("#" + matcher.group(1)).toString());
        }
        matcher.appendTail(buffer);
        return ChatColor.translateAlternateColorCodes('&', buffer.toString());
    }
}
