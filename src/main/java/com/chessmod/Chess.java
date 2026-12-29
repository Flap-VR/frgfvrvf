package com.chessmod;

import java.util.*;

/** Plain chess rules and bots. No Minecraft code in here. Square 0 = a1, 63 = h8. */
public final class Chess {
    public static final int PAWN = 1, KNIGHT = 2, BISHOP = 3, ROOK = 4, QUEEN = 5, KING = 6;

    public record Move(int from, int to, int promo) {}

    public final int[] b = new int[64]; // positive = white, negative = black
    public boolean whiteToMove = true;
    int castle = 15; // 1 WK, 2 WQ, 4 BK, 8 BQ
    int ep = -1;
    int halfmove = 0;
    private final Map<String, Integer> seen = new HashMap<>();

    public Chess() {
        this("rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq -");
    }

    public Chess(String fen) {
        String[] p = fen.split(" ");
        int r = 7, f = 0;
        for (char c : p[0].toCharArray()) {
            if (c == '/') { r--; f = 0; }
            else if (Character.isDigit(c)) f += c - '0';
            else {
                int t = "pnbrqk".indexOf(Character.toLowerCase(c)) + 1;
                b[r * 8 + f++] = Character.isUpperCase(c) ? t : -t;
            }
        }
        whiteToMove = p[1].equals("w");
        castle = (p[2].contains("K") ? 1 : 0) | (p[2].contains("Q") ? 2 : 0)
               | (p[2].contains("k") ? 4 : 0) | (p[2].contains("q") ? 8 : 0);
        if (!p[3].equals("-")) ep = (p[3].charAt(1) - '1') * 8 + p[3].charAt(0) - 'a';
        seen.merge(key(), 1, Integer::sum);
    }

    private Chess(Chess o) {
        System.arraycopy(o.b, 0, b, 0, 64);
        whiteToMove = o.whiteToMove;
        castle = o.castle;
        ep = o.ep;
        halfmove = o.halfmove;
    }

    private static final int[][] KN = {{1,2},{2,1},{2,-1},{1,-2},{-1,-2},{-2,-1},{-2,1},{-1,2}};
    private static final int[][] DIAG = {{1,1},{1,-1},{-1,1},{-1,-1}};
    private static final int[][] ORTH = {{1,0},{-1,0},{0,1},{0,-1}};
    private static final int[][] ALL = {{1,1},{1,-1},{-1,1},{-1,-1},{1,0},{-1,0},{0,1},{0,-1}};

    private int at(int f, int r) {
        return f < 0 || f > 7 || r < 0 || r > 7 ? 99 : b[r * 8 + f];
    }

    public boolean attacked(int sq, boolean byWhite) {
        int f = sq % 8, r = sq / 8, s = byWhite ? 1 : -1;
        if (at(f - 1, r - s) == s * PAWN || at(f + 1, r - s) == s * PAWN) return true;
        for (int[] d : KN) if (at(f + d[0], r + d[1]) == s * KNIGHT) return true;
        for (int[] d : ALL) if (at(f + d[0], r + d[1]) == s * KING) return true;
        for (int[] d : ALL) {
            boolean diag = d[0] != 0 && d[1] != 0;
            for (int i = 1; ; i++) {
                int p = at(f + d[0] * i, r + d[1] * i);
                if (p == 0) continue;
                if (p == s * QUEEN || p == s * (diag ? BISHOP : ROOK)) return true;
                break;
            }
        }
        return false;
    }

    public boolean inCheck(boolean white) {
        for (int i = 0; i < 64; i++) if (b[i] == (white ? KING : -KING)) return attacked(i, !white);
        return false;
    }

    private void add(List<Move> out, int from, int to) {
        if (Math.abs(b[from]) == PAWN && (to / 8 == 0 || to / 8 == 7)) {
            for (int p = QUEEN; p >= KNIGHT; p--) out.add(new Move(from, to, p));
        } else out.add(new Move(from, to, 0));
    }

    private List<Move> pseudo() {
        List<Move> out = new ArrayList<>(48);
        int s = whiteToMove ? 1 : -1;
        for (int i = 0; i < 64; i++) {
            if (b[i] * s <= 0) continue;
            int f = i % 8, r = i / 8, t = Math.abs(b[i]);
            if (t == PAWN) {
                if (at(f, r + s) == 0) {
                    add(out, i, i + 8 * s);
                    if (r == (s == 1 ? 1 : 6) && at(f, r + 2 * s) == 0) add(out, i, i + 16 * s);
                }
                for (int df = -1; df <= 1; df += 2) {
                    int p = at(f + df, r + s);
                    if (p == 99) continue;
                    int to = (r + s) * 8 + f + df;
                    if (p * s < 0 || to == ep) add(out, i, to);
                }
            } else if (t == KNIGHT || t == KING) {
                for (int[] d : t == KNIGHT ? KN : ALL) {
                    int p = at(f + d[0], r + d[1]);
                    if (p != 99 && p * s <= 0) add(out, i, (r + d[1]) * 8 + f + d[0]);
                }
                if (t == KING && i == (s == 1 ? 4 : 60) && !attacked(i, s != 1)) {
                    int bit = s == 1 ? 1 : 4;
                    if ((castle & bit) != 0 && b[i + 1] == 0 && b[i + 2] == 0 && b[i + 3] == s * ROOK
                            && !attacked(i + 1, s != 1)) add(out, i, i + 2);
                    if ((castle & (bit * 2)) != 0 && b[i - 1] == 0 && b[i - 2] == 0 && b[i - 3] == 0
                            && b[i - 4] == s * ROOK && !attacked(i - 1, s != 1)) add(out, i, i - 2);
                }
            } else {
                for (int[] d : t == BISHOP ? DIAG : t == ROOK ? ORTH : ALL) {
                    for (int k = 1; ; k++) {
                        int p = at(f + d[0] * k, r + d[1] * k);
                        if (p == 99 || p * s > 0) break;
                        add(out, i, (r + d[1] * k) * 8 + f + d[0] * k);
                        if (p != 0) break;
                    }
                }
            }
        }
        return out;
    }

    public List<Move> legal() {
        List<Move> out = new ArrayList<>(40);
        for (Move m : pseudo()) {
            Chess c = new Chess(this);
            c.apply(m);
            if (!c.inCheck(whiteToMove)) out.add(m);
        }
        return out;
    }

    private void apply(Move m) {
        int p = b[m.from], t = Math.abs(p), s = p > 0 ? 1 : -1;
        halfmove = t == PAWN || b[m.to] != 0 ? 0 : halfmove + 1;
        if (t == PAWN && m.to == ep) b[m.to - 8 * s] = 0;
        ep = t == PAWN && Math.abs(m.to - m.from) == 16 ? (m.from + m.to) / 2 : -1;
        if (t == KING && m.to - m.from == 2) { b[m.from + 1] = b[m.from + 3]; b[m.from + 3] = 0; }
        if (t == KING && m.from - m.to == 2) { b[m.from - 1] = b[m.from - 4]; b[m.from - 4] = 0; }
        b[m.to] = m.promo != 0 ? s * m.promo : p;
        b[m.from] = 0;
        for (int sq : new int[]{m.from, m.to}) {
            if (sq == 4) castle &= ~3;
            if (sq == 60) castle &= ~12;
            if (sq == 7) castle &= ~1;
            if (sq == 0) castle &= ~2;
            if (sq == 63) castle &= ~4;
            if (sq == 56) castle &= ~8;
        }
        whiteToMove = !whiteToMove;
    }

    private String key() {
        return Arrays.toString(b) + whiteToMove + castle + ep;
    }

    /** Make a move in the real game (keeps repetition history). */
    public void play(Move m) {
        apply(m);
        seen.merge(key(), 1, Integer::sum);
    }

    /** null while the game goes on, otherwise "checkmate" or a draw reason. */
    public String result() {
        if (legal().isEmpty()) return inCheck(whiteToMove) ? "checkmate" : "stalemate";
        if (halfmove >= 100) return "draw by 50-move rule";
        if (seen.getOrDefault(key(), 0) >= 3) return "draw by repetition";
        int minor = 0;
        for (int p : b) {
            int t = Math.abs(p);
            if (t == PAWN || t == ROOK || t == QUEEN) return null;
            if (t == KNIGHT || t == BISHOP) minor++;
        }
        return minor <= 1 ? "draw, not enough material" : null;
    }

    // ---------------- bots ----------------
    private static final int[] VALUE = {0, 100, 320, 330, 500, 900, 0};

    private int score() { // from the side to move
        int sum = 0;
        for (int i = 0; i < 64; i++) {
            int p = b[i];
            if (p == 0) continue;
            int t = Math.abs(p);
            int center = 6 - (Math.abs(2 * (i % 8) - 7) + Math.abs(2 * (i / 8) - 7)) / 2;
            int v = VALUE[t] + (t == KING ? 0 : center * 4);
            sum += p > 0 ? v : -v;
        }
        return whiteToMove ? sum : -sum;
    }

    private int search(int depth, int alpha, int beta) {
        if (depth == 0) return quiet(alpha, beta, 4);
        List<Move> moves = legal();
        if (moves.isEmpty()) return inCheck(whiteToMove) ? -100000 - depth : 0;
        for (Move m : moves) {
            Chess c = new Chess(this);
            c.apply(m);
            int v = -c.search(depth - 1, -beta, -alpha);
            if (v >= beta) return beta;
            alpha = Math.max(alpha, v);
        }
        return alpha;
    }

    private int quiet(int alpha, int beta, int left) { // finish off capture chains
        int stand = score();
        if (stand >= beta || left == 0) return stand;
        alpha = Math.max(alpha, stand);
        for (Move m : legal()) {
            if (b[m.to] == 0) continue;
            Chess c = new Chess(this);
            c.apply(m);
            int v = -c.quiet(-beta, -alpha, left - 1);
            if (v >= beta) return beta;
            alpha = Math.max(alpha, v);
        }
        return alpha;
    }

    /** Best move the hard search can find, with no deliberate mistakes. */
    public Move hint() {
        Move best = null;
        int bestV = Integer.MIN_VALUE;
        for (Move m : legal()) {
            Chess c = new Chess(this);
            c.apply(m);
            int v = -c.search(1, -200000, 200000);
            if (v > bestV) { bestV = v; best = m; }
        }
        return best;
    }

    /** level: 0 easy (~100), 1 medium (~400), 2 hard (~600). Ratings are approximate. */
    public Move botMove(int level, Random rng) {
        List<Move> moves = legal();
        Collections.shuffle(moves, rng);
        double blunder = level == 0 ? 0.75 : level == 1 ? 0.30 : 0.15;
        if (rng.nextDouble() < blunder) return moves.get(0);
        int depth = level == 2 ? 2 : 1;
        int noise = level == 0 ? 250 : level == 1 ? 120 : 40;
        Move best = moves.get(0);
        int bestV = Integer.MIN_VALUE;
        for (Move m : moves) {
            Chess c = new Chess(this);
            c.apply(m);
            int v;
            if (level == 2) v = -c.search(depth - 1, -200000, 200000);
            else {
                v = -c.score(); // weaker bots only see what they just grabbed
                if (c.legal().isEmpty() && c.inCheck(c.whiteToMove)) v = 100000;
            }
            v += rng.nextInt(noise);
            if (v > bestV) { bestV = v; best = m; }
        }
        return best;
    }
}
