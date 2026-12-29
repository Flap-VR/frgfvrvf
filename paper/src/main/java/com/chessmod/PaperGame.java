package com.chessmod;

import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.*;

/**
 * One match: floating board, pieces, opponent and animations.
 * Paper version: display entities are spawned and moved through the Paper API.
 */
public final class PaperGame {
    static final double NEAR = 0.55;       // gap from player to board edge
    private static final int ANIM = 14;
    private static final int[] ELO = {100, 400, 600};
    private static final String[] LEVEL = {"Easy", "Medium", "Hard"};

    private record Seat(UUID id, String name, boolean white, Location home, boolean couldFly) {}

    /** Small immutable vector. */
    private record Vec3(double x, double y, double z) {
        Vec3 add(double a, double b, double c) { return new Vec3(x + a, y + b, z + c); }
        Vec3 lerp(Vec3 o, double t) { return new Vec3(x + (o.x - x) * t, y + (o.y - y) * t, z + (o.z - z) * t); }
    }
    private static final class Piece {
        int id, sq, type;
        boolean white;
    }

    private static int nextGameId = 1;
    private final String tag = "cm" + nextGameId++;
    private final ChessPlugin plugin;
    private final World level;
    private final Map<String, List<Entity>> groups = new HashMap<>();
    private final Chess chess = new Chess();
    private final Random rng = new Random();
    private final Seat host;
    private final Seat guest;             // null against the bot
    private final int bot;                // 0..2, only used when guest == null
    private int[] style;
    private double S;                     // square size in blocks
    private Boolean winner;
    private int emoteTicks = 0;
    private final Vec3 origin;            // host's feet
    private final int fx, fz;             // direction the host faces
    private final Piece[] pieces = new Piece[64];
    private int nextPieceId = 1;

    private final Set<UUID> topView = new HashSet<>();
    private int age = 0;
    private int selected = -1;
    private int hover = -1;
    private int thinkTicks = 0, botWait = 0;
    private Piece moving, movingRook;
    private int moveFrom, rookFrom, moveAge;
    private Piece capturedPiece, promoting;
    private int promoteTo;
    private int endTicks = -1;
    boolean over = false;

    PaperGame(ChessPlugin plugin, Player a, Player b, int bot, int[] style) {
        this.plugin = plugin;
        this.level = a.getWorld();
        this.bot = bot;
        setStyle(style);
        Location at = a.getLocation();
        int quarter = Math.floorMod(Math.round(at.getYaw() / 90f), 4);
        fx = quarter == 1 ? -1 : quarter == 3 ? 1 : 0;
        fz = quarter == 0 ? 1 : quarter == 2 ? -1 : 0;
        origin = new Vec3(Math.floor(at.getX()) + 0.5, at.getY(), Math.floor(at.getZ()) + 0.5);
        boolean hostWhite = b == null || rng.nextBoolean();
        host = seat(a, hostWhite);
        guest = b == null ? null : seat(b, !hostWhite);
    }

    private static Seat seat(Player p, boolean white) {
        return new Seat(p.getUniqueId(), p.getName(), white, p.getLocation(), p.getAllowFlight());
    }

    private void setStyle(int[] v) {
        style = v.clone();
        S = 0.19 * style[Style.SQUARE] / 100.0;
    }

    private double boardUp() {
        return 0.85 * style[Style.HEIGHT] / 100.0;
    }

    /** Where a seated player stands, normally or while looking from above. */
    private Vec3 spot(UUID id) {
        boolean isHost = id.equals(host.id);
        if (!topView.contains(id)) return isHost ? origin : farSpot();
        double middle = NEAR + 4 * S;
        double up = Math.max(0.05, boardUp() + 7.2 * S - 1.62);
        return point(isHost ? middle - 0.12 : middle + 0.12, 0, up);
    }

    void toggleView(Player p) {
        UUID id = p.getUniqueId();
        boolean top = !topView.remove(id);
        if (top) topView.add(id);
        setHovering(p, id, top);
        float facing = id.equals(host.id) ? yaw() : yaw() + 180;
        p.teleport(location(spot(id), facing, top ? 84 : 35));
    }

    private void setHovering(Player p, UUID id, boolean hover) {
        Seat s = id.equals(host.id) ? host : guest;
        p.setAllowFlight(hover || s.couldFly);
        p.setFlying(hover);
        Seat other = s == host ? guest : host;
        Player viewer = other == null ? null : player(other);
        if (viewer != null) { // do not let the floating player block the other side's view
            if (hover) viewer.hidePlayer(plugin, p);
            else viewer.showPlayer(plugin, p);
        }
    }

    private double pieceScale() {
        return S / 0.3 * style[Style.SIZE] / 100.0;
    }

    private Vec3 farSpot() {
        return point(2 * NEAR + 8 * S, 0, 0);
    }

    private float yaw() {
        return fz == 1 ? 0 : fx == -1 ? 90 : fz == -1 ? 180 : 270;
    }

    /** Point that is `depth` blocks in front of the host and `side` blocks to the host's right. */
    private Vec3 point(double depth, double side, double up) {
        return origin.add(fx * depth - fz * side, up, fz * depth + fx * side);
    }

    /** Is there room for the board and both players? */
    boolean hasRoom() {
        for (double d = 0; d <= 2 * NEAR + 8 * S; d += 0.5) {
            for (double s = -4 * S; s <= 4 * S; s += S * 2) {
                for (double up = 0.1; up <= 2.0; up += 0.6) {
                    if (!block(point(d, s, up)).isPassable()) return false;
                }
            }
        }
        for (double d : new double[]{0, 2 * NEAR + 8 * S}) {
            if (block(point(d, 0, -0.5)).isPassable()) return false;
        }
        return true;
    }

    // ---------------- world helpers ----------------
    private Location location(Vec3 v, float yaw, float pitch) {
        return new Location(level, v.x, v.y, v.z, yaw, pitch);
    }

    private org.bukkit.block.Block block(Vec3 v) {
        return location(v, 0, 0).getBlock();
    }

    private void track(Entity e, String... keys) {
        e.setPersistent(false);
        e.addScoreboardTag("chessmod");
        for (String k : keys) groups.computeIfAbsent(k, x -> new ArrayList<>()).add(e);
    }

    private void kill(String key) {
        List<Entity> list = groups.remove(key);
        if (list != null) list.forEach(Entity::remove);
    }

    private double wave(int sq) {
        double speed = 0.12 * style[Style.SPEED] / 100.0;
        return Math.sin(age * speed + (sq % 8) * 0.7 + (sq / 8) * 0.55) * 0.035 * style[Style.WAVE] / 100.0;
    }

    /** Current top surface of a square, including the float-up and the wave. */
    private Vec3 squarePos(int sq) {
        int file = host.white ? sq % 8 : 7 - sq % 8;
        int rank = host.white ? sq / 8 : 7 - sq / 8;
        double t = Math.min(1, age / 36.0);
        double rise = 1 - Math.pow(1 - t, 3);
        double up = 0.1 + (boardUp() - 0.1) * rise + wave(sq) * rise;
        return point(NEAR + S * (rank + 0.5), S * (file - 3.5), up);
    }

    private void block(Vec3 at, String block, String[] keys, double tx, double ty, double tz, double w, double h, double d) {
        block(at, block, keys, tx, ty, tz, w, h, d, false, -1);
    }

    private void block(Vec3 at, String block, String[] keys, double tx, double ty, double tz, double w, double h, double d,
                       boolean turned, int glow) {
        track(level.spawn(location(at, 0, 0), BlockDisplay.class, e -> {
            e.setBlock(Material.matchMaterial("minecraft:" + block).createBlockData());
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTeleportDuration(4);
            e.setTransformation(new Transformation(
                    new Vector3f((float) tx, (float) ty, (float) tz),
                    new Quaternionf().rotationY(turned ? (float) (Math.PI / 4) : 0f),
                    new Vector3f((float) w, (float) h, (float) d),
                    new Quaternionf()));
            if (glow >= 0) {
                e.setGlowing(true);
                e.setGlowColorOverride(Color.fromRGB(glow));
            }
        }), keys);
    }

    private static String[] t(String... keys) {
        return keys;
    }

    private void moveTagged(String key, Vec3 to) {
        for (Entity e : groups.getOrDefault(key, List.of())) e.teleport(location(to, 0, 0));
    }

    private void particles(String type, Vec3 at, double spread, int count) {
        if (type.isEmpty()) return;
        level.spawnParticle(Particle.valueOf(type.toUpperCase(Locale.ROOT)),
                location(at, 0, 0), count, spread, spread, spread, 0.02);
    }

    private void sound(String id, Vec3 at, float pitch) {
        if (style[Style.SOUND] == 0) return;
        level.playSound(location(at, 0, 0), "minecraft:" + id, 0.8f, pitch);
    }

    // ---------------- building ----------------
    void start() {
        buildBoard();
        for (int sq = 0; sq < 64; sq++) {
            int p = chess.b[sq];
            if (p == 0) continue;
            Piece piece = new Piece();
            piece.id = nextPieceId++;
            piece.sq = sq;
            piece.type = Math.abs(p);
            piece.white = p > 0;
            pieces[sq] = piece;
            buildPiece(piece);
            particles("poof", squarePos(sq).add(0, 0.2, 0), 0.08, 4);
        }
        spawnOpponent();
        sound("entity.illusioner.mirror_move", point(NEAR + 4 * S, 0, 0.5), 1.0f);
        lock(player(host), origin, yaw());
        if (guest != null) lock(player(guest), farSpot(), yaw() + 180);
        for (Player p : players()) {
            p.sendMessage("Chess: left-click a piece, then a marked square. /chess view looks from above. "
                    + "You play " + (seatOf(p).white ? "White" : "Black") + ".");
        }
    }

    private void lock(Player p, Vec3 at, float facing) {
        p.teleport(location(at, facing, 35));
        sendLock(p, true);
    }

    private void sendLock(Player p, boolean locked) {
        p.sendPluginMessage(plugin, ChessPlugin.CHANNEL, new byte[]{(byte) (locked ? 1 : 0)});
    }

    private void buildBoard() {
        String rim = Style.RIM_BLOCKS[style[Style.RIM]];
        for (int sq = 0; sq < 64; sq++) {
            boolean light = (sq % 8 + sq / 8) % 2 == 1;
            String block = Style.BLOCKS[style[light ? Style.LIGHT : Style.DARK]];
            String[] tags = t("tile", "sq" + sq);
            Vec3 at = squarePos(sq);
            block(at, block, tags, -S / 2, -0.06, -S / 2, S, 0.06, S);
            if (rim.isEmpty()) continue;
            // rim pieces share the square's tag, so they ride the same wave
            int file = host.white ? sq % 8 : 7 - sq % 8;
            int rank = host.white ? sq / 8 : 7 - sq / 8;
            if (file == 0) rimEdge(at, rim, tags, 0, -1);
            if (file == 7) rimEdge(at, rim, tags, 0, 1);
            if (rank == 0) rimEdge(at, rim, tags, -1, 0);
            if (rank == 7) rimEdge(at, rim, tags, 1, 0);
        }
    }

    private void rimEdge(Vec3 at, String block, String[] tags, int forward, int right) {
        double cx = (fx * forward - fz * right) * (S / 2 + 0.025);
        double cz = (fz * forward + fx * right) * (S / 2 + 0.025);
        double w = cx != 0 ? 0.05 : S, d = cz != 0 ? 0.05 : S;
        block(at, block, tags, cx - w / 2, -0.07, cz - d / 2, w, 0.085, d);
    }

    private void buildPiece(Piece p) {
        boolean mine = p.white == host.white;
        int color = style[p.white ? Style.YOURS : Style.THEIRS];
        Vec3 at = squarePos(p.sq);
        String[] tags = t("piece", "p" + p.id);
        int shape = style[Style.SHAPE];
        double k = pieceScale();
        double wide = k * (shape == 2 ? 1.25 : shape == 3 ? 0.8 : 1);
        double tall = k * (shape == 2 ? 0.8 : shape == 3 ? 1.3 : 1);
        boolean turned = shape == 1;
        int glow = style[Style.GLOW] == 2 || style[Style.GLOW] == 1 && mine ? Style.RGB[color] : -1;
        int facing = mine ? 1 : -1;
        for (double[] q : Style.shape(p.type)) {
            double ox = fx * q[4] * facing * wide, oz = fz * q[4] * facing * wide;
            double w = (fx != 0 ? q[2] : q[0]) * wide, d = (fx != 0 ? q[0] : q[2]) * wide;
            double tx = ox - w / 2, tz = oz - d / 2;
            if (turned) { // keep the rotated box centred
                tx = ox - 0.7071 * (w + d) / 2;
                tz = oz - 0.7071 * (d - w) / 2;
            }
            block(at, Style.BLOCKS[color], tags, tx, q[3] * tall, tz, w, q[1] * tall, d, turned, glow);
        }
    }

    private void spawnOpponent() {
        if (guest != null) return; // the real player stands there
        Vec3 at = farSpot();
        String skin = Style.SKINS[style[Style.SKIN]];
        String name = Style.OPTIONS[Style.SKIN].labels()[style[Style.SKIN]];
        String id = tag + "opp" + System.nanoTime();
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), String.format(Locale.ROOT,
                "execute in %s run summon minecraft:mannequin %.3f %.3f %.3f {Tags:[\"%s\"],Rotation:[%.1ff,20f],immovable:1b,"
                + "Invulnerable:1b,NoGravity:1b,hide_description:1b,CustomNameVisible:1b,"
                + "CustomName:\"%s - %s (%d)\",profile:{texture:\"minecraft:entity/player/wide/%s\",model:\"wide\"}}",
                level.getKey(), at.x, at.y, at.z, id, yaw() + 180, name, LEVEL[bot], ELO[bot], skin));
        for (Entity e : level.getNearbyEntities(location(at, 0, 0), 2, 2, 2)) {
            if (e.getScoreboardTags().contains(id)) track(e, "opp");
        }
        particles("poof", at.add(0, 1, 0), 0.3, 25);
    }

    // ---------------- players ----------------
    private Player player(Seat s) {
        return Bukkit.getPlayer(s.id);
    }

    private List<Player> players() {
        List<Player> out = new ArrayList<>();
        Player a = player(host);
        if (a != null) out.add(a);
        if (guest != null && player(guest) != null) out.add(player(guest));
        return out;
    }

    boolean has(UUID id) {
        return host.id.equals(id) || guest != null && guest.id.equals(id);
    }

    private Seat seatOf(Player p) {
        return p.getUniqueId().equals(host.id) ? host : guest;
    }

    private boolean myTurn(Player p) {
        return seatOf(p).white == chess.whiteToMove && moving == null && !over;
    }

    /** Every square under the crosshair, nearest first. */
    private List<Integer> aim(Player p) {
        Location from = p.getEyeLocation();
        Vector look = from.getDirection();
        Vec3 eye = new Vec3(from.getX(), from.getY(), from.getZ()), dir = new Vec3(look.getX(), look.getY(), look.getZ());
        List<double[]> hits = new ArrayList<>();
        for (int sq = 0; sq < 64; sq++) {
            Vec3 c = squarePos(sq);
            Piece piece = pieces[sq];
            double best = rayBox(eye, dir, c.x - S / 2, c.y - 0.06, c.z - S / 2, c.x + S / 2, c.y, c.z + S / 2);
            if (piece != null) {
                double half = 0.09 * pieceScale();
                double top = (piece.type == Chess.PAWN ? 0.24 : 0.46) * pieceScale() * (style[Style.SHAPE] == 3 ? 1.3 : 1);
                best = Math.min(best, rayBox(eye, dir, c.x - half, c.y, c.z - half, c.x + half, c.y + top, c.z + half));
            }
            if (best < 8) hits.add(new double[]{best, sq});
        }
        hits.sort(Comparator.comparingDouble(h -> h[0]));
        List<Integer> out = new ArrayList<>();
        for (double[] h : hits) out.add((int) h[1]);
        return out;
    }

    /**
     * What a click would do. Pieces that cannot move never block: a movable piece or a marked
     * square behind them is picked instead. Clicking the selected piece again reaches the one behind.
     */
    private int pick(Player p) {
        List<Integer> hits = aim(p);
        if (hits.isEmpty()) return -1;
        Set<Integer> movable = new HashSet<>(), targets = new HashSet<>();
        for (Chess.Move m : chess.legal()) {
            movable.add(m.from());
            if (m.from() == selected) targets.add(m.to());
        }
        int first = hits.get(0);
        if (selected >= 0 && first == selected) {
            for (int sq : hits) if (sq != selected && movable.contains(sq)) return sq;
            return selected;
        }
        if (movable.contains(first)) return first;
        for (int sq : hits) if (targets.contains(sq)) return sq;
        for (int sq : hits) if (movable.contains(sq)) return sq;
        return first;
    }

    private static double rayBox(Vec3 o, Vec3 d, double x0, double y0, double z0, double x1, double y1, double z1) {
        double near = 0, far = 100;
        double[][] axes = {{o.x, d.x, x0, x1}, {o.y, d.y, y0, y1}, {o.z, d.z, z0, z1}};
        for (double[] a : axes) {
            double inv = 1 / (a[1] == 0 ? 1e-9 : a[1]);
            double t0 = (a[2] - a[0]) * inv, t1 = (a[3] - a[0]) * inv;
            near = Math.max(near, Math.min(t0, t1));
            far = Math.min(far, Math.max(t0, t1));
        }
        return near <= far ? near : 100;
    }

    void click(Player p) {
        if (age < 36 || !myTurn(p)) return;
        int sq = pick(p);
        if (sq < 0) return;
        if (selected >= 0) {
            for (Chess.Move m : chess.legal()) {
                if (m.from() == selected && m.to() == sq && (m.promo() == 0 || m.promo() == promotionOf(p))) {
                    doMove(m);
                    return;
                }
            }
        }
        boolean again = sq == selected;
        clearSelection();
        if (again) return;
        int piece = chess.b[sq];
        if (piece != 0 && (piece > 0) == chess.whiteToMove) {
            selected = sq;
            sound("block.note_block.hat", squarePos(sq), 1.6f);
            for (Chess.Move m : chess.legal()) {
                if (m.from() != sq || m.promo() != 0 && m.promo() != Chess.QUEEN) continue;
                boolean capture = chess.b[m.to()] != 0;
                double size = capture ? S * 0.9 : S * 0.3;
                block(squarePos(m.to()), capture ? "red_stained_glass" : Style.BLOCKS[style[Style.MARKER]],
                        t("hl", "sq" + m.to()), -size / 2, 0.003, -size / 2, size, 0.012, size);
            }
        }
    }

    private void clearSelection() {
        if (selected >= 0) {
            Piece p = pieces[selected];
            if (p != null) moveTagged("p" + p.id, squarePos(selected));
        }
        selected = -1;
        kill("hl");
    }

    /** Menu value 0..3 is knight..queen. Each player picks their own. */
    private int promotionOf(Player p) {
        return plugin.style(p.getUniqueId())[Style.PROMOTE] + Chess.KNIGHT;
    }

    void hint(Player p) {
        if (guest != null) {
            p.sendMessage("Hints are only for bot games.");
            return;
        }
        if (age < 40 || !myTurn(p)) return;
        Chess.Move m = chess.hint();
        if (m == null) return;
        for (int sq : new int[]{m.from(), m.to()}) {
            particles("happy_villager", squarePos(sq).add(0, 0.3, 0), 0.08, 25);
        }
        sound("block.note_block.chime", squarePos(m.from()), 1.5f);
    }

    /** Speech bubble over a player (or over the bot when id is null). */
    void say(UUID id, String text) {
        Player p = id == null ? null : Bukkit.getPlayer(id);
        Vec3 head = farSpot().add(0, 2.6, 0);
        if (p != null) head = new Vec3(p.getLocation().getX(), p.getLocation().getY() + 2.6, p.getLocation().getZ());
        kill("say");
        bubble(head, text, "say");
        emoteTicks = 50;
    }

    private void bubble(Vec3 at, String text, String key) {
        track(level.spawn(location(at, 0, 0), TextDisplay.class, e -> {
            e.setText(text);
            e.setBillboard(Display.Billboard.CENTER);
        }), key);
    }

    private void doMove(Chess.Move m) {
        clearSelection();
        Piece p = pieces[m.from()];
        capturedPiece = pieces[m.to()];
        int captureSq = m.to();
        if (p.type == Chess.PAWN && m.from() % 8 != m.to() % 8 && capturedPiece == null) { // en passant
            captureSq = m.from() / 8 * 8 + m.to() % 8;
            capturedPiece = pieces[captureSq];
        }
        if (capturedPiece != null) pieces[captureSq] = null;
        movingRook = null;
        if (p.type == Chess.KING && Math.abs(m.to() - m.from()) == 2) {
            rookFrom = m.to() > m.from() ? m.from() + 3 : m.from() - 4;
            int rookTo = (m.from() + m.to()) / 2;
            movingRook = pieces[rookFrom];
            pieces[rookFrom] = null;
            pieces[rookTo] = movingRook;
            movingRook.sq = rookTo;
        }
        pieces[m.from()] = null;
        pieces[m.to()] = p;
        p.sq = m.to();
        moving = p;
        moveFrom = m.from();
        moveAge = 0;
        promoting = m.promo() != 0 ? p : null;
        promoteTo = m.promo();
        boolean botMoved = guest == null && chess.whiteToMove != host.white;
        chess.play(m);
        kill("last");
        for (int sq : new int[]{m.from(), m.to()}) {
            block(squarePos(sq), "yellow_stained_glass", t("last", "sq" + sq),
                    -S / 2, 0.001, -S / 2, S, 0.005, S);
        }
        if (guest == null && capturedPiece != null && style[Style.TALK] == 1) {
            say(null, botMoved ? "Mine now!" : "Hey, I needed that!");
        }
        sound("entity.breeze.jump", squarePos(m.from()), 1.4f);
    }

    private void animateMove() {
        moveAge += 2;
        double t = Math.min(1, moveAge / (double) ANIM);
        double arc = Math.sin(Math.PI * t) * (moving.type == Chess.KNIGHT ? 0.55 : 0.3);
        Vec3 at = squarePos(moveFrom).lerp(squarePos(moving.sq), t).add(0, arc, 0);
        moveTagged("p" + moving.id, at);
        particles(Style.TRAILS[style[Style.TRAIL]], at.add(0, 0.1, 0), 0.02, 2);
        if (movingRook != null) {
            moveTagged("p" + movingRook.id, squarePos(rookFrom).lerp(squarePos(movingRook.sq), t).add(0, arc, 0));
        }
        if (t < 1) return;
        Vec3 end = squarePos(moving.sq);
        if (capturedPiece != null) {
            kill("p" + capturedPiece.id);
            particles(Style.BURSTS[style[Style.BURST]], end.add(0, 0.2, 0), 0.12, 20);
            sound("entity.generic.explode", end, 1.9f);
        } else {
            sound("block.wood.place", end, 1.0f);
        }
        if (promoting != null) {
            kill("p" + promoting.id);
            promoting.id = nextPieceId++;
            promoting.type = promoteTo;
            buildPiece(promoting);
            particles("totem_of_undying", end.add(0, 0.3, 0), 0.1, 20);
        }
        moving = null;
        capturedPiece = null;
        thinkTicks = 0;
        int pace = style[Style.THINK];
        botWait = pace == 0 ? 20 : pace == 1 ? 40 + rng.nextInt(60) : 100 + rng.nextInt(80);
        String result = chess.result();
        if (result != null) {
            boolean mate = result.equals("checkmate");
            finish(mate ? Boolean.valueOf(!chess.whiteToMove) : null, result);
        } else if (chess.inCheck(chess.whiteToMove)) {
            for (Player p : players()) p.sendActionBar("Check!");
            sound("block.bell.use", end, 1.2f);
        }
    }

    // ---------------- thinking animation ----------------
    private void think() {
        thinkTicks += 2;
        boolean botTurn = guest == null && chess.whiteToMove != host.white;
        Seat mover = chess.whiteToMove == host.white ? host : guest;
        Vec3 head = null;
        if (botTurn) head = farSpot().add(0, 2.35, 0);
        else if (mover != null && player(mover) != null && guest != null) {
            Location l = player(mover).getLocation();
            head = new Vec3(l.getX(), l.getY() + 2.35, l.getZ());
        }

        if (head != null && thinkTicks % 10 == 0) {
            kill("bubble");
            String text = "Thinking" + ".".repeat(thinkTicks / 10 % 3 + 1);
            bubble(head, text, "bubble");
            particles("enchant", head, 0.25, 6);
        }
        if (!botTurn) return;
        if (thinkTicks % 16 == 0) { // look around the board, sometimes lean in
            float yw = yaw() + 180 + rng.nextInt(50) - 25;
            for (Entity e : groups.getOrDefault("opp", List.of())) {
                e.setRotation(yw, 10 + rng.nextInt(35));
                if (e instanceof LivingEntity living && rng.nextInt(3) == 0) living.swingMainHand();
            }
        }
        if (thinkTicks >= botWait) {
            kill("bubble");
            doMove(chess.botMove(bot, rng));
        }
    }

    // ---------------- ticking and ending ----------------
    void tick() {
        age++;
        for (Player p : players()) {
            Vec3 spot = spot(p.getUniqueId());
            boolean top = topView.contains(p.getUniqueId());
            if (p.isDead()) { forfeit(p.getUniqueId()); return; }
            Location now = p.getLocation();
            double dx = now.getX() - spot.x, dy = now.getY() - spot.y, dz = now.getZ() - spot.z;
            if (!now.getWorld().equals(level) || dx * dx + dy * dy + dz * dz > (top ? 0.02 : 0.6)) {
                p.teleport(location(spot, now.getYaw(), now.getPitch()));
            }
        }
        boolean rising = age <= 40;
        if (rising ? age % 2 == 0 : age % 4 == 0) {
            for (int sq = 0; sq < 64; sq++) {
                Vec3 at = squarePos(sq);
                moveTagged("sq" + sq, at);
                Piece p = pieces[sq];
                if (p != null && p != moving && p != movingRookIfActive()) {
                    boolean dancing = over && style[Style.DANCE] == 1 && winner != null && winner == p.white;
                    double hop = dancing ? Math.abs(Math.sin(age * 0.25 + sq)) * 0.25 : sq == selected ? 0.12 : 0;
                    moveTagged("p" + p.id, at.add(0, hop, 0));
                }
            }
        }
        if (age < 40) return;
        if (emoteTicks > 0 && --emoteTicks == 0) kill("say");
        if (age % 6 == 0) {
            int sq = rng.nextInt(64);
            particles(Style.AURAS[style[Style.AURA]], squarePos(sq).add(0, 0.15, 0), 0.2, 2);
        }
        if (age % 2 == 0) {
            updateCursor();
            if (moving != null) animateMove();
            else if (!over) think();
        }
        if (over && --endTicks <= 0) close();
    }

    private Piece movingRookIfActive() {
        return moving != null ? movingRook : null;
    }

    private void updateCursor() {
        int found = -1;
        for (Player p : players()) if (myTurn(p)) found = pick(p);
        if (found < 0) {
            if (hover >= 0) kill("cur");
        } else if (hover < 0) {
            block(squarePos(found), "yellow_concrete", t("cur"), -S / 2, 0.001, -S / 2, S, 0.006, S);
        } else {
            moveTagged("cur", squarePos(found));
        }
        hover = found;
    }

    /** winnerWhite: null means draw. */
    private void finish(Boolean winnerWhite, String reason) {
        if (over) return;
        over = true;
        winner = winnerWhite;
        endTicks = 120;
        kill("bubble");
        int hostElo = plugin.rating(host.id);
        int guestElo = guest == null ? ELO[bot] : plugin.rating(guest.id);
        award(host, winnerWhite, reason, guestElo);
        if (guest != null) award(guest, winnerWhite, reason, hostElo);
        sound("ui.toast.challenge_complete", point(NEAR + 4 * S, 0, 1), 1.0f);
        particles("firework", point(NEAR + 4 * S, 0, 1.4), 0.8, 60);
    }

    private void award(Seat s, Boolean winnerWhite, String reason, int opponentElo) {
        double score = winnerWhite == null ? 0.5 : winnerWhite == s.white ? 1 : 0;
        int change = plugin.updateRating(s.id, opponentElo, score);
        Player p = player(s);
        if (p == null) return;
        String headline = score == 1 ? "You win!" : score == 0 ? "You lose" : "Draw";
        p.sendTitle(headline, "", 10, 60, 20);
        p.sendMessage(headline + " (" + reason + "). Elo " + plugin.rating(s.id)
                + " (" + (change >= 0 ? "+" : "") + change + ")");
    }

    /** Resign, death or disconnect. */
    void forfeit(UUID loser) {
        if (!over) {
            Seat s = host.id.equals(loser) ? host : guest;
            finish(!s.white, s.name + " left or resigned");
        }
        close();
    }

    private boolean closed = false;

    void close() {
        if (closed) return;
        closed = true;
        over = true;
        for (int sq = 0; sq < 64; sq += 3) particles("poof", squarePos(sq).add(0, 0.15, 0), 0.1, 4);
        new ArrayList<>(groups.keySet()).forEach(this::kill);
        for (Seat s : guest == null ? List.of(host) : List.of(host, guest)) {
            Player p = player(s);
            if (p == null) continue;
            sendLock(p, false);
            if (topView.contains(s.id)) setHovering(p, s.id, false);
            p.teleport(s.home);
        }
        topView.clear();
        plugin.games.remove(this);
    }

    void restyle(UUID by, int[] newStyle) {
        if (!host.id.equals(by) || over || moving != null) return;
        clearSelection();
        setStyle(newStyle);
        kill("tile");
        kill("piece");
        kill("last");
        kill("cur");
        hover = -1;
        kill("opp");
        buildBoard();
        for (Piece p : pieces) if (p != null) buildPiece(p);
        spawnOpponent();
    }
}
