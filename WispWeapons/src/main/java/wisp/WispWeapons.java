package wisp;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.*;
import org.bukkit.attribute.*;
import org.bukkit.command.*;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.*;
import org.bukkit.event.player.*;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.inventory.*;
import org.bukkit.inventory.meta.*;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.*;

public final class WispWeapons extends JavaPlugin implements Listener {
    private final Map<String, ItemStack> items = new LinkedHashMap<>();
    private final Map<String, Long> cooldowns = new HashMap<>();
    private final Set<UUID> frozen = new HashSet<>(), hidden = new HashSet<>(), dilating = new HashSet<>();
    private final Map<UUID, UUID> marks = new HashMap<>();
    private final Map<UUID, Integer> page = new HashMap<>(), preset = new HashMap<>(), tracking = new HashMap<>();
    private NamespacedKey idKey, ownerKey;

    private static final String[] BOOK = {"CREEPER", "PIGLIN_BRUTE", "ENDERMAN", "ELDER_GUARDIAN", "RAVAGER", "WITHER", "WARDEN", "RUPTURE"};
    private static final String[] BOOK2 = {"VINDICATOR", "BREEZE", "NAUTILUS", "SCRAM"};

    @Override public void onEnable() {
        idKey = new NamespacedKey(this, "id");
        ownerKey = new NamespacedKey(this, "owner");
        register();
        getServer().getPluginManager().registerEvents(this, this);
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 20L, 20L);
    }

    @Override public void onDisable() {
        for (Player p : Bukkit.getOnlinePlayers()) { clearScale(p); show(p); }
    }

    private void add(String id, Material m, String name, String lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(Component.text(name, NamedTextColor.LIGHT_PURPLE));
        meta.lore(List.of(Component.text(lore, NamedTextColor.GRAY)));
        meta.getPersistentDataContainer().set(idKey, PersistentDataType.STRING, id);
        it.setItemMeta(meta);
        items.put(id, it);
    }

    private void enchant(String id, Enchantment e, int level) {
        items.get(id).addUnsafeEnchantment(e, level);
    }

    private void register() {
        add("maelstrom", Material.TRIDENT, "Maelstrom", "Throw to grapple or pull");
        add("snorlax", Material.SNOWBALL, "Snorlax", "Freezes until damaged");
        add("ironguard", Material.IRON_SWORD, "Iron Guard", "Resistance IV");
        add("diamondgale", Material.DIAMOND_SWORD, "Diamond Gale", "Speed III");
        add("netheritefury", Material.NETHERITE_SWORD, "Netherite Fury", "Strength II");
        add("book", Material.BOOK, "Book o' Knowledge", "Sneak-click: choose. Click: cast");
        add("book2", Material.ENCHANTED_BOOK, "Second Gen Book", "Sneak-click: choose. Click: cast");
        add("restrictor", Material.BLAZE_ROD, "Restrictor", "Hit to ban their held item");
        add("restrictor2", Material.BREEZE_ROD, "Upgraded Restrictor", "No cooldown");
        add("thing1", Material.RED_DYE, "Thing One", "Right-click: go to Thing Two");
        add("thing2", Material.BLUE_DYE, "Thing Two", "Right-click: go to Thing One");
        add("division", Material.FISHING_ROD, "Division", "Hit to mark, cast to swap");
        add("egg", Material.DRAGON_EGG, "Dragon Egg", "Right-click: change scaling");
        add("dilation", Material.CLOCK, "Dilation", "Slows everyone nearby");
        add("port", Material.WITHER_ROSE, "Port", "Hit to banish");
        add("ticket", Material.PAPER, "One Way Ticket", "Click: enter/leave. Hit: send/return");
        add("finder", Material.COMPASS, "Player Finder", "Right-click: next target");
        add("tpbutton", Material.STONE_BUTTON, "TP Button", "Pull nearest player to you");
        add("levbutton", Material.OAK_BUTTON, "Levitation Button", "Levitate nearest player");
        add("resistance", Material.SPLASH_POTION, "Resistance Potion", "Resistance 99");
        add("luck", Material.SPLASH_POTION, "Luck Potion", "Luck");
        add("index", Material.BLACK_BUNDLE, "Index", "Hit to scramble their hotbar");
        add("silhouette", Material.CHAINMAIL_CHESTPLATE, "Silhouette", "Wear to vanish");
        add("portalwand", Material.END_ROD, "Portal Wand", "Random teleport");

        enchant("maelstrom", Enchantment.SHARPNESS, 5);
        enchant("maelstrom", Enchantment.LOYALTY, 4);
        for (String s : List.of("ironguard", "diamondgale", "netheritefury")) {
            enchant(s, Enchantment.SHARPNESS, 5);
            enchant(s, Enchantment.LOOTING, 3);
            enchant(s, Enchantment.SWEEPING_EDGE, 3);
        }
        for (String s : List.of("maelstrom", "ironguard", "diamondgale", "netheritefury", "division", "silhouette")) {
            enchant(s, Enchantment.UNBREAKING, 3);
            enchant(s, Enchantment.MENDING, 1);
        }
        potion("resistance", new PotionEffect(PotionEffectType.RESISTANCE, 600, 98));
        potion("luck", new PotionEffect(PotionEffectType.LUCK, 6000, 0));
    }

    private void potion(String id, PotionEffect e) {
        PotionMeta m = (PotionMeta) items.get(id).getItemMeta();
        m.addCustomEffect(e, true);
        items.get(id).setItemMeta(m);
    }

    private String id(ItemStack it) {
        if (it == null || !it.hasItemMeta()) return "";
        String s = it.getItemMeta().getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
        return s == null ? "" : s;
    }

    private boolean has(Player p, String id) {
        for (ItemStack it : p.getInventory().getContents()) if (id(it).equals(id)) return true;
        return false;
    }

    private boolean ready(Player p, String key, int seconds) {
        long now = System.currentTimeMillis();
        long until = cooldowns.getOrDefault(p.getUniqueId() + key, 0L);
        if (now < until) { msg(p, "Cooldown: " + ((until - now) / 1000 + 1) + "s"); return false; }
        cooldowns.put(p.getUniqueId() + key, now + seconds * 1000L);
        return true;
    }

    private void msg(Player p, String s) { p.sendActionBar(Component.text(s, NamedTextColor.AQUA)); }

    private Player nearest(Player p, double range) {
        return p.getWorld().getPlayers().stream()
            .filter(o -> o != p && o.getGameMode() != GameMode.SPECTATOR && !hidden.contains(o.getUniqueId()))
            .filter(o -> o.getLocation().distance(p.getLocation()) <= range)
            .min(Comparator.comparingDouble(o -> o.getLocation().distanceSquared(p.getLocation()))).orElse(null);
    }

    private Player holderOf(String id, Player except) {
        for (Player o : Bukkit.getOnlinePlayers()) if (o != except && has(o, id)) return o;
        return null;
    }

    private void effect(Player p, PotionEffectType t, int level) {
        p.addPotionEffect(new PotionEffect(t, 40, level - 1, true, false));
    }

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            switch (id(p.getInventory().getItemInMainHand())) {
                case "ironguard" -> effect(p, PotionEffectType.RESISTANCE, 4);
                case "diamondgale" -> effect(p, PotionEffectType.SPEED, 3);
                case "netheritefury" -> effect(p, PotionEffectType.STRENGTH, 2);
                default -> { }
            }
            if (has(p, "thing1")) {
                Player o = holderOf("thing2", p);
                if (o != null) {
                    for (PotionEffect e : p.getActivePotionEffects()) share(o, e);
                    for (PotionEffect e : o.getActivePotionEffects()) share(p, e);
                }
            }
            applyScale(p);
            silhouette(p);
            if (has(p, "finder") && tracking.containsKey(p.getUniqueId())) {
                List<Player> others = others(p);
                if (!others.isEmpty()) {
                    Player t = others.get(tracking.get(p.getUniqueId()) % others.size());
                    if (t.getWorld() == p.getWorld()) {
                        p.setCompassTarget(t.getLocation());
                        if (id(p.getInventory().getItemInMainHand()).equals("finder"))
                            msg(p, t.getName() + ": " + (int) p.getLocation().distance(t.getLocation()) + " blocks");
                    }
                }
            }
        }
    }

    private void share(Player to, PotionEffect e) {
        // only share longer effects, so the pair cannot refresh each other forever
        if (e.getDuration() > 100 && !to.hasPotionEffect(e.getType())) to.addPotionEffect(e);
    }

    private List<Player> others(Player p) {
        List<Player> l = new ArrayList<>(Bukkit.getOnlinePlayers());
        l.remove(p);
        l.removeIf(o -> hidden.contains(o.getUniqueId()));
        return l;
    }

    private void modify(Player p, Attribute a, String name, double amount) {
        AttributeInstance i = p.getAttribute(a);
        if (i == null) return;
        NamespacedKey k = new NamespacedKey(this, name);
        AttributeModifier old = i.getModifier(k);
        if (old != null && old.getAmount() == amount) return;
        if (old != null) i.removeModifier(k);
        if (amount != 0) i.addTransientModifier(new AttributeModifier(k, amount, AttributeModifier.Operation.ADD_NUMBER));
    }

    private void applyScale(Player p) {
        int n = has(p, "egg") ? preset.getOrDefault(p.getUniqueId(), 0) : 0;
        modify(p, Attribute.MAX_HEALTH, "hp", n == 1 ? 20 : 0);
        modify(p, Attribute.ATTACK_DAMAGE, "dmg", n == 2 ? 6 : 0);
        modify(p, Attribute.SCALE, "size", n == 3 ? -0.5 : 0);
    }

    private void clearScale(Player p) {
        modify(p, Attribute.MAX_HEALTH, "hp", 0);
        modify(p, Attribute.ATTACK_DAMAGE, "dmg", 0);
        modify(p, Attribute.SCALE, "size", 0);
    }

    private void silhouette(Player p) {
        ItemStack chest = p.getInventory().getChestplate();
        boolean on = id(chest).equals("silhouette")
            && System.currentTimeMillis() >= cooldowns.getOrDefault(p.getUniqueId() + "vanish", 0L);
        if (!on) { show(p); return; }
        hidden.add(p.getUniqueId());
        for (Player o : Bukkit.getOnlinePlayers()) if (o != p) o.hidePlayer(this, p);
        org.bukkit.inventory.meta.Damageable m = (org.bukkit.inventory.meta.Damageable) chest.getItemMeta();
        m.setDamage(m.getDamage() + 1);
        chest.setItemMeta(m);
        p.getInventory().setChestplate(m.getDamage() >= chest.getType().getMaxDurability() ? null : chest);
    }

    private void show(Player p) {
        if (hidden.remove(p.getUniqueId())) for (Player o : Bukkit.getOnlinePlayers()) o.showPlayer(this, p);
    }

    private World voidWorld(String name) {
        World w = Bukkit.getWorld(name);
        if (w == null) w = new WorldCreator(name).generator(new ChunkGenerator() { }).createWorld();
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) w.getBlockAt(x, 99, z).setType(Material.OBSIDIAN);
        return w;
    }

    private void banish(Player t, String world) {
        getConfig().set("return." + t.getUniqueId(), t.getLocation());
        saveConfig();
        t.teleport(new Location(voidWorld(world), 0.5, 100, 0.5));
    }

    private boolean free(Player t) {
        Location back = getConfig().getLocation("return." + t.getUniqueId());
        if (back == null) return false;
        t.teleport(back);
        getConfig().set("return." + t.getUniqueId(), null);
        saveConfig();
        return true;
    }

    private boolean away(Player p) { return p.getWorld().getName().startsWith("wisp_"); }

    @EventHandler public void onClick(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || !e.getAction().isRightClick()) return;
        Player p = e.getPlayer();
        String id = id(e.getItem());
        if (id.isEmpty()) return;
        if (restricted(p, e.getItem())) { e.setCancelled(true); return; }
        switch (id) {
            case "book", "book2" -> { e.setCancelled(true); book(p, id.equals("book") ? BOOK : BOOK2, id); }
            case "thing1", "thing2" -> {
                e.setCancelled(true);
                Player o = holderOf(id.equals("thing1") ? "thing2" : "thing1", p);
                if (o != null && ready(p, "thing", 30)) p.teleport(o);
            }
            case "egg" -> {
                e.setCancelled(true);
                int n = (preset.getOrDefault(p.getUniqueId(), 0) + 1) % 4;
                preset.put(p.getUniqueId(), n);
                msg(p, new String[]{"Off", "+10 hearts", "+6 damage", "Half size"}[n]);
                applyScale(p);
            }
            case "dilation" -> { e.setCancelled(true); if (ready(p, "dilation", 90)) dilate(p); }
            case "ticket" -> {
                e.setCancelled(true);
                if (away(p)) free(p); else banish(p, "wisp_infinite");
            }
            case "finder" -> { e.setCancelled(true); tracking.merge(p.getUniqueId(), 1, Integer::sum); }
            case "tpbutton", "levbutton" -> {
                e.setCancelled(true);
                Player t = nearest(p, 32);
                if (t != null && ready(p, id, 60)) {
                    if (id.equals("tpbutton")) t.teleport(p);
                    else t.addPotionEffect(new PotionEffect(PotionEffectType.LEVITATION, 100, 2));
                }
            }
            case "portalwand" -> {
                e.setCancelled(true);
                if (away(p) || !ready(p, "wand", 120)) return;
                World w = Bukkit.getWorlds().get(0);
                int x = ThreadLocalRandom.current().nextInt(-2000, 2001);
                int z = ThreadLocalRandom.current().nextInt(-2000, 2001);
                p.teleport(new Location(w, x + 0.5, w.getHighestBlockYAt(x, z) + 1, z + 0.5));
                p.addPotionEffect(new PotionEffect(PotionEffectType.RESISTANCE, 100, 4));
            }
            default -> { }
        }
    }

    private void book(Player p, String[] spells, String key) {
        int i = page.getOrDefault(p.getUniqueId(), 0);
        if (p.isSneaking()) {
            page.put(p.getUniqueId(), ++i);
            msg(p, spells[i % spells.length]);
            return;
        }
        String s = spells[i % spells.length];
        int cost = s.equals("WARDEN") || s.equals("WITHER") ? 30 : 5;
        if (p.getLevel() < cost) { msg(p, "Need " + cost + " levels"); return; }
        if (!ready(p, key, 10)) return;
        p.setLevel(p.getLevel() - cost);
        if (s.equals("RUPTURE") || s.equals("SCRAM")) {
            for (Entity en : p.getNearbyEntities(8, 5, 8)) {
                if (!(en instanceof LivingEntity l)) continue;
                if (s.equals("RUPTURE")) l.damage(12, p);
                org.bukkit.util.Vector v = l.getLocation().toVector().subtract(p.getLocation().toVector());
                if (v.lengthSquared() > 0) l.setVelocity(v.normalize().multiply(1.5).setY(0.6));
            }
            p.getWorld().spawnParticle(Particle.EXPLOSION, p.getLocation(), 20, 4, 1, 4);
            return;
        }
        Entity mob = p.getWorld().spawnEntity(p.getLocation().add(p.getLocation().getDirection().setY(0).multiply(3)), EntityType.valueOf(s));
        mob.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, p.getUniqueId().toString());
    }

    private void dilate(Player p) {
        dilating.add(p.getUniqueId());
        final int[] n = {0};
        Bukkit.getScheduler().runTaskTimer(this, task -> {
            if (++n[0] > 20 || !p.isOnline()) { dilating.remove(p.getUniqueId()); task.cancel(); return; }
            for (int a = 0; a < 360; a += 15) {
                double r = Math.toRadians(a);
                p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(5 * Math.cos(r), 1, 5 * Math.sin(r)), 1,
                    new Particle.DustOptions(Color.BLACK, 1.5f));
            }
            for (Entity en : p.getNearbyEntities(5, 5, 5))
                if (en instanceof LivingEntity l) l.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20, 4));
        }, 0L, 10L);
    }

    private boolean restricted(Player p, ItemStack it) {
        if (it == null || !getConfig().getStringList("banned." + p.getUniqueId()).contains(key(it))) return false;
        msg(p, "That item is restricted");
        return true;
    }

    private String key(ItemStack it) { return id(it).isEmpty() ? it.getType().name() : id(it); }

    @EventHandler(ignoreCancelled = true) public void onDamage(EntityDamageByEntityEvent e) {
        if (!(e.getDamager() instanceof Player p)) return;
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (restricted(p, hand)) { e.setCancelled(true); return; }
        String id = id(hand);
        if (id.equals("division")) { marks.put(p.getUniqueId(), e.getEntity().getUniqueId()); msg(p, "Marked"); }
        if (!(e.getEntity() instanceof Player t)) return;
        switch (id) {
            case "restrictor", "restrictor2" -> {
                ItemStack target = t.getInventory().getItemInMainHand();
                if (target.getType().isAir() || (id.equals("restrictor") && !ready(p, "restrict", 60))) return;
                List<String> banned = getConfig().getStringList("banned." + t.getUniqueId());
                if (!banned.contains(key(target))) banned.add(key(target));
                getConfig().set("banned." + t.getUniqueId(), banned);
                List<String> victims = getConfig().getStringList("victims." + p.getUniqueId());
                if (!victims.contains(t.getUniqueId().toString())) {
                    victims.add(t.getUniqueId().toString());
                    getConfig().set("victims." + p.getUniqueId(), victims);
                    if (victims.size() == 20) p.getInventory().addItem(items.get("restrictor2").clone())
                        .values().forEach(x -> p.getWorld().dropItem(p.getLocation(), x));
                }
                saveConfig();
                msg(t, "An item was restricted");
            }
            case "port" -> { if (!away(t) && ready(p, "port", 10800)) banish(t, "wisp_void"); }
            case "ticket" -> { if (away(t)) free(t); else if (ready(p, "send", 60)) banish(t, "wisp_infinite"); }
            case "index" -> {
                if (!ready(p, "index", 60)) return;
                List<ItemStack> bar = new ArrayList<>();
                for (int i = 0; i < 9; i++) bar.add(t.getInventory().getItem(i));
                Collections.shuffle(bar);
                for (int i = 0; i < 9; i++) t.getInventory().setItem(i, bar.get(i));
            }
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true) public void onAnyDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (dilating.contains(p.getUniqueId())) { e.setCancelled(true); return; }
        if (!(e instanceof EntityDamageByEntityEvent by && by.getDamager() instanceof Snowball)) frozen.remove(p.getUniqueId());
        if (hidden.contains(p.getUniqueId())) {
            cooldowns.put(p.getUniqueId() + "vanish", System.currentTimeMillis() + 10000);
            show(p);
        }
        if (e.getFinalDamage() < p.getHealth()) return;
        String other = has(p, "thing1") ? "thing2" : has(p, "thing2") ? "thing1" : null;
        Player o = other == null ? null : holderOf(other, p);
        if (o != null && o.getHealth() > 6 && ready(p, "save", 120)) { e.setCancelled(true); p.setHealth(4); }
    }

    @EventHandler public void onLaunch(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Player p && e.getEntity() instanceof Trident t
            && restricted(p, t.getItemStack())) e.setCancelled(true);
    }

    @EventHandler public void onHit(ProjectileHitEvent e) {
        if (!(e.getEntity().getShooter() instanceof Player p)) return;
        Entity hit = e.getHitEntity();
        if (e.getEntity() instanceof Snowball s && id(s.getItem()).equals("snorlax") && hit instanceof Player t) {
            UUID u = t.getUniqueId();
            Bukkit.getScheduler().runTask(this, () -> { frozen.add(u); });
        }
        if (e.getEntity() instanceof Trident t && id(t.getItemStack()).equals("maelstrom")) {
            if (hit instanceof LivingEntity l)
                l.setVelocity(p.getLocation().toVector().subtract(l.getLocation().toVector()).multiply(0.25).setY(0.5));
            else if (e.getHitBlock() != null && t.getWorld() == p.getWorld()) {
                org.bukkit.util.Vector v = t.getLocation().toVector().subtract(p.getLocation().toVector()).multiply(0.2);
                if (v.length() > 3) v.normalize().multiply(3);
                p.setVelocity(v.setY(v.getY() + 0.4));
                p.setFallDistance(0);
            }
        }
    }

    @EventHandler public void onFish(PlayerFishEvent e) {
        Player p = e.getPlayer();
        if (e.getState() != PlayerFishEvent.State.FISHING || !id(p.getInventory().getItemInMainHand()).equals("division")) return;
        UUID u = marks.get(p.getUniqueId());
        Entity t = u == null ? null : Bukkit.getEntity(u);
        if (t == null || !t.isValid() || t.getWorld() != p.getWorld() || !ready(p, "division", 15)) return;
        e.setCancelled(true);
        Location a = p.getLocation(), b = t.getLocation();
        p.teleport(b);
        t.teleport(a);
    }

    @EventHandler public void onMove(PlayerMoveEvent e) {
        if (frozen.contains(e.getPlayer().getUniqueId()) && e.hasChangedPosition()) {
            Location to = e.getFrom().clone();
            to.setYaw(e.getTo().getYaw());
            to.setPitch(e.getTo().getPitch());
            e.setTo(to);
        }
    }

    @EventHandler public void onPlace(BlockPlaceEvent e) {
        if (!id(e.getItemInHand()).isEmpty()) e.setCancelled(true);
    }

    @EventHandler public void onTarget(EntityTargetLivingEntityEvent e) {
        String owner = e.getEntity().getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
        if (owner != null && e.getTarget() != null && e.getTarget().getUniqueId().toString().equals(owner)) e.setCancelled(true);
    }

    @EventHandler public void onXp(PlayerExpChangeEvent e) {
        String id = id(e.getPlayer().getInventory().getItemInMainHand());
        if (id.startsWith("book")) e.setAmount(e.getAmount() * 2);
    }

    @EventHandler public void onQuit(PlayerQuitEvent e) {
        clearScale(e.getPlayer());
        show(e.getPlayer());
        frozen.remove(e.getPlayer().getUniqueId());
    }

    @EventHandler public void onJoin(PlayerJoinEvent e) {
        for (UUID u : hidden) {
            Player h = Bukkit.getPlayer(u);
            if (h != null) e.getPlayer().hidePlayer(this, h);
        }
        // load the void worlds after a restart so banished players can be freed
        if (getConfig().contains("return." + e.getPlayer().getUniqueId())) { voidWorld("wisp_void"); voidWorld("wisp_infinite"); }
    }

    @Override public boolean onCommand(CommandSender s, Command c, String label, String[] a) {
        if (a.length == 2 && (a[0].equals("free") || a[0].equals("unrestrict"))) {
            Player t = Bukkit.getPlayerExact(a[1]);
            if (t == null) { s.sendMessage("Player not online"); return true; }
            if (a[0].equals("free")) free(t);
            else { getConfig().set("banned." + t.getUniqueId(), null); saveConfig(); }
            s.sendMessage("Done");
            return true;
        }
        if (!(s instanceof Player p)) return false;
        if (a.length == 2 && a[0].equals("give")) {
            List<String> ids = a[1].equals("all") ? new ArrayList<>(items.keySet()) : List.of(a[1]);
            for (String i : ids) if (items.containsKey(i))
                p.getInventory().addItem(items.get(i).clone()).values().forEach(x -> p.getWorld().dropItem(p.getLocation(), x));
            return true;
        }
        s.sendMessage("Items: all, " + String.join(", ", items.keySet()));
        return false;
    }
}
