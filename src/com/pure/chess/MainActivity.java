package com.pure.chess;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Random;

public class MainActivity extends Activity implements BoardView.Listener {

    private static final int MODE_AI = 0;
    private static final int MODE_PVP = 1;
    private static final int MODE_PUZZLE = 2;
    private static final String[] DIFF_LABELS = {"入门", "初级", "中级", "高级", "大师"};

    private FrameLayout root;
    private FrameLayout menuHolder;
    private BoardView boardView;
    private LinearLayout panelTop;
    private TextView titleView, statusView, moveListView;
    private LinearLayout navBar;
    private Button btnUndo, btnHint, btnOptions, btnRestart;
    private AlertDialog optionsDlg;

    private final Board gameBoard = new Board();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private Engine sharedEngine; // 复用，避免每步重复分配大数组
    private final Random rnd = new Random();

    private int mode = MODE_AI;
    private int aiLevel = 3;
    private int humanSide = Board.RED;
    private int turn = Board.RED;

    private final ArrayList<int[]> history = new ArrayList<>(); // {move, capturedPiece}
    private final ArrayList<Long> posHashes = new ArrayList<>(); // 局面哈希，供引擎重复判和
    private final ArrayList<String> moveTexts = new ArrayList<>();
    private boolean gameOver = false;
    private boolean thinking = false;
    private int searchToken = 0;
    private int bannerToken = 0; // 走子文字播报去重，避免多次走子互相覆盖

    private Puzzle currentPuzzle = null;
    private int puzzleIndex = 0;
    private boolean puzzleSolved = false;

    private Prefs prefs;
    private boolean soundOn = true;
    private boolean pvpBlackRotated = false;
    private int moveSpeed = 1; // 0=慢 1=中 2=快

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Crash.init(this);
        Thread.setDefaultUncaughtExceptionHandler((thread, t) -> {
            Crash.record("未捕获异常 @" + thread.getName(), t);
            try {
                Intent i = new Intent(MainActivity.this, CrashActivity.class);
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(i);
            } catch (Throwable ignored) {
            }
        });
        prefs = new Prefs(this);
        soundOn = prefs.sound;
        aiLevel = prefs.level;
        humanSide = prefs.side;
        pvpBlackRotated = prefs.blackRotated;
        moveSpeed = prefs.moveSpeed;
        buildUi();
        registerBackCallback();
        showMainMenu();
    }

    // ---------------- 返回键 / 返回手势 ----------------

    private Object backCallback; // android.window.OnBackInvokedCallback（API 33+）

    /** Android 13+ 预测性返回手势：注册系统新回调，确保返回手势一定生效 */
    private void registerBackCallback() {
        if (Build.VERSION.SDK_INT < 33) return;
        try {
            android.window.OnBackInvokedCallback cb = this::handleBack;
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, cb);
            backCallback = cb;
        } catch (Throwable t) {
            Crash.record("注册返回回调", t);
        }
    }

    @Override
    protected void onDestroy() {
        if (backCallback != null && Build.VERSION.SDK_INT >= 33) {
            try {
                getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(
                        (android.window.OnBackInvokedCallback) backCallback);
            } catch (Throwable ignored) {
            }
        }
        super.onDestroy();
    }

    /**
     * 统一处理返回：
     * 对局界面 → 弹窗确认退出到主菜单；主菜单 → 真正退出应用。
     */
    private void handleBack() {
        boolean inGame = panelTop != null && panelTop.getVisibility() == View.VISIBLE;
        if (inGame) {
            confirmExit();
        } else {
            try {
                finishAffinity();
            } catch (Throwable t) {
                finish();
            }
        }
    }

    // ---------------- 界面构建 ----------------

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private LinearLayout column;

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(0xFF2A1A0D);
        setContentView(root);

        column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        root.addView(column, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 顶栏
        panelTop = new LinearLayout(this);
        panelTop.setOrientation(LinearLayout.VERTICAL);
        panelTop.setPadding(dp(14), dp(10), dp(14), dp(6));
        panelTop.setBackgroundColor(0xFF33220F);
        column.addView(panelTop, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        panelTop.addView(row1);

        Button back = makeIconButton("‹");
        back.setOnClickListener(v -> {
            if (thinking) return;
            if (history.size() > 0 && !gameOver) {
                confirmExit();
            } else {
                showMainMenu();
            }
        });
        row1.addView(back);

        LinearLayout titleBox = new LinearLayout(this);
        titleBox.setOrientation(LinearLayout.VERTICAL);
        titleBox.setPadding(dp(10), 0, 0, 0);
        row1.addView(titleBox, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        titleView = new TextView(this);
        titleView.setTextColor(0xFFF3E5C8);
        titleView.setTextSize(16);
        titleView.setTypeface(Typeface.create("serif", Typeface.BOLD));
        titleBox.addView(titleView);

        statusView = new TextView(this);
        statusView.setTextColor(0xFFC0A883);
        statusView.setTextSize(12);
        titleBox.addView(statusView);

        // 底部操作栏（棋盘下方，便于单手操作）
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(dp(8), dp(8), dp(8), dp(12));
        navBar.setBackgroundColor(0xFF33220F);
        navBar.setGravity(Gravity.CENTER);

        btnUndo = makeBarButton("悔棋");
        btnUndo.setOnClickListener(v -> undoMove());
        navBar.addView(btnUndo, barLp());

        btnHint = makeBarButton("提示");
        btnHint.setOnClickListener(v -> doHint());
        navBar.addView(btnHint, barLp());

        btnOptions = makeBarButton("选项");
        btnOptions.setOnClickListener(v -> showOptions());
        navBar.addView(btnOptions, barLp());

        btnRestart = makeBarButton("重开");
        btnRestart.setOnClickListener(v -> {
            if (mode == MODE_PUZZLE) {
                startPuzzle(puzzleIndex);
            } else {
                newGame(mode, aiLevel, humanSide);
            }
        });
        navBar.addView(btnRestart, barLp());

        boardView = new BoardView(this);
        boardView.setListener(this);
        boardView.setMoveSpeed(moveSpeed);
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        column.addView(boardView, bp);
        // 操作栏放到棋盘下方
        column.addView(navBar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        Snd.init(this);
        Snd.setEnabled(this, soundOn);
    }

    private LinearLayout.LayoutParams barLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(4), 0, dp(4), 0);
        return lp;
    }

    private Button makeIconButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(22);
        b.setTextColor(0xFFF3E5C8);
        b.setPadding(0, 0, 0, dp(2));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF55402A);
        gd.setCornerRadius(dp(10));
        b.setBackground(gd);
        b.setMinWidth(dp(36));
        b.setMinimumWidth(dp(36));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(38), dp(38));
        b.setLayoutParams(lp);
        return b;
    }

    private Button makeBarButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(16);
        b.setTextColor(0xFFF3E5C8);
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF55402A);
        gd.setCornerRadius(dp(12));
        gd.setStroke(dp(1), 0xFF6B5236);
        b.setBackground(gd);
        b.setPadding(dp(4), dp(8), dp(4), dp(8));
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setHeight(dp(52));
        return b;
    }

    // ---------------- 主菜单 ----------------

    private void showMainMenu() {
        searchToken++;
        thinking = false;
        gameOver = true;
        boardView.setInteractive(false);
        panelTop.setVisibility(View.GONE);
        navBar.setVisibility(View.GONE);
        boardView.setVisibility(View.GONE);
        if (menuHolder != null && menuHolder.getParent() != null) {
            root.removeView(menuHolder);
        }
        menuHolder = new FrameLayout(this);
        root.addView(menuHolder, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(dp(22), dp(36), dp(22), dp(28));
        sv.addView(wrap);
        menuHolder.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        TextView logo = new TextView(this);
        logo.setText("中国象棋");
        logo.setTextSize(34);
        logo.setTextColor(0xFFF0DCB0);
        logo.setTypeface(Typeface.create("serif", Typeface.BOLD));
        logo.setGravity(Gravity.CENTER);
        wrap.addView(logo);

        TextView sub = new TextView(this);
        sub.setText("纯净离线版 · 打开即玩");
        sub.setTextSize(13);
        sub.setTextColor(0xFFB49B77);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(6), 0, dp(26));
        wrap.addView(sub);

        // 装饰棋盘缩略图
        BoardView thumb = new BoardView(this);
        Board tb = new Board();
        tb.setupInitial();
        thumb.reset(tb);
        thumb.setInteractive(false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(230));
        tp.setMargins(0, 0, 0, dp(20));
        wrap.addView(thumb, tp);

        wrap.addView(menuBig("人机对战", "和电脑下一盘 · 难度与执子在棋局内设置", () -> newGame(MODE_AI, prefs.level, prefs.side)));
        wrap.addView(menuBig("双人对战", "同一台手机，两人轮流走棋", () -> newGame(MODE_PVP, 0, Board.RED)));
        wrap.addView(menuBig("残局挑战", Puzzle.RED.length + " 个经典杀局，从一步杀到四步杀", () -> choosePuzzle()));
        wrap.addView(menuBig("玩法说明", "走法规则、功能操作一览", () -> showHelp()));
        wrap.addView(menuBig("诊断信息", "查看上次崩溃原因，便于排查问题", () -> {
            Intent i = new Intent(MainActivity.this, CrashActivity.class);
            startActivity(i);
        }));

        TextView foot = new TextView(this);
        foot.setText("v2.12 · 全离线运行 · 无广告 · 无登录 · 不收集任何信息");
        foot.setTextSize(11);
        foot.setTextColor(0xFF8A7458);
        foot.setGravity(Gravity.CENTER);
        foot.setPadding(0, dp(22), 0, dp(8));
        wrap.addView(foot);
    }

    private View menuBig(String title, String desc, Runnable action) {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(0xFF3D2A18);
        gd.setCornerRadius(dp(14));
        gd.setStroke(dp(1), 0xFF5A412A);
        box.setBackground(gd);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(12));
        box.setLayoutParams(lp);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(18);
        t.setTextColor(0xFFF0DCB0);
        t.setTypeface(Typeface.create("serif", Typeface.BOLD));
        box.addView(t);

        TextView d = new TextView(this);
        d.setText(desc);
        d.setTextSize(12);
        d.setTextColor(0xFFB49B77);
        d.setPadding(0, dp(3), 0, 0);
        box.addView(d);

        box.setOnClickListener(v -> action.run());
        return box;
    }

    // 对局内「选项」抽屉：难度 / 执子先行 / 音效，按模式自适应
    private void showOptions() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(10));

        if (mode == MODE_AI) {
            TextView hl = new TextView(this);
            hl.setText("难度（改后即时生效）");
            hl.setTextSize(13);
            hl.setTextColor(0xFFB49B77);
            box.addView(hl);
            box.addView(makeSeg(DIFF_LABELS, aiLevel, idx -> {
                aiLevel = idx;
                prefs.level = idx;
                prefs.save();
                updateStatus();
            }));

            TextView hs = new TextView(this);
            hs.setText("执子先行（切换将重开本局）");
            hs.setTextSize(13);
            hs.setTextColor(0xFFB49B77);
            hs.setPadding(0, dp(12), 0, 0);
            box.addView(hs);
            String[] sideLabels = {"执红先行", "执黑后行"};
            box.addView(makeSeg(sideLabels, humanSide == Board.RED ? 1 : 2, idx -> {
                int side = idx == 1 ? Board.RED : 0;
                if (side != humanSide) {
                    humanSide = side;
                    prefs.side = side;
                    prefs.save();
                    newGame(MODE_AI, aiLevel, humanSide);
                    Toast.makeText(MainActivity.this,
                            side == Board.RED ? "已切换为执红先行，重新开局" : "已切换为执黑后行，重新开局",
                            Toast.LENGTH_SHORT).show();
                    if (optionsDlg != null) optionsDlg.dismiss();
                }
            }));
        }

        TextView hsound = new TextView(this);
        hsound.setText("音效");
        hsound.setTextSize(13);
        hsound.setTextColor(0xFFB49B77);
        hsound.setPadding(0, dp(12), 0, 0);
        box.addView(hsound);
        box.addView(makeToggle("音效开关", soundOn, on -> {
            soundOn = on;
            prefs.sound = on;
            prefs.save();
            Snd.setEnabled(this, on);
        }));

        TextView hsp = new TextView(this);
        hsp.setText("走子动画速度（看不清时可调慢）");
        hsp.setTextSize(13);
        hsp.setTextColor(0xFFB49B77);
        hsp.setPadding(0, dp(12), 0, 0);
        box.addView(hsp);
        box.addView(makeSeg(new String[]{"慢", "中", "快"},
                moveSpeed == 0 ? 1 : (moveSpeed == 2 ? 3 : 2),
                idx -> {
                    moveSpeed = idx == 1 ? 0 : (idx == 3 ? 2 : 1);
                    prefs.moveSpeed = moveSpeed;
                    prefs.save();
                    boardView.setMoveSpeed(moveSpeed);
                }));

        if (mode == MODE_PVP) {
            TextView hblack = new TextView(this);
            hblack.setText("黑棋方向（面对面时开启）");
            hblack.setTextSize(13);
            hblack.setTextColor(0xFFB49B77);
            hblack.setPadding(0, dp(12), 0, 0);
            box.addView(hblack);
            box.addView(makeToggle("黑棋旋转180°", pvpBlackRotated, on -> {
                pvpBlackRotated = on;
                prefs.blackRotated = on;
                prefs.save();
                boardView.setBlackRotated(on);
            }));
        }

        AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle(mode == MODE_AI ? "对局选项" : "选项")
                .setView(box)
                .setPositiveButton("完成", null)
                .create();
        optionsDlg = dlg;
        dlg.show();
        Window w = dlg.getWindow();
        if (w != null) {
            w.setGravity(Gravity.BOTTOM);
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
    }

    /** 分段选择器（1-based 选中项），点按即时高亮当前项 */
    private LinearLayout makeSeg(String[] labels, int selected, IntCho cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, 0);
        Button[] btns = new Button[labels.length];
        for (int i = 0; i < labels.length; i++) {
            final int idx = i + 1;
            Button b = new Button(this);
            b.setText(labels[i]);
            b.setAllCaps(false);
            b.setTextSize(13);
            b.setHeight(dp(40));
            b.setPadding(dp(4), 0, dp(4), 0);
            btns[i] = b;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            row.addView(b, lp);
            b.setOnClickListener(v -> {
                cb.choose(idx);
                for (int j = 0; j < btns.length; j++) paintSeg(btns[j], j + 1 == idx);
            });
        }
        for (int j = 0; j < btns.length; j++) paintSeg(btns[j], j + 1 == selected);
        return row;
    }

    private void paintSeg(Button b, boolean sel) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(sel ? 0xFF8A5A28 : 0xFF55402A);
        g.setCornerRadius(dp(8));
        g.setStroke(dp(1), 0xFF6B5236);
        b.setBackground(g);
        b.setTextColor(sel ? 0xFFF7E9CC : 0xFFF3E5C8);
    }

    /** 开关行 */
    private LinearLayout makeToggle(String label, boolean checked, BoolCho cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(6), 0, 0);
        TextView t = new TextView(this);
        t.setText(label);
        t.setTextSize(15);
        t.setTextColor(0xFFF3E5C8);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Button tg = new Button(this);
        tg.setAllCaps(false);
        tg.setTextSize(14);
        tg.setHeight(dp(40));
        tg.setPadding(dp(20), 0, dp(20), 0);
        final boolean[] st = {checked};
        Runnable paint = () -> {
            GradientDrawable g = new GradientDrawable();
            g.setColor(st[0] ? 0xFF3E7D4A : 0xFF55402A);
            g.setCornerRadius(dp(8));
            g.setStroke(dp(1), 0xFF6B5236);
            tg.setBackground(g);
            tg.setTextColor(0xFFF3E5C8);
            tg.setText(st[0] ? "开" : "关");
        };
        paint.run();
        tg.setOnClickListener(v -> {
            st[0] = !st[0];
            paint.run();
            cb.choose(st[0]);
        });
        row.addView(tg);
        return row;
    }

    private interface IntCho { void choose(int idx); }
    private interface BoolCho { void choose(boolean on); }

    private void choosePuzzle() {
        String[] items = new String[Puzzle.RED.length];
        for (int i = 0; i < Puzzle.RED.length; i++) {
            Puzzle pz = Puzzle.RED[i];
            items[i] = pz.name + "   " + star(pz.level);
        }
        new AlertDialog.Builder(this)
                .setTitle("残局挑战（红方先行）")
                .setItems(items, (d, which) -> startPuzzle(which))
                .setNegativeButton("取消", null)
                .show();
    }

    private String star(int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 5; i++) sb.append(i < n ? "★" : "☆");
        return sb.toString();
    }

    private void showHelp() {
        String txt =
                "【走法】\n" +
                        "· 点自己棋子选中，再点目标点落子，绿色圆点为可走位置。\n" +
                        "· 车走直线，马走日（有马腿），象走田（塞象眼，不过河）。\n" +
                        "· 炮吃子需隔一个棋子；士走斜线；将帅走九宫；兵过河可横走。\n" +
                        "· 将帅不能照面，被将军时必须应将，无子可动或将被吃即负。\n\n" +
                        "【功能】\n" +
                        "· 悔棋：撤回自己的一步（人机模式会连同电脑的一步一起退回）。\n" +
                        "· 提示：让人工智能推荐一手棋，高亮显示。\n" +
                        "· 音效：落子为棋子磕木板的碰撞声，吃子报「吃」，将军报「将军」，可随时开关。\n" +
                        "· 残局挑战：红方先行，将死黑方即通关，可申请提示。\n\n" +
                        "【隐私】\n" +
                        "本应用完全离线运行，不需要登录，不含广告，不申请网络权限，不收集任何个人数据。";
        new AlertDialog.Builder(this)
                .setTitle("玩法说明")
                .setMessage(txt)
                .setPositiveButton("知道了", null)
                .show();
    }

    // ---------------- 棋局控制 ----------------

    private void newGame(int m, int level, int side) {
        searchToken++;
        mode = m;
        if (m == MODE_AI) {
            aiLevel = level;
            humanSide = side;
        } else if (m == MODE_PVP) {
            humanSide = -1; // 双人均可操作；不要覆盖 aiLevel，避免污染人机设置
        }
        gameBoard.setupInitial();
        resetCommon();
        boardView.setHumanSide(humanSide);
        boardView.setFlipped(m == MODE_AI && humanSide == 0);
        boardView.setBlackRotated(m == MODE_PVP && pvpBlackRotated);
        boardView.reset(gameBoard);
        boardView.setInteractive(true);
        showGameChrome();
        turn = Board.RED;
        Crash.step("开局 mode=" + m + " level=" + level);
        updateStatus();
        if (mode == MODE_AI && humanSide != turn) {
            startAiTurn();
        }
    }

    private void startPuzzle(int index) {
        searchToken++;
        mode = MODE_PUZZLE;
        puzzleIndex = index;
        currentPuzzle = Puzzle.RED[index];
        gameBoard.copyFrom(currentPuzzle.toBoard());
        resetCommon();
        humanSide = Board.RED;
        turn = Board.RED;
        boardView.setHumanSide(Board.RED);
        boardView.setFlipped(false);
        boardView.reset(gameBoard);
        boardView.setInteractive(true);
        showGameChrome();
        updateStatus();
    }

    private void resetCommon() {
        history.clear();
        moveTexts.clear();
        posHashes.clear();
        gameOver = false;
        thinking = false;
        puzzleSolved = false;
        boardView.clearSelection();
    }

    private void showGameChrome() {
        if (menuHolder != null && menuHolder.getParent() != null) {
            root.removeView(menuHolder);
            menuHolder = null;
        }
        panelTop.setVisibility(View.VISIBLE);
        navBar.setVisibility(View.VISIBLE);
        boardView.setVisibility(View.VISIBLE);
        boardView.setInteractive(true);
    }

    private void updateStatus() {
        if (mode == MODE_PUZZLE) {
            titleView.setText("残局 · " + currentPuzzle.name);
            if (gameOver) {
                statusView.setText(puzzleSolved ? "通关！将死黑方 ✔" : "黑方脱逃，可重开再试");
            } else {
                statusView.setText("红方先行 · 将死黑方即胜");
            }
        } else if (mode == MODE_PVP) {
            titleView.setText("双人对战");
            statusView.setText(gameOver ? "对局结束" : (turn == Board.RED ? "轮到红方" : "轮到黑方"));
        } else {
            titleView.setText("人机对战 · " + levelName(aiLevel));
            if (gameOver) {
                statusView.setText("对局结束");
            } else if (thinking) {
                statusView.setText("电脑思考中…");
            } else {
                statusView.setText(turn == humanSide ? "轮到你走（" + (turn == Board.RED ? "红方" : "黑方") + "）"
                        : "电脑走棋中…");
            }
        }
        btnUndo.setEnabled(history.size() > 0 && !thinking);
        btnHint.setEnabled(!thinking && !gameOver);
        btnUndo.setAlpha(history.size() > 0 && !thinking ? 1f : 0.45f);
        btnHint.setAlpha(!thinking && !gameOver ? 1f : 0.45f);
    }

    private String levelName(int lv) {
        String[] n = {"", "入门", "初级", "中级", "高级", "大师"};
        return n[Math.max(1, Math.min(5, lv))];
    }

    // ---------------- 走子 ----------------

    private boolean isHumanTurn() {
        if (gameOver || thinking) return false;
        if (mode == MODE_PVP) return true;
        if (mode == MODE_PUZZLE) return turn == Board.RED;
        return turn == humanSide;
    }

    @Override
    public void onTap(int square) {
        if (isHumanTurn()) Snd.tap(this);
    }

    @Override
    public void onPlayerMove(int move) {
        if (!isHumanTurn()) return;
        Crash.step("玩家走子 move=" + move);
        try {
            applyMove(move);
            if (gameOver) return;
            if (mode == MODE_AI && turn != humanSide) {
                startAiTurn();
            }
        } catch (Throwable t) {
            Crash.record("onPlayerMove", t);
            Toast.makeText(this, "走子出错: " + t, Toast.LENGTH_LONG).show();
        }
    }

    private void applyMove(int move) {
        int from = Board.mFrom(move), to = Board.mTo(move);
        if (from < 0 || from > 89 || to < 0 || to > 89) return;
        int moverPiece = gameBoard.sq[from];
        Crash.step("applyMove from=" + from + " to=" + to + " pc=" + moverPiece);
        String txt = Board.moveText(gameBoard, move);
        int captured = gameBoard.make(move);
        history.add(new int[]{move, captured});
        moveTexts.add(txt);
        int mover = Board.color(gameBoard.sq[to]);
        turn = mover == Board.RED ? 0 : Board.RED;
        Crash.step("记谱=" + txt);
        boardView.reset(gameBoard);          // 同步显示棋盘（关键）
        boardView.setLastMove(from, to);
        Crash.step("setLastMove ok");
        checkEndState();
        Crash.step("checkEndState ok turn=" + turn);
        posHashes.add(Engine.hashOf(gameBoard, turn));
        updateStatus();

        // 滑动动画 + 落子音效/播报：统一在棋子“落地”瞬间触发，与视觉吃子同步，
        // 避免“声音/文字已报吃、棋子却还在滑动”的错位感
        final int mp = moverPiece, cap = captured;
        final String ftxt = txt;
        Runnable onDone = () -> {
            boardView.setInteractive(!gameOver && isHumanTurn());
            if (cap != 0) Snd.capture(MainActivity.this);
            else Snd.move(MainActivity.this);
            Crash.step("音效 ok captured=" + cap);
            if (mode == MODE_AI && Board.color(mp) != humanSide) {
                showMoveBanner("电脑：" + ftxt + (cap != 0 ? "（吃）" : ""));
            } else if (mode == MODE_PVP) {
                showMoveBanner((Board.color(mp) == Board.RED ? "红方" : "黑方") + "：" + ftxt);
            }
        };
        boardView.animateMove(from, to, mp, cap, onDone);
    }

    private void checkEndState() {
        boolean hasMove = gameBoard.hasLegalMove(turn);
        if (!hasMove) {
            boolean checked = gameBoard.inCheck(turn);
            gameOver = true;
            boardView.setInteractive(false);
            String winner = turn == Board.RED ? "黑方" : "红方";
            if (mode == MODE_PUZZLE) {
                if (turn == 0 && checked) puzzleSolved = true;
                showResult(puzzleSolved ? "通关成功！" : "黑方已无棋可走",
                        puzzleSolved ? "漂亮的杀局，将死黑方！" : "这局失败了，再试一次吧。");
            } else {
                showResult("绝杀！" + winner + "胜",
                        checked ? "对方被将死，无子可应。" : "对方无子可动（困毙），判负。");
            }
            updateStatus();
            return;
        }
        if (gameBoard.inCheck(turn)) {
            Snd.check(this);
        }
        if (mode == MODE_PUZZLE && turn == 0) {
            // 黑方由电脑应着
            startAiTurn();
        }
    }

    private int lastFrom() { return history.isEmpty() ? -1 : Board.mFrom(history.get(history.size() - 1)[0]); }
    private int lastTo() { return history.isEmpty() ? -1 : Board.mTo(history.get(history.size() - 1)[0]); }

    private void showResult(String title, String msg) {
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("再来一局", (d, w) -> {
                    if (mode == MODE_PUZZLE) startPuzzle(puzzleIndex);
                    else newGame(mode, aiLevel, humanSide);
                })
                .setNegativeButton("返回菜单", (d, w) -> showMainMenu())
                .setCancelable(false)
                .show();
    }

    // ---------------- 电脑思考 ----------------

    private void startAiTurn() {
        if (gameOver) return;
        thinking = true;
        updateStatus();
        boardView.setInteractive(false);
        final int token = ++searchToken;

        final int side = turn;
        final int level = mode == MODE_PUZZLE ? 3 : aiLevel;
        Crash.step("AI开始 side=" + side + " level=" + level);
        final Board snapshot = new Board();
        snapshot.copyFrom(gameBoard);

        Thread t = new Thread(() -> {
            int move = -1;
            long t0 = System.currentTimeMillis();
            try {
                if (sharedEngine == null) sharedEngine = new Engine();
                sharedEngine.setGameHistory(toLongArray(posHashes));
                move = sharedEngine.search(level, side, snapshot);
            } catch (Throwable ex) {
                Crash.record("AI搜索", ex);
            }
            Crash.step("AI返回 move=" + move + " 耗时=" + (System.currentTimeMillis() - t0) + "ms");
            long cost = System.currentTimeMillis() - t0;
            long minThink = mode == MODE_PUZZLE ? 250 : 380;
            long wait = Math.max(0, minThink - cost);
            if (wait > 0) {
                try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
            }
            final int mv = move;
            ui.post(() -> {
                try {
                    if (token != searchToken) return;
                    thinking = false;
                    if (mv < 0) {
                        updateStatus();
                        return;
                    }
                    Crash.step("AI落子 " + mv);
                    applyMove(mv);
                } catch (Throwable ex) {
                    Crash.record("AI落子", ex);
                }
            });
        }, "ai-think");
        t.setPriority(Thread.NORM_PRIORITY);
        t.start();
    }

    // ---------------- 悔棋 / 提示 ----------------

    private void undoMove() {
        if (thinking || history.isEmpty()) return;
        if (mode == MODE_PUZZLE) {
            // 残局：退回自己上一步（连同电脑应着）
            while (!history.isEmpty()) {
                int[] h = history.remove(history.size() - 1);
                moveTexts.remove(moveTexts.size() - 1);
                gameBoard.unmake(h[0], h[1]);
                int side = Board.color(gameBoard.sq[Board.mFrom(h[0])]);
                turn = side;
                if (turn == Board.RED) break;
            }
            gameOver = false;
            puzzleSolved = false;
            while (posHashes.size() > history.size()) posHashes.remove(posHashes.size() - 1);
            boardView.reset(gameBoard);
            boardView.setInteractive(true);
            if (!history.isEmpty()) {
                boardView.setLastMove(lastFrom(), lastTo());
            }
            updateStatus();
            return;
        }
        if (mode == MODE_AI) {
            // 撤回到自己走棋前
            while (!history.isEmpty()) {
                int[] h = history.remove(history.size() - 1);
                moveTexts.remove(moveTexts.size() - 1);
                gameBoard.unmake(h[0], h[1]);
                int side = Board.color(gameBoard.sq[Board.mFrom(h[0])]);
                turn = side;
                if (turn == humanSide) break;
            }
        } else {
            int[] h = history.remove(history.size() - 1);
            moveTexts.remove(moveTexts.size() - 1);
            gameBoard.unmake(h[0], h[1]);
            turn = Board.color(gameBoard.sq[Board.mFrom(h[0])]);
        }
        gameOver = false;
        searchToken++;
        while (posHashes.size() > history.size()) posHashes.remove(posHashes.size() - 1);
        boardView.reset(gameBoard);
        boardView.setInteractive(true);
        if (!history.isEmpty()) boardView.setLastMove(lastFrom(), lastTo());
        updateStatus();
    }

    private void doHint() {
        if (thinking || gameOver) return;
        thinking = true;
        updateStatus();
        final int token = ++searchToken;
        final int side = turn;
        final Board snapshot = new Board();
        snapshot.copyFrom(gameBoard);
        Thread t = new Thread(() -> {
            if (sharedEngine == null) sharedEngine = new Engine();
            sharedEngine.setGameHistory(toLongArray(posHashes));
            int mv = sharedEngine.search(4, side, snapshot);
            ui.post(() -> {
                if (token != searchToken) {
                    thinking = false;
                    return;
                }
                thinking = false;
                if (mv >= 0) {
                    boardView.showHint(Board.mFrom(mv), Board.mTo(mv));
                    String txt = Board.moveText(snapshot, mv);
                    Toast.makeText(this, "建议：" + txt, Toast.LENGTH_SHORT).show();
                }
                updateStatus();
            });
        });
        t.start();
    }

    private void confirmExit() {
        new AlertDialog.Builder(this)
                .setTitle("退出对局？")
                .setMessage("当前对局进度会丢失。")
                .setPositiveButton("退出", (d, w) -> showMainMenu())
                .setNegativeButton("继续下棋", null)
                .show();
    }

    @Override
    public void onBackPressed() {
        // 兜底：旧系统走这里，新系统走 OnBackInvokedCallback，逻辑一致
        handleBack();
    }

    /** 走子文字播报：顶栏短暂显示记谱，约 1.3 秒后恢复常规状态 */
    private void showMoveBanner(String text) {
        bannerToken++;
        final int my = bannerToken;
        statusView.setText(text);
        statusView.setTextColor(0xFFF0DCB0);
        ui.postDelayed(() -> {
            if (my == bannerToken) updateStatus();
        }, 1300);
    }

    private static long[] toLongArray(ArrayList<Long> list) {
        long[] arr = new long[list.size()];
        for (int i = 0; i < list.size(); i++) arr[i] = list.get(i);
        return arr;
    }

    // ---------------- 偏好存储 ----------------

    static class Prefs {
        private final SharedPreferences sp;
        int level = 3;
        int side = Board.RED;
        boolean sound = true;
        boolean blackRotated = false;
        int moveSpeed = 1;

        Prefs(Context c) {
            sp = c.getSharedPreferences("pure_chess", Context.MODE_PRIVATE);
            level = sp.getInt("level", 3);
            side = sp.getInt("side", Board.RED);
            sound = sp.getBoolean("sound", true);
            blackRotated = sp.getBoolean("blackRotated", false);
            moveSpeed = sp.getInt("moveSpeed", 1);
        }

        void save() {
            sp.edit().putInt("level", level).putInt("side", side)
                    .putBoolean("sound", sound).putBoolean("blackRotated", blackRotated)
                    .putInt("moveSpeed", moveSpeed).apply();
        }
    }
}
