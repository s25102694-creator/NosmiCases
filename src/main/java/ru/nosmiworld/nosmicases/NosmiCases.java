package ru.nosmiworld.nosmicases;

import net.md_5.bungee.api.ChatColor;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Lidded;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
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
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.io.File;
import java.io.IOException;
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
    private final Set<String> busyBlocks = ConcurrentHashMap.newKeySet();
    private final Map<UUID, Location> lastOpenedBlock = new ConcurrentHashMap<>();

    private static final Map<String, Integer> RANK_WEIGHTS = Map.ofEntries(
            Map.entry("player", 10), Map.entry("strag", 20), Map.entry("dyavol", 30),
            Map.entry("alhimik", 40), Map.entry("hranitel", 50), Map.entry("magistr", 60),
            Map.entry("feim", 70), Map.entry("nosmik", 80), Map.entry("toper", 90),
            Map.entry("sponsor", 100), Map.entry("media", 110), Map.entry("custom", 120),
            Map.entry("downer", 125), Map.entry("dedmoroz", 125), Map.entry("helper", 130),
            Map.entry("moderator", 140), Map.entry("admin", 150), Map.entry("kurator", 160),
            Map.entry("kuratormedia", 170), Map.entry("owner", 200)
    );

    public record Reward(String display, Material icon, int chance, String type, String value, int weight, int amount) {}

    private final Map<String, List<Reward>> caseRewards = new LinkedHashMap<>();

    @Override
    public void onEnable() {
        RegisteredServiceProvider<Permission> rsp = Bukkit.getServicesManager().getRegistration(Permission.class);
        if (rsp != null) perms = rsp.getProvider();

        caseKey = new NamespacedKey(this, "case_id");
        loadData();
        initRewards();
        Bukkit.getPluginManager().registerEvents(this, this);

        if (getCommand("ncase") != null) {
            getCommand("ncase").setTabCompleter(this);
        }
    }

    @Override
    public void onDisable() {
        saveData();
    }

    private void initRewards() {
        // 1. Бесплатный ДК (от Стража до Хранителя)
        caseRewards.put("freedk", List.of(
                new Reward("&f\uE001", Material.IRON_CHESTPLATE, 45, "rank", "Strag", 20, 1),
                new Reward("&f\uE002", Material.BLAZE_POWDER, 28, "rank", "Dyavol", 30, 1),
                new Reward("&f\uE003", Material.BREWING_STAND, 17, "rank", "Alhimik", 40, 1),
                new Reward("&f\uE004", Material.SHIELD, 10, "rank", "Hranitel", 50, 1)
        ));

        // 2. Платный ДК (от Магистра до Топера)
        caseRewards.put("platdk", List.of(
                new Reward("&f\uE005", Material.ENCHANTED_BOOK, 45, "rank", "Magistr", 60, 1),
                new Reward("&f\uE006", Material.AMETHYST_SHARD, 28, "rank", "Feim", 70, 1),
                new Reward("&f\uE007", Material.EMERALD, 17, "rank", "Nosmik", 80, 1),
                new Reward("&f\uE008", Material.TOTEM_OF_UNDYING, 10, "rank", "Toper", 90, 1)
        ));

        // 3. Кейс с Носмиками (от 500 до 15 000 ✪)
        caseRewards.put("nosmiki", List.of(
                new Reward("&#FFD700&l500 Носмиков ✪", Material.GOLD_NUGGET, 30, "nosmiki", "500", 0, 1),
                new Reward("&#FFD700&l1 000 Носмиков ✪", Material.GOLD_INGOT, 25, "nosmiki", "1000", 0, 1),
                new Reward("&#FFD700&l2 500 Носмиков ✪", Material.RAW_GOLD, 20, "nosmiki", "2500", 0, 1),
                new Reward("&#FFAA00&l5 000 Носмиков ✪", Material.GOLD_BLOCK, 13, "nosmiki", "5000", 0, 1),
                new Reward("&#FF6A00&l10 000 Носмиков ✪", Material.ENCHANTED_GOLDEN_APPLE, 8, "nosmiki", "10000", 0, 1),
                new Reward("&#FF3B3B&l15 000 Носмиков ✪", Material.NETHER_STAR, 4, "nosmiki", "15000", 0, 1)
        ));

        // 4. Кейс «Всё или ничего» (75% Игрок / 25% DOWNER на 30 дней)
        caseRewards.put("allornothing", List.of(
                new Reward("&7Игрок &8(Ничего)", Material.COAL, 75, "nothing", "player", 10, 1),
                new Reward("&#FF3B3B&lDOWNER &f(30 дней)", Material.NETHERITE_CHESTPLATE, 25, "timedrank", "DOWNER:30d", 125, 1)
        ));

        // 5. Кейс «Со всем» (ресурсы и ценности со сбалансированными шансами)
        caseRewards.put("allitems", List.of(
                new Reward("&#55FFFF&lАлмазы &7(x32)", Material.DIAMOND, 24, "item", "DIAMOND", 0, 32),
                new Reward("&#55FF55&lИзумруды &7(x32)", Material.EMERALD, 22, "item", "EMERALD", 0, 32),
                new Reward("&#AA55FF&lНезеритовые слитки &7(x4)", Material.NETHERITE_INGOT, 16, "item", "NETHERITE_INGOT", 0, 4),
                new Reward("&#FFD700&lЗолотые яблоки &7(x12)", Material.GOLDEN_APPLE, 15, "item", "GOLDEN_APPLE", 0, 12),
                new Reward("&#55FF55&lПузырьки опыта &7(x64)", Material.EXPERIENCE_BOTTLE, 10, "item", "EXPERIENCE_BOTTLE", 0, 64),
                new Reward("&#FFFF55&lТотем бессмертия &7(x1)", Material.TOTEM_OF_UNDYING, 7, "item", "TOTEM_OF_UNDYING", 0, 1),
                new Reward("&#FF55FF&lЗачарованное яблоко &7(x2)", Material.ENCHANTED_GOLDEN_APPLE, 4, "item", "ENCHANTED_GOLDEN_APPLE", 0, 2),
                new Reward("&#FF3B3B&lЗвезда Незера &7(x1)", Material.NETHER_STAR, 2, "item", "NETHER_STAR", 0, 1)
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
            lastOpenedBlock.remove(p.getUniqueId());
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
                sender.sendMessage(color(" &#FFD700/ncase give <ник> <кейс> <кол-во>"));
                sender.sendMessage(color(" &#FFD700/ncase setblock &7— добавить блок кейсов (взгляд на блок)"));
                sender.sendMessage(color(" &#FFD700/ncase delblock &7— удалить блок кейсов (взгляд на блок)"));
                return true;
            }

            if (args[0].equalsIgnoreCase("setblock")) {
                if (!(sender instanceof Player p)) return true;
                Block b = p.getTargetBlockExact(5);
                if (b == null) {
                    p.sendMessage(color("&cПосмотрите на блок (не дальше 5 блоков)!"));
                    return true;
                }
                String key = locToString(b.getLocation());
                List<String> blocks = getSavedBlocks();
                if (blocks.contains(key)) {
                    p.sendMessage(color("&eЭтот блок уже добавлен как кейс!"));
                    return true;
                }
                blocks.add(key);
                dataConfig.set("blocks", blocks);
                saveData();
                p.sendMessage(color("&#55FF55✔ Блок кейсов добавлен! Всего блоков: &e" + blocks.size()));
                return true;
            }

            if (args[0].equalsIgnoreCase("delblock")) {
                if (!(sender instanceof Player p)) return true;
                Block b = p.getTargetBlockExact(5);
                if (b == null) {
                    p.sendMessage(color("&cПосмотрите на блок (не дальше 5 блоков)!"));
                    return true;
                }
                String key = locToString(b.getLocation());
                List<String> blocks = getSavedBlocks();
                if (!blocks.remove(key)) {
                    p.sendMessage(color("&cЭтот блок не является блоком кейсов!"));
                    return true;
                }
                dataConfig.set("blocks", blocks);
                saveData();
                p.sendMessage(color("&#55FF55✔ Блок кейсов удалён! Осталось блоков: &e" + blocks.size()));
                return true;
            }

            if (args[0].equalsIgnoreCase("give")) {
                if (args.length < 4) {
                    sender.sendMessage(color("&cИспользование: /ncase give <ник> <freedk|platdk|nosmiki|allornothing|allitems> <кол-во>"));
                    return true;
                }
                String targetName = args[1];
                String cid = args[2].toLowerCase(Locale.ROOT);
                if (!caseRewards.containsKey(cid)) {
sender.sendMessage(color("&cНеверный кейс! Доступны: &efreedk&c, &dplatdk&c, &6nosmiki&c, &callornothing&c, &ballitems"));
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
// 2. Платный ДК (слот 12)
inv.setItem(12, buildCaseIcon(p, "platdk", Material.ENDER_CHEST, List.of(
"&7Премиальный донат-кейс с высокими",
"&7привилегиями и крутыми правами:",
"",
"&fВозможный дроп:",
" &8▪ &f\uE005 &7— &a45%",
" &8▪ &f\uE006 &7— &e28%",
" &8▪ &f\uE007 &7— &617%",
" &8▪ &f\uE008 &7— &c10%"
)));
// 3. Кейс с Носмиками (слот 13)
inv.setItem(13, buildCaseIcon(p, "nosmiki", Material.GOLD_BLOCK, List.of(
"&7Валютный кейс с шансом выбить",
"&7крупную сумму донат-валюты:",
"",
"&fВозможный дроп:",
" &8▪ &#FFD700500 — 2 500 ✪ &7(Часто)",
" &8▪ &#FFAA005 000 — 10 000 ✪ &7(Редко)",
" &8▪ &#FF3B3B15 000 ✪ &7(Джекпот!)"
)));
// 4. Кейс «Всё или ничего» (слот 14)
inv.setItem(14, buildCaseIcon(p, "allornothing", Material.RED_SHULKER_BOX, List.of(
"&7Рисковый кейс на удачу!",
"&7Либо ты забираешь крутой донат,",
"&7либо остаёшься ни с чем:",
"",
"&fВозможный дроп:",
" &8▪ &#FF3B3B&lDOWNER (30 дней) &7— &a25%",
" &8▪ &7Игрок (Ничего) &7— &c75%"
)));
// 5. Кейс «Со всем» (слот 15)
inv.setItem(15, buildCaseIcon(p, "allitems", Material.DIAMOND_BLOCK, List.of(
"&7Богатый ресурсный кейс с рудами,",
"&7тотемами и редкими предметами:",
"",
"&fВозможный дроп:",
" &8▪ &#55FFFFАлмазы x32 &8/ &#55FF55Изумруды x32",
" &8▪ &#AA55FFНезерит x4 &8/ &#FFD700Яблоки x12",
" &8▪ &#FFFF55Тотем &8/ &#FF55FFЧар-яблоки &8/ &#FF3B3BЗвезда Незера"
)));
p.openInventory(inv);
}
private ItemStack buildCaseIcon(Player p, String cid, Material mat, List desc) {
int keys = getKeys(p.getName(), cid);
List lore = new ArrayList<>();
lore.add("");
for (String line : desc) lore.add(color(line));
lore.add("");
lore.add(color("&#FFB700╔════════════════════════════╗"));
lore.add(color("&#FFD700║ &fВаших ключей: &#55FF55&l" + keys + " шт."));
lore.add(color("&#FFB700╚════════════════════════════╝"));
lore.add(keys > 0 ? color("&a▶ Нажмите, чтобы открыть кейс!") : color("&c✖ У вас нет ключей от этого кейса"));
return makeBtn(mat, getCaseTitle(cid), lore, cid);
}
@EventHandler
public void onBlockInteract(PlayerInteractEvent e) {
if (e.getHand() != EquipmentSlot.HAND) return;
if (e.getAction() != Action.RIGHT_CLICK_BLOCK && e.getAction() != Action.LEFT_CLICK_BLOCK) return;
Block b = e.getClickedBlock();
if (b == null) return;
String key = locToString(b.getLocation());
if (!getSavedBlocks().contains(key)) return;
e.setCancelled(true);
Player p = e.getPlayer();
if (busyBlocks.contains(key)) {
p.sendMessage(color("&cЭтот кейс сейчас открывается, подождите пару секунд!"));
return;
}
lastOpenedBlock.put(p.getUniqueId(), b.getLocation().clone());
openCasesMenu(p);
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
Location blockLoc = lastOpenedBlock.get(p.getUniqueId());
if (blockLoc != null && blockLoc.getWorld() != null && getSavedBlocks().contains(locToString(blockLoc))) {
String bKey = locToString(blockLoc);
if (busyBlocks.contains(bKey)) {
p.sendMessage(color("&cЭтот кейс сейчас занят, подождите!"));
return;
}
setKeys(p.getName(), cid, keys - 1);
p.closeInventory();
startShulkerPaperAnimation(p, cid, blockLoc);
} else {
setKeys(p.getName(), cid, keys - 1);
startGuiRoulette(p, cid);
}
}
@EventHandler
public void onInvDrag(InventoryDragEvent e) {
String title = e.getView().getTitle();
if (title.equals(MENU_TITLE) || title.equals(SPIN_TITLE)) e.setCancelled(true);
}
// Красивая 3D-анимация вылетающего из шалкера листка со взрывами и партиклами
private void startShulkerPaperAnimation(Player p, String cid, Location blockLoc) {
String bKey = locToString(blockLoc);
busyBlocks.add(bKey);
spinningPlayers.add(p.getUniqueId());
List pool = caseRewards.get(cid);
Reward winner = pickWeighted(pool);
World world = blockLoc.getWorld();
Block block = blockLoc.getBlock();
if (block.getState() instanceof Lidded lidded) {
lidded.open();
}
Location center = blockLoc.clone().add(0.5, 0.75, 0.5);
world.playSound(center, Sound.BLOCK_SHULKER_BOX_OPEN, 1.2f, 1.0f);
world.spawnParticle(Particle.CLOUD, center, 20, 0.25, 0.15, 0.25, 0.03);
// Создаём 3D-листок (ItemDisplay) и голограмму над ним (TextDisplay)
ItemDisplay paperDisplay = world.spawn(center, ItemDisplay.class, entity -> {
entity.setItemStack(new ItemStack(Material.PAPER));
entity.setBillboard(Display.Billboard.CENTER);
entity.setTransformation(new Transformation(
new Vector3f(0, 0, 0),
new Quaternionf(),
new Vector3f(0.75f, 0.75f, 0.75f),
new Quaternionf()
));
});
TextDisplay textDisplay = world.spawn(center.clone().add(0, 0.55, 0), TextDisplay.class, entity -> {
entity.setText(color("&#FFD700&l???"));
entity.setBillboard(Display.Billboard.CENTER);
entity.setSeeThrough(false);
});
new BukkitRunnable() {
int tick = 0;
@Override
public void run() {
if (tick <= 40) {
// Плавный взлёт листка вверх с вращением и сменяющимися названиями
double progress = tick / 40.0;
double height = Math.sin(progress * (Math.PI / 2)) * 1.45;
Location curLoc = center.clone().add(0, height, 0);
paperDisplay.teleport(curLoc);
textDisplay.teleport(curLoc.clone().add(0, 0.55, 0));
float angle = (float) (tick * 0.35);
paperDisplay.setTransformation(new Transformation(
new Vector3f(0, 0, 0),
new Quaternionf().rotateY(angle),
new Vector3f(0.85f, 0.85f, 0.85f),
new Quaternionf()
));
if (tick % 3 == 0) {
Reward fake = pool.get(ThreadLocalRandom.current().nextInt(pool.size()));
textDisplay.setText(color(fake.display()));
world.playSound(curLoc, Sound.UI_BUTTON_CLICK, 0.6f, 0.8f + (float) progress * 0.8f);
}
// Спираль из партиклов вокруг вылетающего листка
double rad = 0.55;
double px = Math.cos(tick * 0.45) * rad;
double pz = Math.sin(tick * 0.45) * rad;
world.spawnParticle(Particle.END_ROD, curLoc.clone().add(px, 0, pz), 1, 0, 0, 0, 0);
world.spawnParticle(Particle.FLAME, curLoc.clone().add(-px, 0, -pz), 1, 0, 0, 0, 0);
tick++;
} else if (tick == 41) {
// Кульминация: взрыв партиклов и показ итогового приза на листке!
Location topLoc = center.clone().add(0, 1.45, 0);
textDisplay.setText(color("&#FFB700&lВыпало:\n" + winner.display()));
paperDisplay.setTransformation(new Transformation(
new Vector3f(0, 0, 0),
new Quaternionf(),
new Vector3f(1.1f, 1.1f, 1.1f),
new Quaternionf()
));
world.spawnParticle(Particle.EXPLOSION_EMITTER, topLoc, 1, 0, 0, 0, 0);
world.spawnParticle(Particle.TOTEM_OF_UNDYING, topLoc, 45, 0.4, 0.4, 0.4, 0.25);
world.spawnParticle(Particle.FIREWORK, topLoc, 30, 0.3, 0.3, 0.3, 0.15);
world.playSound(topLoc, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 1.2f);
world.playSound(topLoc, Sound.ENTITY_PLAYER_LEVELUP, 1.0f, 1.2f);
if (p.isOnline()) {
giveRewardLocal(p, cid, winner);
}
tick++;
} else if (tick < 85) {
// Держим листок с результатом в воздухе ~2 секунды
Location topLoc = center.clone().add(0, 1.45 + Math.sin((tick - 41) * 0.2) * 0.08, 0);
paperDisplay.teleport(topLoc);
textDisplay.teleport(topLoc.clone().add(0, 0.55, 0));
tick++;
} else {
// Завершаем анимацию, удаляем дисплеи и закрываем шалкер
paperDisplay.remove();
textDisplay.remove();
if (block.getState() instanceof Lidded lidded) {
lidded.close();
}
world.playSound(center, Sound.BLOCK_SHULKER_BOX_CLOSE, 1.0f, 1.0f);
busyBlocks.remove(bKey);
spinningPlayers.remove(p.getUniqueId());
cancel();
}
}
}.runTaskTimer(this, 0L, 1L);
}
private void startGuiRoulette(Player p, String cid) {
List pool = caseRewards.get(cid);
Reward winner = pickWeighted(pool);
List tape = new ArrayList<>();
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
if (waitTicks > 0) {
waitTicks--;
return;
}
if (step <= 35) {
for (int i = 0; i < 7; i++) {
Reward r = tape.get(step + i);
inv.setItem(10 + i, makeBtn(r.icon(), color(r.display()), List.of(), null));
}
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
if (reward.type().equals("nothing")) {
p.sendMessage("");
p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
p.sendMessage(color("&#FFD700║  &fВыпало: " + rDisplay));
p.sendMessage(color("&#FFD700║  &cВ этот раз не повезло, повезёт в следующий!"));
p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
p.sendMessage("");
return;
}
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
if (reward.type().equals("item")) {
Material mat = Material.matchMaterial(reward.value());
if (mat != null) {
ItemStack item = new ItemStack(mat, reward.amount());
p.getInventory().addItem(item).values().forEach(rem -> p.getWorld().dropItemNaturally(p.getLocation(), rem));
}
p.sendMessage("");
p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
p.sendMessage(color("&#FFD700║  &fВаш выигрыш: " + rDisplay));
p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
p.sendMessage("");
return;
}
if (reward.type().equals("timedrank")) {
int curWeight = getPlayerRankWeight(p);
if (curWeight >= reward.weight()) {
p.sendMessage("");
p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
p.sendMessage(color("&#FFD700║  &fВыпал донат: " + rDisplay));
p.sendMessage(color("&#FFD700║  &cПривилегия не выдана — у вас ранг выше!"));
p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
p.sendMessage("");
return;
}
String[] parts = reward.value().split(":");
String rank = parts[0];
String time = parts.length > 1 ? parts[1] : "30d";
Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rp settimedrank " + p.getName() + " " + rank + " " + time);
p.sendMessage("");
p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
p.sendMessage(color("&#FFD700║  &fВы выиграли привилегию: " + rDisplay + "&f!"));
p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
p.sendMessage("");
return;
}
if (reward.type().equals("rank")) {
int curWeight = getPlayerRankWeight(p);
if (curWeight >= reward.weight()) {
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
private Reward pickWeighted(List list) {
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
case "allornothing" -> color("&#FF3B3B&lВсё или ничего");
case "allitems" -> color("&#55FFFF&lКейс со всем");
default -> cid;
};
}
private List getSavedBlocks() {
List list = new ArrayList<>(dataConfig.getStringList("blocks"));
// Миграция старого одиночного блока, если он был сохранён ранее
if (dataConfig.contains("block.world")) {
String old = dataConfig.getString("block.world") + ":"
+ dataConfig.getInt("block.x") + ":"
+ dataConfig.getInt("block.y") + ":"
+ dataConfig.getInt("block.z");
if (!list.contains(old)) {
list.add(old);
}
dataConfig.set("block", null);
dataConfig.set("blocks", list);
saveData();
}
return list;
}
private String locToString(Location loc) {
return loc.getWorld().getName() + ":" + loc.getBlockX() + ":" + loc.getBlockY() + ":" + loc.getBlockZ();
}
private int getKeys(String name, String cid) {
return dataConfig.getInt("keys." + name.toLowerCase(Locale.ROOT) + "." + cid, 0);
}
private void setKeys(String name, String cid, int val) {
dataConfig.set("keys." + name.toLowerCase(Locale.ROOT) + "." + cid, Math.max(0, val));
saveData();
}
private ItemStack makeBtn(Material mat, String name, List lore, String cid) {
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
public List onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
if (!sender.hasPermission("nosmicases.admin")) return List.of();
if (args.length == 1) return List.of("give", "setblock", "delblock");
if (args.length == 2 && args[0].equalsIgnoreCase("give")) {
var list = new ArrayList();
for (Player p : Bukkit.getOnlinePlayers()) list.add(p.getName());
return list;
}
if (args.length == 3 && args[0].equalsIgnoreCase("give")) {
return List.of("freedk", "platdk", "nosmiki", "allornothing", "allitems");
}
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
