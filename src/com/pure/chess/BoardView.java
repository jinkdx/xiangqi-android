package com.pure.chess;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.Random;

/**
 * 象棋棋盘视图：负责绘制与触摸交互。
 * 视觉风格：仿真实木质——深色木纹背景、浅木棋盘面、
 * 带高光/描边/投影的圆形木纹棋子（对照用户参考图重绘）。
 * 背景与棋盘面预渲染成位图缓存，棋子按类型预渲染，保证流畅。
 */
public class BoardView extends View {

    public interface Listener {
        /** 玩家尝试走子（已确认是合法走法） */
        void onPlayerMove(int move);

        /** 玩家点击了自己的棋子/空格（用于音效与提示） */
        void onTap(int square);
    }

    public Board board = new Board();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    // 贴图专用画笔：仅用于 drawBitmap，绝不参与高亮等带 alpha 的绘制，
    // 否则上一帧残留的透明度会把棋子/棋盘整体画得忽明忽暗（色彩闪变）
    private final Paint bp = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);

    private float left, top, cell, boardW, boardH;
    private int selected = -1;
    private ArrayList<Integer> legalFromSelected = new ArrayList<>();
    private int lastFrom = -1, lastTo = -1;
    private int checkSquare = -1;
    private boolean flipped = false;
    private boolean blackRotated = false; // 黑子是否旋转180°（真实棋盘惯例：朝向黑方）
    private boolean interactive = true;
    private Listener listener;

    private int hintFrom = -1, hintTo = -1;
    private long hintTime = 0;

    // 走子滑动动画
    private boolean animating = false;
    private int animFrom = -1, animTo = -1, animPiece = 0;
    private boolean animCaptured = false;
    private int animCapturedPiece = 0; // 被吃棋子的实际棋子值，滑动期间持续显示，落地才消失
    private long animStart = 0, animDur = 300;
    private Runnable animOnDone = null;
    private int moveSpeed = 1; // 0=慢 1=中 2=快
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    // 配色（取自参考截图的暖木色调）
    private static final int BG_WOOD_A = 0xFF63401F;   // 背景木板 亮端
    private static final int BG_WOOD_B = 0xFF4C2F14;   // 背景木板 暗端
    private static final int BOARD_A = 0xFFF3D7A2;     // 棋盘面 亮端
    private static final int BOARD_B = 0xFFE2BC7C;     // 棋盘面 暗端
    private static final int COLOR_LINE = 0xFF6B4322;  // 线条
    private static final int COLOR_RED = 0xFFC2351C;   // 红方
    private static final int COLOR_BLACK = 0xFF35302A; // 黑方
    private static final int RIM_WOOD = 0xFFB2894C;    // 棋子外圈木色

    // 棋子传统字形（与实体木质棋子一致：車馬相仕帥 / 將士象卒）
    private static final String[] DISP_RED = {"", "帥", "仕", "相", "馬", "車", "炮", "兵"};
    private static final String[] DISP_BLACK = {"", "將", "士", "象", "馬", "車", "炮", "卒"};

    private Typeface kaiFont; // 霞鹜文楷（仅含所需字形的子集，SIL 开源协议）

    private Bitmap bgBitmap;      // 背景木纹（含板条接缝）
    private Bitmap boardBitmap;   // 静态棋盘面（木面+网格+河字）
    private final Bitmap[][] pieceCache = new Bitmap[2][7]; // [红/黑][类型-1]

    public BoardView(Context c) {
        super(c);
        try {
            kaiFont = Typeface.createFromAsset(c.getAssets(), "kai.ttf");
        } catch (Throwable t) {
            kaiFont = null; // 回退到系统衬线体
        }
        textPaint.setTypeface(kaiFont != null ? kaiFont : Typeface.create("serif", Typeface.BOLD));
    }

    public void setListener(Listener l) { this.listener = l; }
    public void setFlipped(boolean f) { flipped = f; invalidate(); }
    public boolean isFlipped() { return flipped; }

    /** 黑子旋转180°（真实棋盘惯例：黑方棋子倒向黑方一侧） */
    public void setBlackRotated(boolean f) { blackRotated = f; invalidate(); }
    public void setInteractive(boolean b) { interactive = b; invalidate(); }

    /** 走子动画速度：0=慢 1=中 2=快 */
    public void setMoveSpeed(int s) { moveSpeed = s; }

    private long animDurationMs() { return moveSpeed == 0 ? 520 : (moveSpeed == 2 ? 170 : 300); }

    /** 用滑动动画展示一步棋：棋子从 from 缓动滑到 to，期间锁定触摸 */
    public void animateMove(int from, int to, int piece, int captured, Runnable onDone) {
        animFrom = from; animTo = to; animPiece = piece;
        animCaptured = captured != 0;
        animCapturedPiece = captured;
        animStart = System.currentTimeMillis();
        animDur = animDurationMs();
        animOnDone = onDone;
        animating = true;
        interactive = false;
        invalidate();
    }

    /** 在任意屏幕坐标绘制一枚棋子（含黑子旋转），供滑动动画复用 */
    private void drawPieceBitmap(Canvas g, int piece, float x, float y) {
        int red = Board.isRed(piece) ? 1 : 0;
        Bitmap bm = pieceCache[red][Board.type(piece) - 1];
        if (bm == null) return;
        float half = bm.getWidth() / 2f;
        if (red == 0 && blackRotated) {
            g.save();
            g.rotate(180f, x, y);
            g.drawBitmap(bm, x - half, y - half, bp);
            g.restore();
        } else {
            g.drawBitmap(bm, x - half, y - half, bp);
        }
    }

    public void reset(Board b) {
        board.copyFrom(b);
        selected = -1;
        legalFromSelected.clear();
        lastFrom = lastTo = -1;
        checkSquare = -1;
        hintFrom = hintTo = -1;
        animating = false;
        animOnDone = null;
        animCapturedPiece = 0;
        updateCheckSquare();
        invalidate();
    }

    public void setLastMove(int from, int to) {
        lastFrom = from;
        lastTo = to;
        updateCheckSquare();
        invalidate();
    }

    public void showHint(int from, int to) {
        hintFrom = from;
        hintTo = to;
        hintTime = System.currentTimeMillis();
        invalidate();
        postInvalidateDelayed(2200);
    }

    public void clearSelection() {
        selected = -1;
        legalFromSelected.clear();
        invalidate();
    }

    private void updateCheckSquare() {
        checkSquare = -1;
        for (int side = 0; side < 2; side++) {
            int s = side == 0 ? Board.RED : 0;
            if (board.inCheck(s)) {
                checkSquare = board.kingSq[side];
            }
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        layoutBoard();
        buildTextures();
    }

    private void layoutBoard() {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        // 棋盘 9 列 10 行，四周留出木面边框与屏幕边距
        float margin = Math.min(w, h) * 0.035f;
        float availW = w - margin * 2, availH = h - margin * 2;
        // 棋盘面比网格四周各宽 0.55 格，一并算入
        cell = Math.min(availW / 9.1f, availH / 10.1f);
        boardW = cell * 8;
        boardH = cell * 9;
        left = (w - boardW) / 2f;
        top = (h - boardH) / 2f;
    }

    private RectF boardFace() {
        return new RectF(left - cell * 0.55f, top - cell * 0.55f,
                left + boardW + cell * 0.55f, top + boardH + cell * 0.55f);
    }

    private float sx(int s) {
        int r = s / 9, c = s % 9;
        if (flipped) { r = 9 - r; c = 8 - c; }
        return left + c * cell;
    }

    private float sy(int s) {
        int r = s / 9, c = s % 9;
        if (flipped) { r = 9 - r; c = 8 - c; }
        return top + r * cell;
    }

    private String lastError = null;

    @Override
    protected void onDraw(Canvas g) {
        super.onDraw(g);
        try {
            if (cell <= 0) layoutBoard();
            if (bgBitmap == null || boardBitmap == null || pieceCache[0][0] == null) {
                buildTextures();
            }
            if (bgBitmap != null) g.drawBitmap(bgBitmap, 0, 0, bp);
            if (boardBitmap != null) g.drawBitmap(boardBitmap, 0, 0, bp);
            drawHighlights(g);
            drawPieces(g);
            if (animating) {
                float p = Math.min(1f, (System.currentTimeMillis() - animStart) / (float) animDur);
                float e = p * p * (3f - 2f * p); // smoothstep 缓动，起步缓、落子缓
                float x0 = sx(animFrom), y0 = sy(animFrom);
                float x1 = sx(animTo), y1 = sy(animTo);
                float x = x0 + (x1 - x0) * e, y = y0 + (y1 - y0) * e;
                // 吃子：被吃的棋子在整段滑动期间保持可见并闪烁红圈，落子瞬间才消失，
                // 这样玩家能明确看到“到底是哪颗子被吃了”，避免“只是挪了一下却报吃”的错觉
                if (animCapturedPiece != 0 && p < 1f) {
                    drawPieceBitmap(g, animCapturedPiece, x1, y1);
                }
                drawPieceBitmap(g, animPiece, x, y);
                if (animCaptured && p < 0.6f) {
                    float a = 1f - p / 0.6f;
                    ringPaint.setStyle(Paint.Style.STROKE);
                    ringPaint.setStrokeWidth(cell * 0.07f);
                    ringPaint.setColor(Color.argb((int) (220 * a), 0xE5, 0x30, 0x20));
                    g.drawCircle(x1, y1, cell * (0.18f + 0.34f * p), ringPaint);
                }
                if (p >= 1f) {
                    animating = false;
                    Runnable r = animOnDone; animOnDone = null;
                    invalidate();
                    if (r != null) r.run();
                } else {
                    postInvalidateDelayed(16);
                }
            }
            lastError = null;
        } catch (Throwable t) {
            Crash.record("棋盘绘制", t);
            lastError = Crash.brief(t);
        }
        if (lastError != null) drawError(g);
    }

    private void drawError(Canvas g) {
        Paint e = new Paint(Paint.ANTI_ALIAS_FLAG);
        e.setColor(0xFFB00020);
        e.setStyle(Paint.Style.FILL);
        g.drawRect(0, 0, getWidth(), getHeight(), e);
        e.setColor(0xFFFFFFFF);
        e.setTextSize(Math.max(11f, getWidth() / 46f));
        e.setTypeface(Typeface.MONOSPACE);
        String[] lines = lastError.split("\n");
        float y = getHeight() * 0.12f;
        for (String ln : lines) {
            for (int i = 0; i < ln.length(); i += 46) {
                String seg = ln.substring(i, Math.min(i + 46, ln.length()));
                g.drawText(seg, 12, y, e);
                y += e.getTextSize() * 1.25f;
                if (y > getHeight() - 10) break;
            }
            if (y > getHeight() - 10) break;
        }
    }

    // ---------------- 纹理预渲染 ----------------

    private void buildTextures() {
        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0 || cell <= 0) return;
        bgBitmap = makeBgWood(w, h);
        boardBitmap = makeBoardFace();
        buildPieceCache();
    }

    /** 深色木质背景：竖向板条 + 接缝 + 波浪木纹 */
    private Bitmap makeBgWood(int w, int h) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
        Canvas c = new Canvas(bm);
        Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
        wp.setShader(new LinearGradient(0, 0, w, 0, BG_WOOD_A, BG_WOOD_B, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, wp);
        wp.setShader(null);

        Random rnd = new Random(20260501L);
        float plank = Math.max(24f, cell * 1.6f);

        // 板条明暗交替 + 接缝
        wp.setStyle(Paint.Style.FILL);
        for (float x = 0; x < w; x += plank) {
            int shade = 6 + rnd.nextInt(15); // 6..20 透明度的黑色叠加
            wp.setColor(Color.argb(shade, 20, 10, 2));
            c.drawRect(x, 0, Math.min(x + plank, w), h, wp);
            wp.setColor(Color.argb(80, 26, 13, 4));
            c.drawRect(x, 0, x + Math.max(1.2f, cell * 0.022f), h, wp);
        }

        // 波浪木纹
        wp.setStyle(Paint.Style.STROKE);
        wp.setStrokeWidth(1.2f);
        int lines = Math.max(40, (int) (w / 7));
        for (int i = 0; i < lines; i++) {
            float x = rnd.nextInt(Math.max(1, w));
            wp.setColor(Color.argb(9 + rnd.nextInt(15), 46, 26, 8));
            Path ph = new Path();
            ph.moveTo(x, -10);
            float xx = x;
            float step = Math.max(60f, h / 4f);
            for (float y = 0; y < h + step; y += step) {
                xx += (rnd.nextFloat() - 0.5f) * cell * 0.13f;
                ph.quadTo(xx + (rnd.nextFloat() - 0.5f) * 10, y + step / 2f, xx, y + step);
            }
            c.drawPath(ph, wp);
        }
        return bm;
    }

    /** 静态棋盘面：浅木底 + 横向木纹 + 网格 + 炮兵位标记 + 楚河汉界 */
    private Bitmap makeBoardFace() {
        int w = getWidth(), h = getHeight();
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        RectF face = boardFace();

        // 木面 + 投影
        Paint wp = new Paint(Paint.ANTI_ALIAS_FLAG);
        wp.setShader(new LinearGradient(face.left, face.top, face.right, face.bottom,
                BOARD_A, BOARD_B, Shader.TileMode.CLAMP));
        wp.setShadowLayer(cell * 0.12f, 0, cell * 0.07f, 0x66000000);
        c.drawRoundRect(face, cell * 0.24f, cell * 0.24f, wp);
        wp.clearShadowLayer();
        wp.setShader(null);

        // 面内横向木纹（裁剪到圆角矩形内）
        c.save();
        Path clip = new Path();
        clip.addRoundRect(face, cell * 0.24f, cell * 0.24f, Path.Direction.CW);
        c.clipPath(clip);
        Random rnd = new Random(7777L);
        Paint gp = new Paint(Paint.ANTI_ALIAS_FLAG);
        gp.setStyle(Paint.Style.STROKE);
        gp.setStrokeWidth(1.3f);
        int lines = Math.max(30, (int) (face.height() / (cell * 0.16f)));
        for (int i = 0; i < lines; i++) {
            float y = face.top + rnd.nextFloat() * face.height();
            gp.setColor(Color.argb(7 + rnd.nextInt(12), 128, 88, 44));
            Path ph = new Path();
            ph.moveTo(face.left - 6, y);
            float yy = y;
            float step = Math.max(70f, face.width() / 4f);
            for (float x = face.left; x < face.right + step; x += step) {
                yy += (rnd.nextFloat() - 0.5f) * 7;
                ph.quadTo(x + step / 2f, yy + (rnd.nextFloat() - 0.5f) * 9, x + step, yy);
            }
            c.drawPath(ph, gp);
        }
        // 河界区域略提亮
        gp.setStyle(Paint.Style.FILL);
        gp.setColor(0x12FFFFFF);
        c.drawRect(left, top + cell * 4, left + boardW, top + cell * 5, gp);
        c.restore();

        drawGrid(c);
        drawMarks(c);
        drawRiverText(c);
        return bm;
    }

    private void drawGrid(Canvas g) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, cell * 0.032f));
        p.setColor(COLOR_LINE);
        // 横线
        for (int r = 0; r < 10; r++) {
            g.drawLine(left, top + r * cell, left + boardW, top + r * cell, p);
        }
        // 竖线（河界断开）
        for (int c = 0; c < 9; c++) {
            if (c == 0 || c == 8) {
                g.drawLine(left + c * cell, top, left + c * cell, top + boardH, p);
            } else {
                g.drawLine(left + c * cell, top, left + c * cell, top + cell * 4, p);
                g.drawLine(left + c * cell, top + cell * 5, left + c * cell, top + boardH, p);
            }
        }
        // 九宫斜线（士/仕斜线走法）：上下两个九宫各一个 X
        g.drawLine(left + 3 * cell, top, left + 5 * cell, top + 2 * cell, p);
        g.drawLine(left + 5 * cell, top, left + 3 * cell, top + 2 * cell, p);
        g.drawLine(left + 3 * cell, top + 7 * cell, left + 5 * cell, top + 9 * cell, p);
        g.drawLine(left + 5 * cell, top + 7 * cell, left + 3 * cell, top + 9 * cell, p);

        // 外框加粗
        p.setStrokeWidth(Math.max(3f, cell * 0.055f));
        g.drawRect(left, top, left + boardW, top + boardH, p);
    }

    private void drawMarks(Canvas g) {
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(Math.max(2f, cell * 0.03f));
        p.setColor(COLOR_LINE);
        float o = cell * 0.12f, len = cell * 0.16f;
        int[][] near = {
                {2, 1}, {2, 7}, {7, 1}, {7, 7}
        };
        for (int[] n : near) {
            markCorner(g, n[0], n[1], -1, -1, o, len);
            markCorner(g, n[0], n[1], 1, -1, o, len);
            markCorner(g, n[0], n[1], -1, 1, o, len);
            markCorner(g, n[0], n[1], 1, 1, o, len);
        }
        int[][] edge = {
                {3, 0}, {3, 2}, {3, 4}, {3, 6}, {3, 8},
                {6, 0}, {6, 2}, {6, 4}, {6, 6}, {6, 8}
        };
        for (int[] e : edge) {
            int r = e[0], c = e[1];
            boolean leftEdge = (c == 0);
            boolean rightEdge = (c == 8);
            if (leftEdge) {
                markCorner(g, r, c, 1, -1, o, len);
                markCorner(g, r, c, 1, 1, o, len);
            } else if (rightEdge) {
                markCorner(g, r, c, -1, -1, o, len);
                markCorner(g, r, c, -1, 1, o, len);
            } else {
                markCorner(g, r, c, -1, -1, o, len);
                markCorner(g, r, c, 1, -1, o, len);
                markCorner(g, r, c, -1, 1, o, len);
                markCorner(g, r, c, 1, 1, o, len);
            }
        }
    }

    private void markCorner(Canvas g, int r, int c, int dx, int dy, float o, float len) {
        float x = left + c * cell + dx * o, y = top + r * cell + dy * o;
        g.drawLine(x, y, x + dx * len, y, p);
        g.drawLine(x, y, x, y + dy * len, p);
    }

    /** 楚河汉界：左侧“楚河”旋转 180°，右侧“漢界”正放（参照传统棋盘） */
    private void drawRiverText(Canvas g) {
        textPaint.setColor(0xFF8A5A28);
        textPaint.setTextSize(cell * 0.58f);
        textPaint.setStyle(Paint.Style.FILL_AND_STROKE);
        textPaint.setStrokeWidth(cell * 0.008f); // 轻描边加强雕刻感
        textPaint.setTypeface(kaiFont != null ? kaiFont : Typeface.create("serif", Typeface.BOLD));
        textPaint.setTextAlign(Paint.Align.CENTER);
        float cy = top + cell * 4.5f;

        // 右半：漢 界
        drawRiverChar(g, "漢", left + cell * 5.65f, cy);
        drawRiverChar(g, "界", left + cell * 6.75f, cy);

        // 左半：楚 河（旋转 180°）
        g.save();
        g.rotate(180f, left + cell * 2.2f, cy);
        drawRiverChar(g, "楚", left + cell * 1.55f, cy);
        drawRiverChar(g, "河", left + cell * 2.65f, cy);
        g.restore();
        textPaint.setStyle(Paint.Style.FILL);
    }

    /** 按字形实际边界垂直居中画一个河界字 */
    private void drawRiverChar(Canvas g, String ch, float cx, float cy) {
        Rect tb = new Rect();
        textPaint.getTextBounds(ch, 0, ch.length(), tb);
        g.drawText(ch, cx, cy - tb.exactCenterY(), textPaint);
    }

    // ---------------- 棋子预渲染 ----------------

    private void buildPieceCache() {
        float rad = cell * 0.44f;
        if (rad <= 1f) return;
        int size = Math.max(12, (int) (rad * 2f + rad * 0.5f + 1));
        for (int red = 0; red < 2; red++) {
            for (int t = 1; t <= 7; t++) {
                pieceCache[red][t - 1] = makePieceBitmap(size, rad, red == 1, t);
            }
        }
    }

    /** 单颗棋子位图：木面径向渐变 + 深木外圈 + 字周细环 + 投影 */
    private Bitmap makePieceBitmap(int size, float rad, boolean red, int type) {
        Bitmap bm = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(bm);
        float cx = size / 2f, cy = size / 2f;
        int txtColor = red ? COLOR_RED : COLOR_BLACK;

        Paint pp = new Paint(Paint.ANTI_ALIAS_FLAG);
        pp.setStyle(Paint.Style.FILL);

        // 投影
        pp.setShadowLayer(rad * 0.13f, 0, rad * 0.09f, 0x6E000000);
        pp.setColor(0xFFE8C88E);
        c.drawCircle(cx, cy, rad, pp);
        pp.clearShadowLayer();

        // 主体木面：径向渐变（左上高光 → 右下深木）
        pp.setShader(new RadialGradient(cx - rad * 0.32f, cy - rad * 0.42f, rad * 0.25f,
                0xFFFFF1CC, 0xFFE3BE80, Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, rad, pp);
        pp.setShader(null);

        // 深木外圈
        pp.setStyle(Paint.Style.STROKE);
        pp.setStrokeWidth(Math.max(1.5f, rad * 0.06f));
        pp.setColor(RIM_WOOD);
        c.drawCircle(cx, cy, rad * 0.93f, pp);

        // 边缘下侧暗弧（立体感）
        pp.setStrokeWidth(Math.max(1f, rad * 0.05f));
        pp.setColor(0x2E000000);
        c.drawCircle(cx, cy + rad * 0.035f, rad * 0.985f, pp);

        // 字周细环
        pp.setStrokeWidth(Math.max(1f, rad * 0.022f));
        pp.setColor(txtColor);
        c.drawCircle(cx, cy, rad * 0.76f, pp);

        // 文字：楷体 + 轻描边仿雕刻，并按字形实际边界精确居中
        pp.setStyle(Paint.Style.FILL_AND_STROKE);
        pp.setStrokeWidth(Math.max(1f, rad * 0.02f));
        pp.setTextSize(rad * 1.06f);
        pp.setTypeface(kaiFont != null ? kaiFont : Typeface.create("serif", Typeface.BOLD));
        String ch = (red ? DISP_RED : DISP_BLACK)[type];
        Rect tb = new Rect();
        pp.getTextBounds(ch, 0, ch.length(), tb);
        // 以字形包围盒中心对准棋子圆心，保证视觉居中
        c.drawText(ch, cx - tb.exactCenterX(), cy - tb.exactCenterY(), pp);
        return bm;
    }

    // ---------------- 高亮与棋子 ----------------

    private void drawHighlights(Canvas g) {
        p.setShader(null);
        p.clearShadowLayer();
        p.setAlpha(255); // 每次重置，避免上一帧透明度残留导致色彩闪变
        p.setStyle(Paint.Style.FILL);
        if (lastFrom >= 0 && lastTo >= 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x55E0B84A);
            drawRoundAt(g, lastFrom, cell * 0.42f);
            drawRoundAt(g, lastTo, cell * 0.42f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(cell * 0.05f);
            p.setColor(0xFFC8872E);
            drawRoundAt(g, lastFrom, cell * 0.42f);
            drawRoundAt(g, lastTo, cell * 0.42f);
            p.setStyle(Paint.Style.FILL);
        }
        if (hintFrom >= 0 && hintTo >= 0 && System.currentTimeMillis() - hintTime < 2200) {
            p.setColor(0x554FC3F7);
            drawRoundAt(g, hintFrom, cell * 0.46f);
            drawRoundAt(g, hintTo, cell * 0.46f);
        }
        if (checkSquare >= 0) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(cell * 0.06f);
            p.setColor(0x88E53935);
            g.drawCircle(sx(checkSquare), sy(checkSquare), cell * 0.44f, p);
        }
    }

    private void drawRoundAt(Canvas g, int s, float rad) {
        g.drawCircle(sx(s), sy(s), rad, p);
    }

    private void drawPieces(Canvas g) {
        p.setShader(null);
        p.clearShadowLayer();
        p.setAlpha(255);
        p.setStyle(Paint.Style.FILL);
        // 选中棋子的可落点
        for (int i = 0; i < legalFromSelected.size(); i++) {
            int to = Board.mTo(legalFromSelected.get(i)); // 取走法中的终点格
            if (to < 0 || to > 89) continue;
            float x = sx(to), y = sy(to);
            if (board.sq[to] != 0) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(cell * 0.06f);
                p.setColor(0xAA2E7D32);
                g.drawCircle(x, y, cell * 0.46f, p);
                p.setStyle(Paint.Style.FILL);
            } else {
                p.setColor(0x7733691D);
                g.drawCircle(x, y, cell * 0.13f, p);
            }
        }

        for (int s = 0; s < 90; s++) {
            if (animating && s == animTo) continue; // 滑动中的棋子单独绘制
            int pc = board.sq[s];
            if (pc == 0) continue;
            drawPiece(g, s, pc);
        }

        if (selected >= 0) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(cell * 0.055f);
            p.setColor(0xFFE3A31C);
            g.drawCircle(sx(selected), sy(selected), cell * 0.47f, p);
        }
    }

    private void drawPiece(Canvas g, int s, int pc) {
        float x = sx(s), y = sy(s);
        float rad = cell * 0.44f;
        if (rad <= 0.5f) return;
        int red = Board.isRed(pc) ? 1 : 0;
        Bitmap bm = pieceCache[red][Board.type(pc) - 1];
        if (bm == null) return;
        float half = bm.getWidth() / 2f;
        if (red == 0 && blackRotated) {
            // 黑子绕自身中心旋转180°，朝向黑方一侧（与"楚河"同款处理）
            g.save();
            g.rotate(180f, x, y);
            g.drawBitmap(bm, x - half, y - half, bp);
            g.restore();
        } else {
            g.drawBitmap(bm, x - half, y - half, bp);
        }
    }

    private int squareAt(float x, float y) {
        int cBest = -1, rBest = -1;
        float bestD = cell * 0.55f;
        for (int s = 0; s < 90; s++) {
            float dx = x - sx(s), dy = y - sy(s);
            float d = (float) Math.sqrt(dx * dx + dy * dy);
            if (d < bestD) {
                bestD = d;
                cBest = s;
            }
        }
        return cBest;
    }

    /** 当前人类可走的合法走法列表 */
    public ArrayList<Integer> legalMoves(int side) {
        ArrayList<Integer> list = new ArrayList<>(80);
        board.genLegal(side, list);
        return list;
    }

    /** 设置“人类”走子方，用于高亮可选棋子 */
    private int humanSide = Board.RED; // -1 表示双方均可操作（双人模式）
    public void setHumanSide(int s) { humanSide = s; }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        try {
            return handleTouch(e);
        } catch (Throwable t) {
            Crash.record("触摸处理", t);
            String msg = Crash.brief(t);
            try {
                android.widget.Toast.makeText(getContext(), "出错: " + msg,
                        android.widget.Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
            }
            lastError = msg;
            invalidate();
            return true;
        }
    }

    private boolean handleTouch(MotionEvent e) {
        if (!interactive) return true;
        if (e.getAction() != MotionEvent.ACTION_DOWN) return true;
        int s = squareAt(e.getX(), e.getY());
        if (s < 0) return true;
        int pc = board.sq[s];
        int side = humanSide;

        if (selected >= 0) {
            // 尝试走子
            for (int m : legalFromSelected) {
                if (Board.mTo(m) == s) {
                    int move = Board.mv(selected, s, pc);
                    clearSelection();
                    if (listener != null) listener.onPlayerMove(move);
                    return true;
                }
            }
        }
        if (pc != 0 && (side == -1 || Board.color(pc) == side)) {
            selected = s;
            legalFromSelected.clear();
            ArrayList<Integer> all = new ArrayList<>(80);
            board.genLegal(Board.color(pc), all);
            for (int m : all) if (Board.mFrom(m) == s) legalFromSelected.add(m);
            if (listener != null) listener.onTap(s);
            invalidate();
        } else {
            clearSelection();
            if (listener != null) listener.onTap(s);
        }
        return true;
    }
}
