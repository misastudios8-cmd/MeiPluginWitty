package cz.mei.plugin;

import java.util.*;

/** Sachy podle pravidel (rosada, en passant, promena na damu) a jednoduchy silny souper. */
final class Chess {
    /** 1 pesec, 2 kun, 3 strelec, 4 vez, 5 dama, 6 kral; bily kladny. Pole 0 = a1. */
    final int[] board = new int[64];
    boolean white = true;
    int castle = 15, ep = -1;

    record Move(int from, int to, int special) {} // 1 en passant, 2 rosada

    Chess() {
        int[] back = {4, 2, 3, 5, 6, 3, 2, 4};
        for (int f = 0; f < 8; f++) {
            board[f] = back[f]; board[8 + f] = 1; board[48 + f] = -1; board[56 + f] = -back[f];
        }
    }

    Chess copy() {
        Chess c = new Chess();
        System.arraycopy(board, 0, c.board, 0, 64);
        c.white = white; c.castle = castle; c.ep = ep;
        return c;
    }

    private static final int[][] KNIGHT = {{1, 2}, {2, 1}, {2, -1}, {1, -2}, {-1, -2}, {-2, -1}, {-2, 1}, {-1, 2}};
    private static final int[][] KING = {{1, 0}, {1, 1}, {0, 1}, {-1, 1}, {-1, 0}, {-1, -1}, {0, -1}, {1, -1}};

    private int at(int f, int r) { return f < 0 || f > 7 || r < 0 || r > 7 ? 99 : board[r * 8 + f]; }

    boolean attacked(int sq, boolean byWhite) {
        int f = sq % 8, r = sq / 8, s = byWhite ? 1 : -1;
        if (at(f - 1, r - s) == s || at(f + 1, r - s) == s) return true;
        for (int[] d : KNIGHT) if (at(f + d[0], r + d[1]) == 2 * s) return true;
        for (int i = 0; i < 8; i++) {
            int[] d = KING[i];
            if (at(f + d[0], r + d[1]) == 6 * s) return true;
            for (int k = 1; k < 8; k++) {
                int p = at(f + d[0] * k, r + d[1] * k);
                if (p == 0) continue;
                if (p == 5 * s || p == (i % 2 == 0 ? 4 : 3) * s) return true;
                break;
            }
        }
        return false;
    }

    boolean inCheck(boolean side) {
        for (int i = 0; i < 64; i++) if (board[i] == (side ? 6 : -6)) return attacked(i, !side);
        return false;
    }

    private List<Move> pseudo() {
        List<Move> out = new ArrayList<>();
        int s = white ? 1 : -1;
        for (int i = 0; i < 64; i++) {
            int p = board[i] * s, f = i % 8, r = i / 8;
            if (p <= 0) continue;
            if (p == 1) {
                if (at(f, r + s) == 0) {
                    out.add(new Move(i, i + 8 * s, 0));
                    if (r == (white ? 1 : 6) && at(f, r + 2 * s) == 0) out.add(new Move(i, i + 16 * s, 0));
                }
                for (int df : new int[]{-1, 1}) {
                    int t = at(f + df, r + s);
                    if (t != 99 && t * s < 0) out.add(new Move(i, i + 8 * s + df, 0));
                    else if (t == 0 && ep == i + 8 * s + df) out.add(new Move(i, ep, 1));
                }
            } else if (p == 2 || p == 6) {
                for (int[] d : p == 2 ? KNIGHT : KING) {
                    int t = at(f + d[0], r + d[1]);
                    if (t != 99 && t * s <= 0) out.add(new Move(i, i + d[0] + 8 * d[1], 0));
                }
                if (p == 6 && i == (white ? 4 : 60) && !attacked(i, !white)) {
                    int bit = white ? 1 : 4;
                    if ((castle & bit) != 0 && board[i + 1] == 0 && board[i + 2] == 0 && board[i + 3] == 4 * s
                            && !attacked(i + 1, !white)) out.add(new Move(i, i + 2, 2));
                    if ((castle & bit * 2) != 0 && board[i - 1] == 0 && board[i - 2] == 0 && board[i - 3] == 0
                            && board[i - 4] == 4 * s && !attacked(i - 1, !white)) out.add(new Move(i, i - 2, 2));
                }
            } else {
                for (int k = 0; k < 8; k++) {
                    if (p == 3 && k % 2 == 0 || p == 4 && k % 2 == 1) continue;
                    for (int n = 1; n < 8; n++) {
                        int t = at(f + KING[k][0] * n, r + KING[k][1] * n);
                        if (t == 99 || t * s > 0) break;
                        out.add(new Move(i, i + (KING[k][0] + 8 * KING[k][1]) * n, 0));
                        if (t != 0) break;
                    }
                }
            }
        }
        return out;
    }

    List<Move> legal() {
        List<Move> out = new ArrayList<>();
        for (Move m : pseudo()) {
            Chess c = copy();
            c.apply(m);
            if (!c.inCheck(white)) out.add(m);
        }
        return out;
    }

    void apply(Move m) {
        int p = board[m.from], s = white ? 1 : -1;
        board[m.to] = p;
        board[m.from] = 0;
        if (m.special == 1) board[m.to - 8 * s] = 0;
        if (m.special == 2) {
            int rookFrom = m.to > m.from ? m.from + 3 : m.from - 4;
            int rookTo = (m.from + m.to) / 2;
            board[rookTo] = board[rookFrom];
            board[rookFrom] = 0;
        }
        if (Math.abs(p) == 1 && (m.to >= 56 || m.to < 8)) board[m.to] = 5 * s;
        ep = Math.abs(p) == 1 && Math.abs(m.to - m.from) == 16 ? (m.from + m.to) / 2 : -1;
        for (int sq : new int[]{m.from, m.to}) {
            if (sq == 4) castle &= ~3;
            if (sq == 60) castle &= ~12;
            if (sq == 7) castle &= ~1;
            if (sq == 0) castle &= ~2;
            if (sq == 63) castle &= ~4;
            if (sq == 56) castle &= ~8;
        }
        white = !white;
    }

    private int score() {
        int[] value = {0, 100, 320, 330, 500, 900, 0};
        int sum = 0;
        for (int i = 0; i < 64; i++) {
            int p = board[i];
            if (p == 0) continue;
            int a = Math.abs(p);
            int center = 6 - (Math.abs(2 * (i % 8) - 7) + Math.abs(2 * (i / 8) - 7)) / 2;
            int v = value[a] + (a < 4 ? center * 5 : 0) + (a == 1 ? (p > 0 ? i / 8 : 7 - i / 8) * 4 : 0);
            sum += p > 0 ? v : -v;
        }
        return white ? sum : -sum;
    }

    private int search(int depth, int alpha, int beta) {
        boolean quiet = depth <= 0;
        if (quiet) {
            int stand = score();
            if (stand >= beta || depth <= -4) return stand;
            alpha = Math.max(alpha, stand);
        }
        List<Move> moves = pseudo();
        moves.sort(Comparator.comparingInt(m -> -Math.abs(board[m.to])));
        boolean any = false;
        for (Move m : moves) {
            if (quiet && board[m.to] == 0) continue;
            Chess c = copy();
            c.apply(m);
            if (c.inCheck(white)) continue;
            any = true;
            int v = -c.search(depth - 1, -beta, -alpha);
            if (v >= beta) return v;
            alpha = Math.max(alpha, v);
        }
        if (!any && !quiet) return inCheck(white) ? -30000 - depth : 0;
        return alpha;
    }

    Move best() {
        Move best = null;
        int alpha = -40000;
        long stop = System.currentTimeMillis() + 8000;
        for (Move m : legal()) {
            Chess c = copy();
            c.apply(m);
            int v = -c.search(System.currentTimeMillis() < stop ? 3 : 2, -40000, -alpha);
            if (best == null || v > alpha) { best = m; alpha = v; }
        }
        return best;
    }
}
