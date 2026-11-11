package com.pure.chess;

import java.util.ArrayList;

/**
 * 中国象棋规则内核。
 * 棋盘 9 列 x 10 行，使用 90 格一维数组，index = row * 9 + col。
 * row 0 为黑方底线（上方），row 9 为红方底线（下方）。
 */
public final class Board {

    // 棋子编码：类型 1-7，红色 +8。0 表示空。
    public static final int EMPTY = 0;
    public static final int KING = 1, ADVISOR = 2, BISHOP = 3, KNIGHT = 4, ROOK = 5, CANNON = 6, PAWN = 7;
    public static final int RED = 8;

    public static int type(int pc) { return pc & 7; }
    public static boolean isRed(int pc) { return pc >= 9; }
    public static boolean isBlack(int pc) { return pc != 0 && pc < 9; }
    public static int color(int pc) { return pc >= 9 ? RED : 0; }
    public static int make(int type, int color) { return type | color; }

    public static final int[] KNIGHT_DX = {1, 2, 2, 1, -1, -2, -2, -1};
    public static final int[] KNIGHT_DY = {-2, -1, 1, 2, 2, 1, -1, -2};
    public static final int[] KING_DX = {0, 0, 1, -1};
    public static final int[] KING_DY = {-1, 1, 0, 0};

    public final int[] sq = new int[90];
    public int[] kingSq = new int[2]; // [0] 黑将, [1] 红帅

    /** 走法编码：from | to<<7 | cap<<14 */
    public static int mv(int from, int to, int cap) { return from | (to << 7) | (cap << 14); }
    public static int mFrom(int m) { return m & 127; }
    public static int mTo(int m) { return (m >> 7) & 127; }
    public static int mCap(int m) { return (m >> 14) & 15; }

    public static int row(int s) { return s / 9; }
    public static int col(int s) { return s % 9; }
    public static int idx(int r, int c) { return r * 9 + c; }

    public static final String[] NAMES_RED = {"", "帅", "仕", "相", "马", "车", "炮", "兵"};
    public static final String[] NAMES_BLACK = {"", "将", "士", "象", "马", "车", "炮", "卒"};

    public static String charOf(int pc) {
        if (pc == 0) return "";
        String[] t = isRed(pc) ? NAMES_RED : NAMES_BLACK;
        return t[type(pc)];
    }

    public void clear() {
        for (int i = 0; i < 90; i++) sq[i] = EMPTY;
        kingSq[0] = idx(0, 4);
        kingSq[1] = idx(9, 4);
    }

    /** 标准开局局面 */
    public void setupInitial() {
        clear();
        int back[] = {ROOK, KNIGHT, BISHOP, ADVISOR, KING, ADVISOR, BISHOP, KNIGHT, ROOK};
        for (int c = 0; c < 9; c++) {
            sq[idx(0, c)] = make(back[c], 0);
            sq[idx(9, c)] = make(back[c], RED);
        }
        sq[idx(2, 1)] = make(CANNON, 0);
        sq[idx(2, 7)] = make(CANNON, 0);
        sq[idx(7, 1)] = make(CANNON, RED);
        sq[idx(7, 7)] = make(CANNON, RED);
        for (int c = 0; c < 9; c += 2) {
            sq[idx(3, c)] = make(PAWN, 0);
            sq[idx(6, c)] = make(PAWN, RED);
        }
        kingSq[0] = idx(0, 4);
        kingSq[1] = idx(9, 4);
    }

    public void copyFrom(Board b) {
        System.arraycopy(b.sq, 0, sq, 0, 90);
        kingSq[0] = b.kingSq[0];
        kingSq[1] = b.kingSq[1];
    }

    /** 是否被将军（side 为走子的颜色） */
    public boolean inCheck(int side) {
        int king = kingSq[side == RED ? 1 : 0];
        if (king < 0 || king > 89) return false;
        int opp = side == RED ? 0 : RED;
        // 车、炮、将/帅（对脸）沿直线攻击
        for (int d = 0; d < 4; d++) {
            int dx = KING_DX[d], dy = KING_DY[d];
            int r = row(king) + dy, c = col(king) + dx;
            int blockers = 0;
            while (r >= 0 && r < 10 && c >= 0 && c < 9) {
                int p = sq[idx(r, c)];
                if (p != EMPTY) {
                    int t = type(p);
                    boolean enemy = color(p) == opp;
                    if (blockers == 0) {
                        if (enemy && (t == ROOK || t == KING)) return true;
                    } else if (blockers == 1) {
                        if (enemy && t == CANNON) return true;
                    }
                    blockers++;
                    if (blockers > 1) break;
                }
                r += dy;
                c += dx;
            }
        }
        // 马
        for (int i = 0; i < 8; i++) {
            int dx = KNIGHT_DX[i], dy = KNIGHT_DY[i];
            int nr = row(king) + dy, nc = col(king) + dx;
            if (nr < 0 || nr > 9 || nc < 0 || nc > 8) continue;
            int p = sq[idx(nr, nc)];
            if (p != EMPTY && color(p) == opp && type(p) == KNIGHT) {
                // 马腿在马与目标之间：马朝目标方向第一步
                int lr = nr + (dy > 0 ? -1 : 1) * (Math.abs(dy) == 2 ? 1 : 0);
                int lc = nc + (dx > 0 ? -1 : 1) * (Math.abs(dx) == 2 ? 1 : 0);
                if (sq[idx(lr, lc)] == EMPTY) return true;
            }
        }
        // 兵/卒
        int pr = row(king) + (opp == RED ? 1 : -1); // 敌方兵在“前进”方向相邻
        if (pr >= 0 && pr < 10) {
            // 敌方兵直接位于帅前方一格（红兵向上走即 row-1，所以红兵在 king row+1）
            int p = sq[idx(pr, col(king))];
            if (p != EMPTY && color(p) == opp && type(p) == PAWN) {
                boolean moved = opp == RED ? row(king) <= 4 : row(king) >= 5;
                if (moved) return true;
            }
        }
        // 侧向兵
        for (int dc = -1; dc <= 1; dc += 2) {
            int cc = col(king) + dc;
            if (cc < 0 || cc > 8) continue;
            int p = sq[idx(row(king), cc)];
            if (p != EMPTY && color(p) == opp && type(p) == PAWN) {
                int rr = row(king);
                boolean crossed = opp == RED ? rr <= 4 : rr >= 5;
                if (crossed) return true;
            }
        }
        return false;
    }

    private void addMoves(ArrayList<Integer> out, int from, int to) {
        out.add(mv(from, to, sq[to]));
    }

    /** 生成伪合法走法（未过滤自将） */
    public void genPseudo(int side, ArrayList<Integer> out) {
        int myLo = side == RED ? 9 : 1;
        int myHi = side == RED ? 15 : 7;
        for (int from = 0; from < 90; from++) {
            int p = sq[from];
            if (p < myLo || p > myHi) continue;
            int t = type(p);
            int r = from / 9, c = from % 9;
            switch (t) {
                case KING: {
                    for (int d = 0; d < 4; d++) {
                        int nr = r + KING_DY[d], nc = c + KING_DX[d];
                        if (nc < 3 || nc > 5) continue;
                        if (side == RED ? (nr < 7 || nr > 9) : (nr < 0 || nr > 2)) continue;
                        int np = sq[idx(nr, nc)];
                        if (np != EMPTY && color(np) == side) continue;
                        addMoves(out, from, idx(nr, nc));
                    }
                    break;
                }
                case ADVISOR: {
                    int[][] dd = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
                    for (int[] d : dd) {
                        int nr = r + d[0], nc = c + d[1];
                        if (nc < 3 || nc > 5) continue;
                        if (side == RED ? (nr < 7 || nr > 9) : (nr < 0 || nr > 2)) continue;
                        int np = sq[idx(nr, nc)];
                        if (np != EMPTY && color(np) == side) continue;
                        addMoves(out, from, idx(nr, nc));
                    }
                    break;
                }
                case BISHOP: {
                    int[][] dd = {{2, 2}, {2, -2}, {-2, 2}, {-2, -2}};
                    for (int[] d : dd) {
                        int nr = r + d[0], nc = c + d[1];
                        if (nr < 0 || nr > 9 || nc < 0 || nc > 8) continue;
                        if (side == RED ? nr < 5 : nr > 4) continue; // 不可过河
                        int eye = idx(r + d[0] / 2, c + d[1] / 2);
                        if (sq[eye] != EMPTY) continue;
                        int np = sq[idx(nr, nc)];
                        if (np != EMPTY && color(np) == side) continue;
                        addMoves(out, from, idx(nr, nc));
                    }
                    break;
                }
                case KNIGHT: {
                    for (int i = 0; i < 8; i++) {
                        int nr = r + KNIGHT_DY[i], nc = c + KNIGHT_DX[i];
                        if (nr < 0 || nr > 9 || nc < 0 || nc > 8) continue;
                        int lr = r + (Math.abs(KNIGHT_DY[i]) == 2 ? KNIGHT_DY[i] / 2 : 0);
                        int lc = c + (Math.abs(KNIGHT_DX[i]) == 2 ? KNIGHT_DX[i] / 2 : 0);
                        if (sq[idx(lr, lc)] != EMPTY) continue;
                        int np = sq[idx(nr, nc)];
                        if (np != EMPTY && color(np) == side) continue;
                        addMoves(out, from, idx(nr, nc));
                    }
                    break;
                }
                case ROOK: {
                    for (int d = 0; d < 4; d++) {
                        int nr = r + KING_DY[d], nc = c + KING_DX[d];
                        while (nr >= 0 && nr < 10 && nc >= 0 && nc < 9) {
                            int to = idx(nr, nc);
                            int np = sq[to];
                            if (np == EMPTY) {
                                addMoves(out, from, to);
                            } else {
                                if (color(np) != side) addMoves(out, from, to);
                                break;
                            }
                            nr += KING_DY[d];
                            nc += KING_DX[d];
                        }
                    }
                    break;
                }
                case CANNON: {
                    for (int d = 0; d < 4; d++) {
                        int nr = r + KING_DY[d], nc = c + KING_DX[d];
                        boolean jumped = false;
                        while (nr >= 0 && nr < 10 && nc >= 0 && nc < 9) {
                            int to = idx(nr, nc);
                            int np = sq[to];
                            if (!jumped) {
                                if (np == EMPTY) addMoves(out, from, to);
                                else jumped = true;
                            } else {
                                if (np != EMPTY) {
                                    if (color(np) != side) addMoves(out, from, to);
                                    break;
                                }
                            }
                            nr += KING_DY[d];
                            nc += KING_DX[d];
                        }
                    }
                    break;
                }
                case PAWN: {
                    int fwd = side == RED ? -1 : 1;
                    int nr = r + fwd;
                    if (nr >= 0 && nr < 10) {
                        int np = sq[idx(nr, c)];
                        if (np == EMPTY || color(np) != side) addMoves(out, from, idx(nr, c));
                    }
                    boolean crossed = side == RED ? r <= 4 : r >= 5;
                    if (crossed) {
                        for (int dc = -1; dc <= 1; dc += 2) {
                            int nc = c + dc;
                            if (nc < 0 || nc > 8) continue;
                            int np = sq[idx(r, nc)];
                            if (np == EMPTY || color(np) != side) addMoves(out, from, idx(r, nc));
                        }
                    }
                    break;
                }
            }
        }
    }

    /** 生成合法走法 */
    public void genLegal(int side, ArrayList<Integer> out) {
        ArrayList<Integer> pseudo = new ArrayList<>(64);
        genPseudo(side, pseudo);
        for (int i = 0; i < pseudo.size(); i++) {
            int m = pseudo.get(i);
            if (isLegal(m, side)) out.add(m);
        }
    }

    public boolean isLegal(int m, int side) {
        int from = mFrom(m), to = mTo(m);
        int cap = sq[to];
        int moving = sq[from];
        // 走完后自行判断（用快照回退）
        sq[to] = moving;
        sq[from] = EMPTY;
        int oldK = -1;
        int ks = side == RED ? 1 : 0;
        if (type(moving) == KING) {
            oldK = kingSq[ks];
            kingSq[ks] = to;
        }
        boolean ok = !inCheck(side);
        sq[from] = moving;
        sq[to] = cap;
        if (oldK >= 0) kingSq[ks] = oldK;
        return ok;
    }

    /** 执行走法，返回被吃子 */
    public int make(int m) {
        int from = mFrom(m), to = mTo(m);
        int moving = sq[from];
        int cap = sq[to];
        sq[to] = moving;
        sq[from] = EMPTY;
        if (type(moving) == KING) kingSq[color(moving) == RED ? 1 : 0] = to;
        return cap;
    }

    public void unmake(int m, int cap) {
        int from = mFrom(m), to = mTo(m);
        int moving = sq[to];
        sq[to] = cap;
        sq[from] = moving;
        if (type(moving) == KING) kingSq[color(moving) == RED ? 1 : 0] = from;
    }

    public boolean hasLegalMove(int side) {
        ArrayList<Integer> list = new ArrayList<>(80);
        genLegal(side, list);
        return !list.isEmpty();
    }

    /** 记谱：例如 炮二平五 / 马8进7 / 前车进三 */
    public static String moveText(Board before, int m) {
        int from = mFrom(m), to = mTo(m);
        int pc = before.sq[from];
        if (pc == 0 || before.sq[from] == 0) return "—";
        int side = color(pc);
        String nameStr = charOf(pc);
        if (nameStr == null || nameStr.length() == 0) return "—";
        char name = nameStr.charAt(0);
        boolean red = side == RED;
        int fr = row(from), fc = col(from), tr = row(to), tc = col(to);
        String[] cnNum = {"一", "二", "三", "四", "五", "六", "七", "八", "九"};
        StringBuilder sb = new StringBuilder();
        sb.append(name);

        int t = type(pc);
        // 同纵线同种棋子（车马炮兵士象）需要“前/后”区分
        boolean needDisc = (t == ROOK || t == CANNON || t == PAWN || t == KNIGHT || t == BISHOP || t == ADVISOR);
        int cnt = 0, otherRow = -1;
        if (needDisc) {
            for (int r = 0; r < 10; r++) {
                int p = before.sq[idx(r, fc)];
                if (p != 0 && color(p) == side && type(p) == t) {
                    cnt++;
                    if (r != fr) otherRow = r;
                }
            }
        }
        if (cnt >= 2) {
            // 红方“前”指靠近对方（row 小）；黑方“前”指靠近对方（row 大）
            boolean isFront = red ? (fr < otherRow) : (fr > otherRow);
            sb.append(cnt == 2 ? (isFront ? "前" : "后") : (isFront ? "前" : "后"));
        } else {
            if (red) sb.append(cnNum[8 - fc]);
            else sb.append((char) ('0' + (fc + 1)));
        }

        if (tr == fr) {
            sb.append("平");
            if (red) sb.append(cnNum[8 - tc]);
            else sb.append((char) ('0' + (tc + 1)));
        } else {
            boolean forward = red ? (tr < fr) : (tr > fr);
            sb.append(forward ? "进" : "退");
            if (t == ROOK || t == CANNON || t == KING || t == PAWN) {
                int steps = Math.abs(tr - fr);
                if (red) sb.append(cnNum[steps - 1]);
                else sb.append((char) ('0' + steps));
            } else {
                if (red) sb.append(cnNum[8 - tc]);
                else sb.append((char) ('0' + (tc + 1)));
            }
        }
        return sb.toString();
    }
}
