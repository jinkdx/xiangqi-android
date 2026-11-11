package com.pure.chess;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Random;

/**
 * 中国象棋搜索引擎（加强版）。
 *
 * 搜索：迭代加深 + 期望窗口 + 置换表 + 空着裁剪 + 静态搜索 + LMR + 静态裁剪
 * 评估：子力 + 位置表 + 机动性 + 将帅安全 + 兵过河/通路兵 + 残局驱王
 * 其他：开局库、重复局面判和（避免无谓循环）
 */
public final class Engine {

    public static final int MATE = 30000;
    private static final int MAX_PLY = 64;
    private static final int INF = 1000000;
    private static final int TT_BITS = 18;
    private static final int TT_SIZE = 1 << TT_BITS;
    private static final int TT_MASK = TT_SIZE - 1;

    private final Board b = new Board();
    private final int[][] history = new int[2][90];
    private final int[][] killers = new int[MAX_PLY][2];
    private final long[] pathHash = new long[MAX_PLY + 16];
    private final Random rnd = new Random(12345);

    private final long[] ttKey = new long[TT_SIZE];
    private final int[] ttDepth = new int[TT_SIZE];
    private final int[] ttScore = new int[TT_SIZE];
    private final int[] ttFlag = new int[TT_SIZE];
    private final int[] ttMove = new int[TT_SIZE];

    /** 外部传入的对局历史哈希，用于重复局面判和 */
    private long[] gameHashes = new long[0];
    private boolean useBook = true;

    private long nodes;
    private long deadline;
    private boolean stopped;
    private long hash;

    public static final int[] VALUE = {0, 0, 220, 220, 440, 1000, 480, 100};

    // 各项搜索优化的开关。默认值经 A/B 对弈实测确定：
    // 新评估函数配合“不做冒险裁剪”的搜索胜率最高；LMR / 静态裁剪 / 期望窗口
    // 在本引擎的评估精度下会造成战术盲点，实测反而更弱，故默认关闭。
    private static boolean flag(String name, boolean defOn) {
        String v = System.getProperty("xq." + name);
        if (v == null) return defOn;
        return !"0".equals(v);
    }
    private static final boolean USE_LMR = flag("lmr", false);
    private static final boolean USE_FUT = flag("fut", false);
    private static final boolean USE_ASP = flag("asp", false);
    private static final boolean USE_NULL = flag("null", false);
    private static final boolean USE_REP = flag("rep", true);

    private static final int[] DEPTH = {0, 2, 4, 6, 10, 16};
    private static final int[] TIME = {0, 100, 300, 800, 2000, 5000};

    private static final long[][] ZOBRIST = new long[16][90];
    private static final long ZOB_SIDE;
    private static final Random ZR = new Random(20240501L);

    static {
        for (int p = 1; p < 16; p++)
            for (int s = 0; s < 90; s++) ZOBRIST[p][s] = ZR.nextLong();
        ZOB_SIDE = ZR.nextLong();
    }

    public Board board() { return b; }

    public static long hashOf(Board bd, int side) {
        long h = 0;
        for (int s = 0; s < 90; s++) if (bd.sq[s] != 0) h ^= ZOBRIST[bd.sq[s]][s];
        if (side == Board.RED) h ^= ZOB_SIDE;
        return h;
    }

    /** 设置对局历史（每次走子后的局面哈希），用于判和 */
    public void setGameHistory(long[] hashes) {
        gameHashes = hashes == null ? new long[0] : hashes;
    }

    public void setBookEnabled(boolean on) { useBook = on; }

    // ---------------- 位置表（红方视角，row 9 为本方底线） ----------------

    private static int flip(int s) { return (9 - s / 9) * 9 + s % 9; }

    private static final int[] PST_PAWN = new int[90];
    private static final int[] PST_KNIGHT = new int[90];
    private static final int[] PST_ROOK = new int[90];
    private static final int[] PST_CANNON = new int[90];
    private static final int[] PST_ADVISOR = new int[90];

    private static final int[] PAWN_ROW = {78, 86, 66, 40, 22, 10, 4, 0, 0, 0};
    private static final int[] KNIGHT_ROW = {8, 14, 22, 28, 28, 20, 12, 6, 2, 0};
    private static final int[] ROOK_ROW = {12, 16, 20, 22, 20, 14, 10, 6, 2, 0};
    private static final int[] CANNON_ROW = {6, 10, 16, 20, 16, 12, 8, 6, 2, 0};
    private static final int[] CENTER_COL = {0, 0, 2, 8, 14, 8, 2, 0, 0};

    static {
        for (int r = 0; r < 10; r++) {
            for (int c = 0; c < 9; c++) {
                int s = r * 9 + c;
                PST_PAWN[s] = PAWN_ROW[r] + (r <= 4 ? CENTER_COL[c] : 0);
                PST_KNIGHT[s] = KNIGHT_ROW[r] + CENTER_COL[c];
                PST_ROOK[s] = ROOK_ROW[r] + CENTER_COL[c] / 2;
                PST_CANNON[s] = CANNON_ROW[r] + CENTER_COL[c];
                // 士在“花心”(8,4) 防守价值最高
                PST_ADVISOR[s] = (r == 8 && c == 4) ? 30 : (((r == 7 || r == 9) && c >= 3 && c <= 5) ? 6 : 0);
            }
        }
    }

    // ---------------- 开局库 ----------------

    private static final String[][] BOOK = {
            {"炮二平五", "马8进7", "马二进三", "车9平8", "车一平二", "卒7进1"},
            {"炮二平五", "马2进3", "马二进三", "马8进7", "马八进七", "卒3进1"},
            {"炮二平五", "炮8平5", "马二进三", "马8进7", "车一平二", "车9进1"},
            {"兵七进一", "炮2平3", "炮二平五", "象3进5", "马八进七", "卒3进1"},
            {"马二进三", "卒7进1", "兵七进一", "马8进7", "马八进七", "马2进1"},
            {"炮二平四", "马8进9", "马二进三", "车9平8", "车一平二", "炮8平7"},
            {"兵三进一", "马2进3", "马二进三", "车1进1", "马八进七", "象7进5"},
    };

    private static final HashMap<Long, ArrayList<int[]>> BOOK_MAP = new HashMap<>();
    private static boolean bookReady = false;

    private static synchronized void buildBook() {
        if (bookReady) return;
        bookReady = true;
        for (String[] line : BOOK) {
            Board bd = new Board();
            bd.setupInitial();
            int side = Board.RED;
            for (String txt : line) {
                ArrayList<Integer> moves = new ArrayList<>(80);
                bd.genLegal(side, moves);
                int found = -1;
                for (int m : moves) {
                    if (Board.moveText(bd, m).equals(txt)) { found = m; break; }
                }
                if (found < 0) break;
                long h = hashOf(bd, side);
                ArrayList<int[]> list = BOOK_MAP.get(h);
                if (list == null) { list = new ArrayList<>(); BOOK_MAP.put(h, list); }
                boolean dup = false;
                for (int[] e : list) if (e[0] == Board.mFrom(found) && e[1] == Board.mTo(found)) dup = true;
                if (!dup) list.add(new int[]{Board.mFrom(found), Board.mTo(found)});
                bd.make(found);
                side = side == Board.RED ? 0 : Board.RED;
            }
        }
    }

    // ---------------- 搜索入口 ----------------

    public int search(int level, int side, Board real) {
        int lv = Math.max(1, Math.min(5, level));
        return searchBest(real, side, DEPTH[lv], TIME[lv], lv);
    }

    public synchronized int searchBest(Board real, int side, int maxDepth, int timeMs, int level) {
        stopped = false;
        nodes = 0;
        deadline = System.currentTimeMillis() + timeMs;
        for (int i = 0; i < TT_SIZE; i++) { ttKey[i] = 0; ttFlag[i] = 0; ttDepth[i] = -1; }
        for (int i = 0; i < MAX_PLY; i++) { killers[i][0] = -1; killers[i][1] = -1; }
        for (int i = 0; i < 2; i++) for (int j = 0; j < 90; j++) history[i][j] = 0;

        b.copyFrom(real);
        hash = hashOf(b, side);

        // 开局库
        if (useBook && level >= 2) {
            buildBook();
            ArrayList<int[]> bm = BOOK_MAP.get(hash);
            if (bm != null && !bm.isEmpty() && rnd.nextInt(100) < 70) {
                int[] pick = bm.get(rnd.nextInt(bm.size()));
                return Board.mv(pick[0], pick[1], 0);
            }
        }

        ArrayList<Integer> root = new ArrayList<>(80);
        b.genLegal(side, root);
        if (root.isEmpty()) return -1;

        ArrayList<Integer> ordered = order(root, 0, -1, side);
        int best = ordered.get(0);
        int bestScore = 0;

        for (int depth = 1; depth <= maxDepth; depth++) {
            int alpha = -INF, beta = INF;
            if (USE_ASP && depth >= 3) {
                alpha = bestScore - 60;
                beta = bestScore + 60;
            }
            int curBest = -1, curScore = -INF;

            while (true) {
                curBest = -1;
                curScore = -INF;
                int a = alpha, bb = beta;
                ArrayList<Integer> list = new ArrayList<>(ordered.size());
                list.add(best);
                for (int m : ordered) if (m != best) list.add(m);

                for (int m : list) {
                    int cap = doMove(m);
                    int sc = -alphabeta(depth - 1, -bb, -a, side == Board.RED ? 0 : Board.RED, 1);
                    undoMove(m, cap);
                    if (stopped) break;
                    if (sc > curScore) { curScore = sc; curBest = m; }
                    if (sc > a) a = sc;
                }
                if (stopped) break;
                if (curScore <= alpha) {
                    alpha = -INF;
                    continue;
                }
                if (curScore >= beta) {
                    beta = INF;
                    continue;
                }
                break;
            }

            if (curBest >= 0 && (!stopped || depth == 1)) {
                best = curBest;
                bestScore = curScore;
                ordered.remove(Integer.valueOf(best));
                ordered.add(0, best);
            }
            if (stopped) break;
            if (Math.abs(curScore) > MATE - 300) break;
            if (System.currentTimeMillis() > deadline) break;
        }

        boolean forcedMate = Math.abs(bestScore) > MATE - 300 && bestScore > 0;
        int chosen = best;

        if (!forcedMate && level <= 2 && ordered.size() > 1) {
            int rate = level == 1 ? 55 : 25;
            if (rnd.nextInt(100) < rate) {
                int width = level == 1 ? Math.min(5, ordered.size()) : Math.min(3, ordered.size());
                int pick = 1 + rnd.nextInt(width - 1);
                chosen = ordered.get(pick);
            }
        }
        return chosen;
    }

    private int doMove(int m) {
        int from = Board.mFrom(m), to = Board.mTo(m);
        int moving = b.sq[from];
        int cap = b.sq[to];
        hash ^= ZOBRIST[moving][from];
        if (cap != 0) hash ^= ZOBRIST[cap][to];
        hash ^= ZOB_SIDE;
        b.make(m);
        return cap;
    }

    private void undoMove(int m, int cap) {
        int from = Board.mFrom(m), to = Board.mTo(m);
        b.unmake(m, cap);
        int moving = b.sq[from];
        hash ^= ZOBRIST[moving][from];
        if (cap != 0) hash ^= ZOBRIST[cap][to];
        hash ^= ZOB_SIDE;
    }

    /** 是否为重复局面（判和） */
    private boolean isRepetition(int p) {
        for (int i = p - 2; i >= 0; i -= 2) {
            if (pathHash[i] == hash) return true;
        }
        for (long h : gameHashes) if (h == hash) return true;
        return false;
    }

    private int alphabeta(int depth, int alpha, int beta, int side, int p) {
        if ((++nodes & 511) == 0 && System.currentTimeMillis() > deadline) {
            stopped = true;
            return 0;
        }
        if (p < pathHash.length) pathHash[p] = hash;

        if (USE_REP && p > 0 && isRepetition(p)) return 0;

        // 杀棋距离裁剪
        if (alpha < -MATE + p) alpha = -MATE + p;
        if (beta > MATE - p - 1) beta = MATE - p - 1;
        if (alpha >= beta) return alpha;

        boolean inChk = b.inCheck(side);
        if (inChk && p < MAX_PLY - 4) depth++;
        if (depth <= 0) return quiesce(alpha, beta, side, 0, p);

        int ttIdx = (int) (hash & TT_MASK);
        int ttM = -1;
        if (ttKey[ttIdx] == hash) {
            ttM = ttMove[ttIdx];
            if (ttDepth[ttIdx] >= depth) {
                int s = ttScore[ttIdx];
                int f = ttFlag[ttIdx];
                if (f == 1) return s;
                if (f == 2 && s <= alpha) return alpha;
                if (f == 3 && s >= beta) return beta;
            }
        }

        // 空着裁剪
        if (USE_NULL && depth >= 3 && !inChk && beta < MATE - 500) {
            int opp = side == Board.RED ? 0 : Board.RED;
            int R = 2 + (depth > 6 ? 1 : 0);
            int sc = -alphabeta(depth - 1 - R, -beta, -beta + 1, opp, p + 1);
            if (sc >= beta && Math.abs(sc) < MATE - 500) return beta;
        }

        ArrayList<Integer> moves = new ArrayList<>(80);
        b.genLegal(side, moves);
        if (moves.isEmpty()) return inChk ? -MATE + p : -MATE + p + 60;

        moves = order(moves, p, ttM, side);
        int bestScore = -INF;
        int bestMove = -1;
        int origAlpha = alpha;
        boolean raised = false;
        int i = 0;

        boolean canPrune = !inChk && beta < MATE - 500 && beta - alpha < 5000;
        int standPat = canPrune ? evaluate(side) : 0;

        for (int m : moves) {
            int cap = Board.mCap(m);
            boolean quiet = (cap == 0);
            int opp = side == Board.RED ? 0 : Board.RED;

            // 静态裁剪：浅层且无希望的安静着法跳过
            if (USE_FUT && canPrune && quiet && depth <= 2 && i >= 4) {
                if (standPat + 240 * depth <= alpha) { i++; continue; }
            }

            int cap2 = doMove(m);
            boolean givesCheck = b.inCheck(opp);
            int sc;
            if (i == 0) {
                sc = -alphabeta(depth - 1, -beta, -alpha, opp, p + 1);
            } else {
                int red = 0;
                if (USE_LMR && quiet && !givesCheck && !inChk && depth >= 3 && i >= 4) {
                    red = 1;
                    if (i >= 8 && depth >= 5) red = 2;
                }
                sc = -alphabeta(depth - 1 - red, -alpha - 1, -alpha, opp, p + 1);
                if (sc > alpha && red > 0) sc = -alphabeta(depth - 1, -alpha - 1, -alpha, opp, p + 1);
                if (sc > alpha && sc < beta) sc = -alphabeta(depth - 1, -beta, -alpha, opp, p + 1);
            }
            undoMove(m, cap2);
            i++;
            if (stopped) return 0;

            if (sc > bestScore) { bestScore = sc; bestMove = m; }
            if (sc > alpha) { alpha = sc; raised = true; }
            if (alpha >= beta) {
                if (quiet) {
                    int kp = Math.min(p, MAX_PLY - 1);
                    if (killers[kp][0] != m) {
                        killers[kp][1] = killers[kp][0];
                        killers[kp][0] = m;
                    }
                    history[side == Board.RED ? 1 : 0][Board.mFrom(m)] += depth * depth;
                }
                break;
            }
        }

        ttKey[ttIdx] = hash;
        ttDepth[ttIdx] = depth;
        ttScore[ttIdx] = bestScore;
        ttFlag[ttIdx] = bestScore <= origAlpha ? 2 : (raised ? 3 : 1);
        ttMove[ttIdx] = bestMove;
        return alpha;
    }

    private int quiesce(int alpha, int beta, int side, int qd, int p) {
        if ((++nodes & 511) == 0 && System.currentTimeMillis() > deadline) {
            stopped = true;
            return 0;
        }
        int stand = evaluate(side);
        if (qd >= 6) return stand;
        if (stand >= beta) return beta;
        if (stand > alpha) alpha = stand;
        if (stand < alpha - 980) return alpha; // delta 裁剪

        ArrayList<Integer> pseudo = new ArrayList<>(32);
        b.genPseudo(side, pseudo);
        ArrayList<int[]> list = new ArrayList<>(pseudo.size());
        for (int m : pseudo) {
            int c = Board.mCap(m);
            if (c == 0) continue;
            int s = VALUE[Board.type(c)] * 16 - VALUE[Board.type(b.sq[Board.mFrom(m)])];
            if (s < -300) continue;
            list.add(new int[]{s, m});
        }
        list.sort((x, y) -> y[0] - x[0]);

        for (int[] e : list) {
            int m = e[1];
            if (!b.isLegal(m, side)) continue;
            int cap = doMove(m);
            int sc = -quiesce(-beta, -alpha, side == Board.RED ? 0 : Board.RED, qd + 1, p + 1);
            undoMove(m, cap);
            if (stopped) return 0;
            if (sc >= beta) return beta;
            if (sc > alpha) alpha = sc;
        }
        return alpha;
    }

    private int scoreMove(int m, int p, int ttM, int side) {
        if (m == ttM) return 1 << 24;
        int cap = Board.mCap(m);
        if (cap != 0) return (1 << 20) + VALUE[Board.type(cap)] * 16 - VALUE[Board.type(b.sq[Board.mFrom(m)])];
        int kp = Math.min(p, MAX_PLY - 1);
        if (killers[kp][0] == m) return 1 << 18;
        if (killers[kp][1] == m) return (1 << 18) - 1;
        return Math.min(history[side == Board.RED ? 1 : 0][Board.mFrom(m)], 1 << 17);
    }

    private ArrayList<Integer> order(ArrayList<Integer> moves, int p, int ttM, int side) {
        ArrayList<long[]> keyed = new ArrayList<>(moves.size());
        for (int m : moves) {
            long sc = ((long) scoreMove(m, p, ttM, side) << 8) | rnd.nextInt(256);
            keyed.add(new long[]{sc, m});
        }
        keyed.sort((a, x) -> Long.compare(x[0], a[0]));
        ArrayList<Integer> out = new ArrayList<>(moves.size());
        for (long[] k : keyed) out.add((int) k[1]);
        return out;
    }

    // ---------------- 评估 ----------------

    public int evaluate(int side) {
        int red = 0, black = 0;
        int redAttack = 0, blackAttack = 0;
        int redRooks = 0, blackRooks = 0;
        int redAdv = 0, blackAdv = 0, redBish = 0, blackBish = 0;
        int redPawns = 0, blackPawns = 0;

        for (int s = 0; s < 90; s++) {
            int p = b.sq[s];
            if (p == 0) continue;
            int t = Board.type(p);
            boolean isRed = p >= 9;
            int rs = isRed ? s : flip(s);
            int v = VALUE[t];

            switch (t) {
                case Board.ROOK:
                    v += PST_ROOK[rs] + rookMobility(s) * 4;
                    if (isRed) redRooks++; else blackRooks++;
                    break;
                case Board.KNIGHT:
                    v += PST_KNIGHT[rs] + knightMobility(s) * 6;
                    break;
                case Board.CANNON:
                    v += PST_CANNON[rs] + cannonMobility(s) * 3;
                    break;
                case Board.PAWN: {
                    v += PST_PAWN[rs];
                    int r = s / 9, c = s % 9;
                    boolean crossed = isRed ? r <= 4 : r >= 5;
                    if (crossed) {
                        v += 20;
                        boolean passed = true;
                        if (isRed) {
                            for (int rr = r - 1; rr >= 0; rr--) {
                                int q = b.sq[rr * 9 + c];
                                if (q != 0 && q < 9 && Board.type(q) == Board.PAWN) { passed = false; break; }
                            }
                        } else {
                            for (int rr = r + 1; rr < 10; rr++) {
                                int q = b.sq[rr * 9 + c];
                                if (q != 0 && q >= 9 && Board.type(q) == Board.PAWN) { passed = false; break; }
                            }
                        }
                        if (passed) v += 22;
                    }
                    if (isRed) redPawns++; else blackPawns++;
                    break;
                }
                case Board.ADVISOR:
                    v += PST_ADVISOR[rs];
                    if (isRed) redAdv++; else blackAdv++;
                    break;
                case Board.BISHOP:
                    if (isRed) redBish++; else blackBish++;
                    break;
                default:
                    break;
            }
            if (t != Board.KING && t != Board.ADVISOR && t != Board.BISHOP) {
                if (isRed) redAttack++; else blackAttack++;
            }
            if (isRed) red += v; else black += v;
        }

        if (redAdv >= 2) red += 30; else if (redAdv == 1) red += 8;
        if (blackAdv >= 2) black += 30; else if (blackAdv == 1) black += 8;
        if (redBish >= 2) red += 26;
        if (blackBish >= 2) black += 26;
        if (redRooks >= 2) red += 24;
        if (blackRooks >= 2) black += 24;

        red -= kingDanger(b.kingSq[1], true, blackAttack);
        black -= kingDanger(b.kingSq[0], false, redAttack);

        if (blackAttack == 0 && blackPawns == 0) red += driveKing(b.kingSq[0], b.kingSq[1], true);
        if (redAttack == 0 && redPawns == 0) black += driveKing(b.kingSq[1], b.kingSq[0], false);

        int score = red - black;
        return side == Board.RED ? score : -score;
    }

    /** 将帅受攻程度 */
    private int kingDanger(int k, boolean isRed, int enemyAttackers) {
        if (k < 0 || k > 89) return 0;
        int r = k / 9, c = k % 9;
        int danger = 0;
        if (c != 4) danger += 14;
        if (isRed ? r < 9 : r > 0) danger += 12;
        for (int d = 0; d < 4; d++) {
            int dr = Board.KING_DY[d], dc = Board.KING_DX[d];
            int rr = r + dr, cc = c + dc;
            int blockers = 0;
            while (rr >= 0 && rr < 10 && cc >= 0 && cc < 9) {
                int p = b.sq[rr * 9 + cc];
                if (p != 0) {
                    boolean enemy = (p >= 9) != isRed;
                    int t = Board.type(p);
                    if (blockers == 0 && enemy && t == Board.ROOK) danger += 22;
                    else if (blockers == 1 && enemy && t == Board.CANNON) danger += 16;
                    blockers++;
                    if (blockers > 1) break;
                }
                rr += dr;
                cc += dc;
            }
        }
        if (enemyAttackers >= 2) danger += enemyAttackers * 6;
        return danger;
    }

    /** 残局把对方将逼向边角 */
    private int driveKing(int enemyK, int myK, boolean iAmRed) {
        if (enemyK < 0 || enemyK > 89 || myK < 0 || myK > 89) return 0;
        int er = enemyK / 9, ec = enemyK % 9;
        int mr = myK / 9, mc = myK % 9;
        int edge = Math.min(Math.min(er, 9 - er), Math.min(ec, 8 - ec));
        int centerDist = Math.abs(ec - 4) + Math.abs(er - (iAmRed ? 0 : 9));
        int kingDist = Math.abs(er - mr) + Math.abs(ec - mc);
        return (8 - edge) * 6 + (8 - centerDist) * 4 + (18 - kingDist) * 5;
    }

    private int rookMobility(int s) {
        int r = s / 9, c = s % 9, cnt = 0;
        for (int d = 0; d < 4; d++) {
            int rr = r + Board.KING_DY[d], cc = c + Board.KING_DX[d];
            while (rr >= 0 && rr < 10 && cc >= 0 && cc < 9) {
                cnt++;
                if (b.sq[rr * 9 + cc] != 0) break;
                rr += Board.KING_DY[d];
                cc += Board.KING_DX[d];
            }
        }
        return cnt;
    }

    private int cannonMobility(int s) {
        int r = s / 9, c = s % 9, cnt = 0;
        for (int d = 0; d < 4; d++) {
            int rr = r + Board.KING_DY[d], cc = c + Board.KING_DX[d];
            boolean jumped = false;
            while (rr >= 0 && rr < 10 && cc >= 0 && cc < 9) {
                int p = b.sq[rr * 9 + cc];
                if (!jumped) {
                    if (p == 0) cnt++;
                    else jumped = true;
                } else if (p != 0) {
                    cnt++;
                    break;
                }
                rr += Board.KING_DY[d];
                cc += Board.KING_DX[d];
            }
        }
        return cnt;
    }

    private int knightMobility(int s) {
        int r = s / 9, c = s % 9, cnt = 0;
        boolean isRed = b.sq[s] >= 9;
        for (int i = 0; i < 8; i++) {
            int nr = r + Board.KNIGHT_DY[i], nc = c + Board.KNIGHT_DX[i];
            if (nr < 0 || nr > 9 || nc < 0 || nc > 8) continue;
            int lr = r + (Math.abs(Board.KNIGHT_DY[i]) == 2 ? Board.KNIGHT_DY[i] / 2 : 0);
            int lc = c + (Math.abs(Board.KNIGHT_DX[i]) == 2 ? Board.KNIGHT_DX[i] / 2 : 0);
            if (b.sq[lr * 9 + lc] != 0) continue;
            int p = b.sq[nr * 9 + nc];
            if (p != 0 && (p >= 9) == isRed) continue;
            cnt++;
        }
        return cnt;
    }

    public long lastNodes() { return nodes; }
}
