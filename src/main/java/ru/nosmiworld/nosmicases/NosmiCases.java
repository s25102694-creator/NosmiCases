package ru.nosmiworld.nosmicases;

import net.md_5.bungee.api.ChatColor;
import net.milkbowl.vault.permission.Permission;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.Lidded;
import org.bukkit.command.*;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.*;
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

import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.*;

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
    private final Map<UUID, Location> lastBlock = new ConcurrentHashMap<>();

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

    private final Map<String, Reward[]> caseRewards = new LinkedHashMap<>();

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
        caseRewards.put("freedk", new Reward[]{
                new Reward("&f\uE001", Material.IRON_CHESTPLATE, 45, "rank", "Strag", 20, 1),
                new Reward("&f\uE002", Material.BLAZE_POWDER, 28, "rank", "Dyavol", 30, 1),
                new Reward("&f\uE003", Material.BREWING_STAND, 17, "rank", "Alhimik", 40, 1),
                new Reward("&f\uE004", Material.SHIELD, 10, "rank", "Hranitel", 50, 1)
        });

        caseRewards.put("platdk", new Reward[]{
                new Reward("&f\uE005", Material.ENCHANTED_BOOK, 45, "rank", "Magistr", 60, 1),
                new Reward("&f\uE006", Material.AMETHYST_SHARD, 28, "rank", "Feim", 70, 1),
                new Reward("&f\uE007", Material.EMERALD, 17, "rank", "Nosmik", 80, 1),
                new Reward("&f\uE008", Material.TOTEM_OF_UNDYING, 10, "rank", "Toper", 90, 1)
        });

        caseRewards.put("nosmiki", new Reward[]{
                new Reward("&#FFD700&l500 Носмиков ✪", Material.GOLD_NUGGET, 30, "nosmiki", "500", 0, 1),
                new Reward("&#FFD700&l1 000 Носмиков ✪", Material.GOLD_INGOT, 25, "nosmiki", "1000", 0, 1),
                new Reward("&#FFD700&l2 500 Носмиков ✪", Material.RAW_GOLD, 20, "nosmiki", "2500", 0, 1),
                new Reward("&#FFAA00&l5 000 Носмиков ✪", Material.GOLD_BLOCK, 13, "nosmiki", "5000", 0, 1),
                new Reward("&#FF6A00&l10 000 Носмиков ✪", Material.ENCHANTED_GOLDEN_APPLE, 8, "nosmiki", "10000", 0, 1),
                new Reward("&#FF3B3B&l15 000 Носмиков ✪", Material.NETHER_STAR, 4, "nosmiki", "15000", 0, 1)
        });

        caseRewards.put("allornothing", new Reward[]{
                new Reward("&7Игрок &8(Ничего)", Material.COAL, 75, "nothing", "player", 10, 1),
                new Reward("&#FF3B3B&lDOWNER &f(30 дней)", Material.NETHERITE_CHESTPLATE, 25, "timedrank", "DOWNER:2592000", 125, 1)
        });

        caseRewards.put("allitems", new Reward[]{
                new Reward("&#55FFFF&lАлмазы &7(x32)", Material.DIAMOND, 24, "item", "DIAMOND", 0, 32),
                new Reward("&#55FF55&lИзумруды &7(x32)", Material.EMERALD, 22, "item", "EMERALD", 0, 32),
                new Reward("&#AA55FF&lНезеритовые слитки &7(x4)", Material.NETHERITE_INGOT, 16, "item", "NETHERITE_INGOT", 0, 4),
                new Reward("&#FFD700&lЗолотые яблоки &7(x12)", Material.GOLDEN_APPLE, 15, "item", "GOLDEN_APPLE", 0, 12),
                new Reward("&#55FF55&lПузырьки опыта &7(x64)", Material.EXPERIENCE_BOTTLE, 10, "item", "EXPERIENCE_BOTTLE", 0, 64),
                new Reward("&#FFFF55&lТотем бессмертия &7(x1)", Material.TOTEM_OF_UNDYING, 7, "item", "TOTEM_OF_UNDYING", 0, 1),
                new Reward("&#FF55FF&lЗачарованное яблоко &7(x2)", Material.ENCHANTED_GOLDEN_APPLE, 4, "item", "ENCHANTED_GOLDEN_APPLE", 0, 2),
                new Reward("&#FF3B3B&lЗвезда Незера &7(x1)", Material.NETHER_STAR, 2, "item", "NETHER_STAR", 0, 1)
        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command cmd, String label, String[] args) {
        String name = cmd.getName().toLowerCase(Locale.ROOT);
        if (name.equals("cases")) {
            if (!(sender instanceof Player p)) return true;
            lastBlock.remove(p.getUniqueId());
            openCasesMenu(p);
            return true;
        }
        if (name.equals("ncase")) {
            if (!sender.hasPermission("nosmicases.admin")) {
                sender.sendMessage(color("&cУ вас нет прав!"));
                return true;
            }
            if (args.length == 0) {
                sender.sendMessage(color("&#FFB700/ncase give <ник> <кейс> <кол-во> &7| &e/ncase setblock &7| &c/ncase delblock"));
                return true;
            }
            if (args[0].equalsIgnoreCase("setblock") || args[0].equalsIgnoreCase("delblock")) {
                if (!(sender instanceof Player p)) return true;
                Block b = p.getTargetBlockExact(5);
                if (b == null) {
                    p.sendMessage(color("&cПосмотрите на блок (до 5 блоков)!"));
                    return true;
                }
                String key = locToString(b.getLocation());
                var blocks = getSavedBlocks();
                if (args[0].equalsIgnoreCase("setblock")) {
                    if (blocks.contains(key)) {
                        p.sendMessage(color("&eЭтот блок уже добавлен как кейс!"));
                        return true;
                    }
                    blocks.add(key);
                    p.sendMessage(color("&#55FF55✔ Блок кейсов добавлен! Всего блоков: &e" + blocks.size()));
                } else {
                    if (!blocks.remove(key)) {
                        p.sendMessage(color("&cЭто не блок кейсов!"));
                        return true;
                    }
                    p.sendMessage(color("&#55FF55✔ Блок кейсов удалён! Осталось блоков: &e" + blocks.size()));
                }
                dataConfig.set("blocks", blocks);
                saveData();
                return true;
            }
            if (args[0].equalsIgnoreCase("give") && args.length >= 4) {
                String cid = args[2].toLowerCase(Locale.ROOT);
                if (!caseRewards.containsKey(cid)) {
                    sender.sendMessage(color("&cНеверный кейс! Доступны: freedk, platdk, nosmiki, allornothing, allitems"));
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
                setKeys(args[1], cid, getKeys(args[1], cid) + amount);
                sender.sendMessage(color("&#55FF55✔ Выдано &e" + amount + " &aключей (&f" + getCaseTitle(cid) + "&a) игроку &f" + args[1]));
                Player online = Bukkit.getPlayerExact(args[1]);
                if (online != null) {
                    online.sendMessage(color("&#FFB700[Кейсы] &fВам начислено &#FFD700+" + amount + " &fключей от " + getCaseTitle(cid)));
                }
                return true;
            }
        }
        return true;
    }

    private void openCasesMenu(Player p) {
        Inventory inv = Bukkit.createInventory(null, 27, MENU_TITLE);
        ItemStack glass = makeBtn(Material.BLACK_STAINED_GLASS_PANE, " ", new String[0], null);
        for (int i = 0; i < 27; i++) inv.setItem(i, glass);

        inv.setItem(11, buildCaseIcon(p, "freedk", Material.CHEST, new String[]{
                "&7Бесплатный донат-кейс с базовыми",
                "&7и средними привилегиями сервера:",
                "",
                "&fВозможный дроп:",
                " &8▪ &f\uE001 &7— &a45%",
                " &8▪ &f\uE002 &7— &e28%",
" &8▪ &f\uE003 &7— &617%",
" &8▪ &f\uE004 &7— &c10%"
}));
inv.setItem(12, buildCaseIcon(p, "platdk", Material.ENDER_CHEST, new String[]{
"&7Премиальный донат-кейс с высокими",
"&7привилегиями и крутыми правами:",
"",
"&fВозможный дроп:",
" &8▪ &f\uE005 &7— &a45%",
" &8▪ &f\uE006 &7— &e28%",
" &8▪ &f\uE007 &7— &617%",
" &8▪ &f\uE008 &7— &c10%"
}));
inv.setItem(13, buildCaseIcon(p, "nosmiki", Material.GOLD_BLOCK, new String[]{
"&7Валютный кейс с шансом выбить",
"&7крупную сумму донат-валюты:",
"",
"&fВозможный дроп:",
" &8▪ &#FFD700500 — 2 500 ✪ &7(Часто)",
" &8▪ &#FFAA005 000 — 10 000 ✪ &7(Редко)",
" &8▪ &#FF3B3B15 000 ✪ &7(Джекпот!)"
}));
inv.setItem(14, buildCaseIcon(p, "allornothing", Material.RED_SHULKER_BOX, new String[]{
"&7Рисковый кейс на удачу!",
"&7Либо ты забираешь крутой донат,",
"&7либо остаёшься ни с чем:",
"",
"&fВозможный дроп:",
" &8▪ &#FF3B3B&lDOWNER (30 дней) &7— &a25%",
" &8▪ &7Игрок (Ничего) &7— &c75%"
}));
inv.setItem(15, buildCaseIcon(p, "allitems", Material.DIAMOND_BLOCK, new String[]{
"&7Богатый ресурсный кейс с рудами,",
"&7тотемами и редкими предметами:",
"",
"&fВозможный дроп:",
" &8▪ &#55FFFFАлмазы x32 &8/ &#55FF55Изумруды x32",
" &8▪ &#AA55FFНезерит x4 &8/ &#FFD700Яблоки x12",
" &8▪ &#FFFF55Тотем &8/ &#FF55FFЧар-яблоки &8/ &#FF3B3BЗвезда Незера"
}));
p.openInventory(inv);
}
private ItemStack buildCaseIcon(Player p, String cid, Material mat, String[] desc) {
    int keys = getKeys(p.getName(), cid);
    String[] lore = new String[desc.length + 6];
    lore[0] = "";
    for (int i = 0; i < desc.length; i++) lore[i + 1] = color(desc[i]);
    lore[desc.length + 1] = "";
    lore[desc.length + 2] = color("&#FFB700╔════════════════════════════╗");
    lore[desc.length + 3] = color("&#FFD700║ &fВаших ключей: &#55FF55&l" + keys + " шт.");
    lore[desc.length + 4] = color("&#FFB700╚════════════════════════════╝");
    lore[desc.length + 5] = keys > 0 ? color("&a▶ Нажмите, чтобы открыть кейс!") : color("&c✖ У вас нет ключей от этого кейса");
    return makeBtn(mat, getCaseTitle(cid), lore, cid);
}
@EventHandler
public void onBlockInteract(PlayerInteractEvent e) {
if (e.getHand() != EquipmentSlot.HAND || e.getClickedBlock() == null) return;
if (e.getAction() != Action.RIGHT_CLICK_BLOCK && e.getAction() != Action.LEFT_CLICK_BLOCK) return;
String key = locToString(e.getClickedBlock().getLocation());
if (!getSavedBlocks().contains(key)) return;
e.setCancelled(true);
if (busyBlocks.contains(key)) {
e.getPlayer().sendMessage(color("&cЭтот кейс сейчас открывается, подождите пару секунд!"));
return;
}
lastBlock.put(e.getPlayer().getUniqueId(), e.getClickedBlock().getLocation().clone());
openCasesMenu(e.getPlayer());
}
@EventHandler
public void onInvClick(InventoryClickEvent e) {
if (!(e.getWhoClicked() instanceof Player p)) return;
String title = e.getView().getTitle();
if (!title.equals(MENU_TITLE) && !title.equals(SPIN_TITLE)) return;
e.setCancelled(true);
if (title.equals(SPIN_TITLE) || e.getCurrentItem() == null || !e.getCurrentItem().hasItemMeta()) return;
String cid = e.getCurrentItem().getItemMeta().getPersistentDataContainer().get(caseKey, PersistentDataType.STRING);
if (cid == null || !caseRewards.containsKey(cid) || spinningPlayers.contains(p.getUniqueId())) return;
int keys = getKeys(p.getName(), cid);
if (keys <= 0) {
p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_NO, 1f, 1f);
p.sendMessage(color("&cУ вас нет ключей от " + getCaseTitle(cid) + "&c!"));
return;
}
Location bLoc = lastBlock.get(p.getUniqueId());
if (bLoc != null && bLoc.getWorld() != null && getSavedBlocks().contains(locToString(bLoc))) {
if (busyBlocks.contains(locToString(bLoc))) {
p.sendMessage(color("&cЭтот кейс сейчас занят, подождите!"));
return;
}
setKeys(p.getName(), cid, keys - 1);
p.closeInventory();
startShulkerPaperAnimation(p, cid, bLoc);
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
private void startShulkerPaperAnimation(Player p, String cid, Location bLoc) {
String bKey = locToString(bLoc);
busyBlocks.add(bKey);
spinningPlayers.add(p.getUniqueId());
Reward[] pool = caseRewards.get(cid);
Reward winner = pickWeighted(pool);
World w = bLoc.getWorld();
if (bLoc.getBlock().getState() instanceof Lidded lidded) lidded.open();
Location center = bLoc.clone().add(0.5, 0.75, 0.5);
w.playSound(center, Sound.BLOCK_SHULKER_BOX_OPEN, 1.2f, 1f);
w.spawnParticle(Particle.CLOUD, center, 20, 0.25, 0.15, 0.25, 0.03);
ItemDisplay paper = w.spawn(center, ItemDisplay.class, el -> {
el.setItemStack(new ItemStack(Material.PAPER));
el.setBillboard(Display.Billboard.CENTER);
});
TextDisplay text = w.spawn(center.clone().add(0, 0.55, 0), TextDisplay.class, el -> {
el.setText(color("&#FFD700&l???"));
el.setBillboard(Display.Billboard.CENTER);
});
new BukkitRunnable() {
int tick = 0;
@Override
public void run() {
if (tick <= 40) {
double prog = tick / 40.0;
Location cur = center.clone().add(0, Math.sin(prog * (Math.PI / 2)) * 1.45, 0);
paper.teleport(cur);
text.teleport(cur.clone().add(0, 0.55, 0));
paper.setTransformation(new Transformation(
new Vector3f(),
new Quaternionf().rotateY((float) (tick * 0.35)),
new Vector3f(0.85f),
new Quaternionf()
));
if (tick % 3 == 0) {
Reward fake = pool[ThreadLocalRandom.current().nextInt(pool.length)];
text.setText(color(fake.display()));
w.playSound(cur, Sound.UI_BUTTON_CLICK, 0.6f, 0.8f + (float) prog * 0.8f);
}
double px = Math.cos(tick * 0.45) * 0.55;
double pz = Math.sin(tick * 0.45) * 0.55;
w.spawnParticle(Particle.END_ROD, cur.clone().add(px, 0, pz), 1, 0, 0, 0, 0);
w.spawnParticle(Particle.FLAME, cur.clone().add(-px, 0, -pz), 1, 0, 0, 0, 0);
} else if (tick == 41) {
Location top = center.clone().add(0, 1.45, 0);
text.setText(color("&#FFB700&lВыпало:\n" + winner.display()));
paper.setTransformation(new Transformation(
new Vector3f(),
new Quaternionf(),
new Vector3f(1.1f),
new Quaternionf()
));
w.spawnParticle(Particle.EXPLOSION_EMITTER, top, 1, 0, 0, 0, 0);
w.spawnParticle(Particle.TOTEM_OF_UNDYING, top, 40, 0.4, 0.4, 0.4, 0.25);
w.spawnParticle(Particle.FIREWORK, top, 25, 0.3, 0.3, 0.3, 0.15);
w.playSound(top, Sound.ENTITY_GENERIC_EXPLODE, 0.9f, 1.2f);
w.playSound(top, Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.2f);
if (p.isOnline()) giveRewardLocal(p, cid, winner);
} else if (tick < 85) {
Location top = center.clone().add(0, 1.45 + Math.sin((tick - 41) * 0.2) * 0.08, 0);
paper.teleport(top);
text.teleport(top.clone().add(0, 0.55, 0));
} else {
paper.remove();
text.remove();
if (bLoc.getBlock().getState() instanceof Lidded lidded) lidded.close();
w.playSound(center, Sound.BLOCK_SHULKER_BOX_CLOSE, 1f, 1f);
busyBlocks.remove(bKey);
spinningPlayers.remove(p.getUniqueId());
cancel();
}
tick++;
}
}.runTaskTimer(this, 0L, 1L);
}
private void startGuiRoulette(Player p, String cid) {
Reward[] pool = caseRewards.get(cid);
Reward winner = pickWeighted(pool);
Reward[] tape = new Reward[45];
for (int i = 0; i < 45; i++) {
tape[i] = (i == 38) ? winner : pool[ThreadLocalRandom.current().nextInt(pool.length)];
}
Inventory inv = Bukkit.createInventory(null, 27, SPIN_TITLE);
ItemStack frame = makeBtn(Material.ORANGE_STAINED_GLASS_PANE, " ", new String[0], null);
for (int i = 0; i < 27; i++) if (i < 10 || i > 16) inv.setItem(i, frame);
inv.setItem(4, makeBtn(Material.LIME_STAINED_GLASS_PANE, "&#55FF55&l▼ ВАШ ПРИЗ ▼", new String[0], null));
inv.setItem(22, makeBtn(Material.LIME_STAINED_GLASS_PANE, "&#55FF55&l▲ ВАШ ПРИЗ ▲", new String[0], null));
spinningPlayers.add(p.getUniqueId());
p.openInventory(inv);
new BukkitRunnable() {
int step = 0, wait = 0;
@Override
public void run() {
if (!p.isOnline()) {
spinningPlayers.remove(p.getUniqueId());
giveRewardLocal(p, cid, winner);
cancel();
return;
}
if (wait > 0) {
wait--;
return;
}
if (step <= 35) {
for (int i = 0; i < 7; i++) {
Reward r = tape[step + i];
inv.setItem(10 + i, makeBtn(r.icon(), color(r.display()), new String[0], null));
}
p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.7f, 0.9f + (step / 40f));
wait = step > 28 ? 4 : (step > 22 ? 2 : (step > 15 ? 1 : 0));
step++;
} else {
spinningPlayers.remove(p.getUniqueId());
p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 1f, 1.3f);
giveRewardLocal(p, cid, winner);
Bukkit.getScheduler().runTaskLater(NosmiCases.this, () -> {
if (p.isOnline() && p.getOpenInventory().getTitle().equals(SPIN_TITLE)) p.closeInventory();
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
Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "nosmiki give " + p.getName() + " " + reward.value());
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
p.getInventory().addItem(new ItemStack(mat, reward.amount()))
.values().forEach(rem -> p.getWorld().dropItemNaturally(p.getLocation(), rem));
}
p.sendMessage("");
p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
p.sendMessage(color("&#FFD700║  &fВаш выигрыш: " + rDisplay));
p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
p.sendMessage("");
return;
}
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
if (reward.type().equals("timedrank")) {
String[] parts = reward.value().split(":");
String rank = parts[0];
String time = parts.length > 1 ? parts[1] : "2592000";
Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rp settimedrank " + p.getName() + " " + rank + " " + time);
} else {
Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "rp setrank " + p.getName() + " " + reward.value());
}
p.sendMessage("");
p.sendMessage(color("&#FFB700╔══════════════════════════════════════╗"));
p.sendMessage(color("&#FFD700║  &fВы открыли: " + cTitle));
p.sendMessage(color("&#FFD700║  &fВы выиграли привилегию: " + rDisplay + "&f!"));
p.sendMessage(color("&#FFB700╚══════════════════════════════════════╝"));
p.sendMessage("");
}
private int getPlayerRankWeight(Player p) {
if (p.isOp()) return 999;
int max = 10;
if (perms != null) {
String primary = perms.getPrimaryGroup(p);
if (primary != null) max = Math.max(max, RANK_WEIGHTS.getOrDefault(primary.toLowerCase(Locale.ROOT), 10));
for (String g : perms.getPlayerGroups(p)) max = Math.max(max, RANK_WEIGHTS.getOrDefault(g.toLowerCase(Locale.ROOT), 10));
}
return max;
}
private Reward pickWeighted(Reward[] list) {
int total = 0;
for (Reward r : list) total += Math.max(1, r.chance());
int roll = ThreadLocalRandom.current().nextInt(total);
int cur = 0;
for (Reward r : list) {
cur += Math.max(1, r.chance());
if (roll < cur) return r;
}
return list[0];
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
var list = new ArrayList(dataConfig.getStringList("blocks"));
if (dataConfig.contains("block.world")) {
String old = dataConfig.getString("block.world") + ":"
+ dataConfig.getInt("block.x") + ":"
+ dataConfig.getInt("block.y") + ":"
+ dataConfig.getInt("block.z");
if (!list.contains(old)) list.add(old);
dataConfig.set("block", null);
dataConfig.set("blocks", list);
saveData();
}
return list;
}
private String locToString(Location l) {
return l.getWorld().getName() + ":" + l.getBlockX() + ":" + l.getBlockY() + ":" + l.getBlockZ();
}
private int getKeys(String name, String cid) {
return dataConfig.getInt("keys." + name.toLowerCase(Locale.ROOT) + "." + cid, 0);
}
private void setKeys(String name, String cid, int val) {
dataConfig.set("keys." + name.toLowerCase(Locale.ROOT) + "." + cid, Math.max(0, val));
saveData();
}
private ItemStack makeBtn(Material mat, String name, String[] lore, String cid) {
ItemStack is = new ItemStack(mat);
ItemMeta meta = is.getItemMeta();
if (meta != null) {
meta.setDisplayName(name);
if (lore.length > 0) meta.setLore(Arrays.asList(lore));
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
if (dataFile != null) {
try { dataConfig.save(dataFile); } catch (IOException ignored) {}
}
}
@Override
public List onTabComplete(CommandSender sender, Command cmd, String alias, String[] args) {
if (!sender.hasPermission("nosmicases.admin")) return List.of();
if (args.length == 1) return List.of("give", "setblock", "delblock");
if (args.length == 2 && args[0].equalsIgnoreCase("give")) return null;
if (args.length == 3 && args[0].equalsIgnoreCase("give")) return List.of("freedk", "platdk", "nosmiki", "allornothing", "allitems");
if (args.length == 4 && args[0].equalsIgnoreCase("give")) return List.of("1", "3", "5", "10");
return List.of();
}
private String color(String text) {
Matcher m = HEX.matcher(text);
StringBuffer sb = new StringBuffer();
while (m.find()) m.appendReplacement(sb, ChatColor.of("#" + m.group(1)).toString());
return ChatColor.translateAlternateColorCodes('&', m.appendTail(sb).toString());
}
}
