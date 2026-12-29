package com.chessmod;

import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.io.IOException;
import java.util.*;

/** Paper server version. Players with the Fabric client mod get the menu; others can use /chess. */
public class ChessPlugin extends JavaPlugin implements Listener {
    static final String CHANNEL = "chessmod:lock";
    static final String[] EMOTES = {"Good luck!", "Nice move!", "Oops...", "Hmm...", "GG!"};
    final List<PaperGame> games = new ArrayList<>();
    private final Map<UUID, int[]> styles = new HashMap<>();
    private record Challenge(UUID from, long expires) {}
    private final Map<UUID, Challenge> challenges = new HashMap<>();

    @Override
    public void onEnable() {
        getDataFolder().mkdirs();
        getServer().getMessenger().registerOutgoingPluginChannel(this, CHANNEL);
        getServer().getPluginManager().registerEvents(this, this);
        getServer().getScheduler().runTaskTimer(this, () -> {
            for (PaperGame g : new ArrayList<>(games)) g.tick();
        }, 1L, 1L);
    }

    @Override
    public void onDisable() {
        for (PaperGame g : new ArrayList<>(games)) g.close();
    }

    int[] style(UUID id) {
        return styles.computeIfAbsent(id, k -> Style.defaults());
    }

    private PaperGame gameOf(UUID id) {
        for (PaperGame g : games) if (g.has(id)) return g;
        return null;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player p)) return true;
        if (args.length == 0) return false;
        PaperGame g = gameOf(p.getUniqueId());
        String arg = args.length > 1 ? args[1] : "";
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "ai" -> {
                int level = arg.equals("hard") ? 2 : arg.equals("medium") ? 1 : 0;
                if (g != null) p.sendMessage("You are already in a game.");
                else begin(p, null, level);
            }
            case "challenge" -> challenge(p, arg);
            case "accept" -> accept(p);
            case "decline" -> {
                Challenge ch = challenges.remove(p.getUniqueId());
                Player from = ch == null ? null : Bukkit.getPlayer(ch.from);
                if (from != null) from.sendMessage(p.getName() + " declined your challenge.");
            }
            case "click" -> { if (g != null) g.click(p); }
            case "view" -> { if (g != null) g.toggleView(p); }
            case "hint" -> { if (g != null) g.hint(p); }
            case "resign" -> { if (g != null) g.forfeit(p.getUniqueId()); }
            case "emote" -> {
                if (g != null && arg.matches("[0-4]")) g.say(p.getUniqueId(), EMOTES[Integer.parseInt(arg)]);
            }
            case "style" -> {
                int[] next = Style.read(arg);
                int[] old = style(p.getUniqueId());
                styles.put(p.getUniqueId(), next);
                boolean changed = !Arrays.equals(old, 0, Style.PROMOTE, next, 0, Style.PROMOTE);
                if (g != null && changed) g.restyle(p.getUniqueId(), next);
            }
            case "rating" -> p.sendMessage(record(p.getUniqueId()));
            default -> { return false; }
        }
        return true;
    }

    private void challenge(Player from, String name) {
        Player to = Bukkit.getPlayerExact(name);
        if (to == null || to.equals(from)) from.sendMessage("Pick another player who is online.");
        else if (gameOf(from.getUniqueId()) != null || gameOf(to.getUniqueId()) != null) from.sendMessage("One of you is already playing.");
        else {
            challenges.put(to.getUniqueId(), new Challenge(from.getUniqueId(), System.currentTimeMillis() + 60_000));
            from.sendMessage("Challenge sent.");
            to.sendMessage(from.getName() + " challenged you to chess! Type /chess accept within 60 seconds.");
        }
    }

    private void accept(Player p) {
        Challenge ch = challenges.remove(p.getUniqueId());
        Player from = ch == null ? null : Bukkit.getPlayer(ch.from);
        if (from == null || System.currentTimeMillis() > ch.expires) p.sendMessage("No active challenge.");
        else if (gameOf(p.getUniqueId()) != null || gameOf(from.getUniqueId()) != null) p.sendMessage("One of you is already playing.");
        else begin(from, p, 0);
    }

    private void begin(Player a, Player b, int level) {
        PaperGame g = new PaperGame(this, a, b, level, style(a.getUniqueId()));
        if (!g.hasRoom()) {
            a.sendMessage("Chess needs open flat ground: about 3 blocks in front of you and 2 wide.");
            if (b != null) b.sendMessage("The challenger needs more open space. Ask them to challenge again.");
            return;
        }
        games.add(g);
        g.start();
    }

    // ---------------- ratings ----------------
    private File ratingsFile() {
        return new File(getDataFolder(), "ratings.yml");
    }

    private int[] stats(UUID id) { // elo, games, wins, losses, draws
        List<Integer> v = YamlConfiguration.loadConfiguration(ratingsFile()).getIntegerList(id.toString());
        return v.size() == 5 ? v.stream().mapToInt(Integer::intValue).toArray() : new int[]{400, 0, 0, 0, 0};
    }

    int rating(UUID id) {
        return stats(id)[0];
    }

    private String record(UUID id) {
        int[] s = stats(id);
        return "Elo " + s[0] + " | games " + s[1] + " | " + s[2] + " wins, " + s[3] + " losses, " + s[4] + " draws";
    }

    int updateRating(UUID id, int opponent, double score) {
        int[] s = stats(id);
        double expected = 1 / (1 + Math.pow(10, (opponent - s[0]) / 400.0));
        int next = Math.max(100, (int) Math.round(s[0] + (s[1] < 20 ? 64 : 32) * (score - expected)));
        int change = next - s[0];
        s[0] = next;
        s[1]++;
        s[score == 1 ? 2 : score == 0 ? 3 : 4]++;
        YamlConfiguration file = YamlConfiguration.loadConfiguration(ratingsFile());
        file.set(id.toString(), Arrays.stream(s).boxed().toList());
        try {
            file.save(ratingsFile());
        } catch (IOException e) {
            getLogger().warning("Could not save ratings: " + e.getMessage());
        }
        return change;
    }

    // ---------------- keeping players seated ----------------
    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (gameOf(e.getPlayer().getUniqueId()) == null) return;
        var from = e.getFrom();
        var to = e.getTo();
        if (from.getX() != to.getX() || from.getZ() != to.getZ() || to.getY() > from.getY()) {
            var held = from.clone();
            held.setYaw(to.getYaw());
            held.setPitch(to.getPitch());
            e.setTo(held);
        }
    }

    /** Lets players without the client mod left-click the board. */
    @EventHandler
    public void onClick(PlayerInteractEvent e) {
        PaperGame g = gameOf(e.getPlayer().getUniqueId());
        if (g == null) return;
        e.setCancelled(true);
        if (e.getAction() == Action.LEFT_CLICK_AIR || e.getAction() == Action.LEFT_CLICK_BLOCK) g.click(e.getPlayer());
    }

    @EventHandler
    public void onBreak(BlockBreakEvent e) {
        if (gameOf(e.getPlayer().getUniqueId()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && gameOf(p.getUniqueId()) != null) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        PaperGame g = gameOf(e.getPlayer().getUniqueId());
        if (g != null) g.forfeit(e.getPlayer().getUniqueId());
        challenges.remove(e.getPlayer().getUniqueId());
    }
}
