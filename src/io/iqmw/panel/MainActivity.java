package io.iqmw.panel;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.InputStreamReader;

public class MainActivity extends Activity {

    static final String VERSION = "3.7";

    private TextView statusView;
    private TextView logView;
    private Button btnOn;
    private Button btnOff;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean rootOk = false;
    private String lastAll = "";

    private int dp(float v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private GradientDrawable card(int color, float radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radius);
        return d;
    }

    private int mode() {
        try {
            int v = Settings.Global.getInt(getContentResolver(), "iqmw_block", 0);
            return (v < 0 || v > 3) ? 0 : v;
        } catch (Throwable t) {
            return 0;
        }
    }

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Color.parseColor("#F3F5F7"));

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(16), dp(24), dp(16), dp(24));
        scroll.addView(root, new ViewGroup.LayoutParams(-1, -2));

        TextView title = new TextView(this);
        title.setText("小窗探针 3.7");
        title.setTextSize(22);
        title.setTextColor(Color.parseColor("#1A1A1A"));
        title.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("在 LSPosed 里勾选「多任务」和「系统框架」，这里开关，改完立刻生效");
        sub.setTextSize(13);
        sub.setTextColor(Color.parseColor("#7A7F87"));
        sub.setPadding(0, dp(6), 0, dp(14));
        root.addView(sub);

        statusView = new TextView(this);
        statusView.setTextSize(14);
        statusView.setTextColor(Color.parseColor("#1A1A1A"));
        statusView.setPadding(dp(14), dp(14), dp(14), dp(14));
        statusView.setBackground(card(Color.WHITE, dp(12)));
        statusView.setText("正在读取状态…");
        root.addView(statusView);

        LinearLayout row1 = row();
        btnOn = button("系统拦", false, new Runnable() {
            public void run() {
                setMode(3);
            }
        });
        btnOff = button("关闭", false, new Runnable() {
            public void run() {
                setMode(0);
            }
        });
        row1.addView(btnOn);
        row1.addView(btnOff);
        root.addView(row1);

        LinearLayout row2 = row();
        row2.addView(button("复制日志", false, new Runnable() {
            public void run() {
                copyLog();
            }
        }));
        row2.addView(button("精简日志", true, new Runnable() {
            public void run() {
                copyBrief();
            }
        }));
        row2.addView(button("刷新状态", false, new Runnable() {
            public void run() {
                refresh();
            }
        }));
        row2.addView(button("清空日志", false, new Runnable() {
            public void run() {
                work("logcat -c", "日志已清空");
            }
        }));
        root.addView(row2);

        TextView logTitle = new TextView(this);
        logTitle.setText("最近日志");
        logTitle.setTextSize(13);
        logTitle.setTextColor(Color.parseColor("#7A7F87"));
        logTitle.setPadding(dp(2), dp(18), 0, dp(8));
        root.addView(logTitle);

        logView = new TextView(this);
        logView.setTextSize(11);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(Color.parseColor("#2B3138"));
        logView.setPadding(dp(12), dp(12), dp(12), dp(12));
        logView.setBackground(card(Color.WHITE, dp(12)));
        logView.setTextIsSelectable(true);
        logView.setText("（等待抓取）");
        root.addView(logView);

        TextView sign = new TextView(this);
        sign.setText("作者：酷安 @ AAA国服第一暮蝶　·　免费发布，禁止倒卖");
        sign.setTextSize(12);
        sign.setTextColor(Color.parseColor("#9AA0A8"));
        sign.setGravity(Gravity.CENTER);
        sign.setPadding(0, dp(18), 0, dp(6));
        root.addView(sign);

        setContentView(scroll);

        new Thread(new Runnable() {
            public void run() {
                String id = sh("id");
                rootOk = id.contains("uid=0");
                refreshNow();
            }
        }).start();
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        r.setLayoutParams(lp);
        return r;
    }

    private Button button(String text, boolean primary, final Runnable action) {
        Button btn = new Button(this);
        btn.setText(text);
        btn.setTextSize(14);
        btn.setAllCaps(false);
        btn.setGravity(Gravity.CENTER);
        paint(btn, primary);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.rightMargin = dp(5);
        lp.leftMargin = dp(5);
        btn.setLayoutParams(lp);
        btn.setOnClickListener(new View.OnClickListener() {
            public void onClick(View v) {
                action.run();
            }
        });
        return btn;
    }

    private void paint(Button btn, boolean primary) {
        if (primary) {
            btn.setTextColor(Color.WHITE);
            btn.setBackground(card(Color.parseColor("#2E7CF6"), dp(10)));
        } else {
            btn.setTextColor(Color.parseColor("#2E7CF6"));
            btn.setBackground(card(Color.parseColor("#E8F0FE"), dp(10)));
        }
    }

    private void highlight() {
        boolean on = mode() != 0;
        paint(btnOn, on);
        paint(btnOff, !on);
    }

    private void setMode(final int val) {
        new Thread(new Runnable() {
            public void run() {
                String out = sh("settings put global iqmw_block " + val);
                final boolean ok = mode() == val;
                final String msg = ok ? (val == 0 ? "已关闭拦截" : "已开启拦截") : ("写入失败 " + out.trim());
                ui.post(new Runnable() {
                    public void run() {
                        Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
                    }
                });
                refreshNow();
            }
        }).start();
    }

    private void copyLog() {
        final String text = lastAll;
        if (text == null || text.length() == 0) {
            Toast.makeText(this, "还没有内容可复制", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText("IQMW", text));
            Toast.makeText(this, "已复制，去粘贴给开发者", Toast.LENGTH_SHORT).show();
        } catch (Throwable t) {
            Toast.makeText(this, "复制失败：" + t, Toast.LENGTH_SHORT).show();
        }
    }

    // 精简日志：只留“放行/跳过/提示”三种关键事件，压到 300 字以内，方便直接贴私信
    private void copyBrief() {
        new Thread(new Runnable() {
            public void run() {
                String raw = sh("logcat -d -s IQMW | tail -n 300");
                StringBuilder sb = new StringBuilder();
                sb.append("v").append(VERSION).append(" mode=").append(mode()).append(" ");
                String[] ls = raw.split("\n");
                int from = Math.max(0, ls.length - 80);
                int added = 0;
                for (int i = from; i < ls.length && added < 12; i++) {
                    String l = ls[i];
                    if (l.indexOf("IQMW") < 0) continue;
                    if (l.indexOf("[TIP]") >= 0) {
                        sb.append("|T ");
                        added++;
                        continue;
                    }
                    if (l.indexOf("[DIAG]") >= 0) {
                        int at = l.indexOf("[DIAG]") + 7;
                        String tail = l.substring(at).trim();
                        int sp = tail.indexOf(' ');
                        sb.append("|D ").append(shortName(sp > 0 ? tail.substring(0, sp) : tail)).append(' ');
                        added++;
                        continue;
                    }
                    if (l.indexOf("[SYS] maxShowNum") >= 0) {
                        sb.append("|M ");
                        added++;
                        continue;
                    }
                    String flag = null;
                    String key = null;
                    if (l.indexOf("[SYS] allow") >= 0) { flag = "|A "; key = "allow "; }
                    else if (l.indexOf("[SYS] skip") >= 0) { flag = "|S "; key = "skip "; }
                    if (flag == null) continue;
                    int at = l.indexOf(key);
                    String tail = at >= 0 ? l.substring(at + key.length()) : "";
                    int sp = tail.indexOf(' ');
                    String name = sp > 0 ? tail.substring(0, sp) : tail;
                    sb.append(flag).append(shortName(name)).append(' ');
                    added++;
                }
                if (sb.length() > 290) sb.setLength(290);
                final String text = sb.toString().trim();
                ui.post(new Runnable() {
                    public void run() {
                        try {
                            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("IQMW", text));
                            Toast.makeText(MainActivity.this, "精简日志已复制（" + text.length() + " 字）",
                                    Toast.LENGTH_SHORT).show();
                        } catch (Throwable t) {
                            Toast.makeText(MainActivity.this, "复制失败：" + t, Toast.LENGTH_SHORT).show();
                        }
                    }
                });
            }
        }).start();
    }

    private static String shortName(String n) {
        if (n == null) return "";
        if (n.startsWith("minimizeCurrentVisibleFreeformTaskIfNeed")) return "minIfNeed";
        if (n.startsWith("miniFreeformAllCurrentFreeformTask")) return "miniAll";
        if (n.startsWith("minimizeAllCurrentFreeformTask")) return "minAll";
        if (n.startsWith("fillFreeFormMinimizeTransitionInfo")) return "fillInfo";
        if (n.startsWith("setPendingFreeformMiniWindowMode")) return "pendMini";
        if (n.startsWith("setPendingLandscapeFreeformMode")) return "pendLand";
        return n.length() > 12 ? n.substring(0, 12) : n;
    }

    private void work(final String cmd, final String done) {        new Thread(new Runnable() {
            public void run() {
                sh(cmd);
                ui.post(new Runnable() {
                    public void run() {
                        Toast.makeText(MainActivity.this, done, Toast.LENGTH_SHORT).show();
                    }
                });
                refreshNow();
            }
        }).start();
    }

    private void refresh() {
        new Thread(new Runnable() {
            public void run() {
                refreshNow();
            }
        }).start();
    }

    private void refreshNow() {
        final int m = mode();
        final boolean on = m != 0;
        final String log = sh("logcat -d -s IQMW | tail -n 300");

        int total = 0, blocks = 0, loaded = 0, hooks = 0, patches = 0;
        String version = "";
        boolean sawOn = false, sawOff = false;
        int beats = 0;
        String beatMode = "";
        String[] lines = log.split("\n");
        for (String l : lines) {
            if (l.indexOf("IQMW") < 0) continue;
            total++;
            if (l.indexOf("[BLOCK]") >= 0) blocks++;
            if (l.indexOf("[PATCH]") >= 0) patches++;
            if (l.indexOf("loaded") >= 0) loaded++;
            if (l.indexOf("hooked ") >= 0) hooks++;
            if (l.indexOf("alive mode=") >= 0) {
                beats++;
                int ai = l.indexOf("alive mode=") + 11;
                int ae = l.indexOf(' ', ai);
                beatMode = ae > ai ? l.substring(ai, ae) : "";
            }
            if (l.indexOf("mode -> 1") >= 0 || l.indexOf("mode -> 2") >= 0 || l.indexOf("mode -> 3") >= 0) sawOn = true;
            if (l.indexOf("mode -> 0") >= 0) sawOff = true;
            if (l.indexOf("switch OFF") >= 0) sawOff = true;
            int vi = l.indexOf("loaded v");
            if (vi >= 0) {
                int sp = l.indexOf(' ', vi + 9);
                version = sp > 0 ? l.substring(vi + 7, sp) : "";
            }
        }

        final StringBuilder sb = new StringBuilder();
        sb.append("root：").append(rootOk ? "正常" : "没拿到（去 KernelSU 给面板授权）").append("\n");
        sb.append("拦截：").append(on ? "开启（系统拦）" : "关闭").append("\n");
        if (loaded > 0) {
            sb.append("模块：在线（").append(loaded).append(" 次加载，").append(version.length() > 0 ? version : "版本未知").append("）\n");
        } else if (total > 0) {
            sb.append("模块：在线（启动日志已被冲掉，但还在输出）\n");
        } else {
            sb.append("模块：看不到，检查 LSPosed 有没有启用\n");
        }
        sb.append("模块读到开关：").append(sawOn ? "开" : (sawOff ? "关" : "还没读到，重启一次手机")).append("\n");
        sb.append("hook 成功：").append(hooks > 0 ? (hooks + " 条") : "—").append("　日志：").append(total).append(" 条\n");
        sb.append("模块心跳：").append(beats > 0 ? ("有（mode=" + beatMode + "）") : "无，hook 还没被调用过").append("\n");
        sb.append("判定：");
        if (!rootOk) {
            sb.append("先解决 root 授权，不然日志读不到");
        } else if (total == 0) {
            sb.append("一条日志都没有，检查 LSPosed 里模块有没有启用、作用域是否勾了「多任务」和「系统框架」");
        } else if (patches > 0) {
            sb.append("正在拦：已放过 ").append(patches).append(" 次自动最小化，看多个小窗还在不在");
        } else if (blocks > 0) {
            sb.append("正在拦：已拦下 ").append(blocks).append(" 次，看多个小窗还在不在");
        } else if (!on) {
            sb.append("开关没开，所以还没拦");
        } else {
            sb.append("开关已开但还没命中，去开第二个小窗再看");
        }

        final int from = Math.max(0, lines.length - 80);
        final StringBuilder tail = new StringBuilder();
        for (int i = from; i < lines.length; i++) {
            if (lines[i].indexOf("IQMW") < 0) continue;
            tail.append(lines[i]).append("\n");
        }

        lastAll = sb.toString() + "\n--- 日志 ---\n" + log.trim();

        ui.post(new Runnable() {
            public void run() {
                highlight();
                statusView.setText(sb.toString());
                logView.setText(tail.length() == 0 ? "（还没有日志）" : tail.toString());
            }
        });
    }

    private String sh(String cmd) {
        StringBuilder out = new StringBuilder();
        try {
            Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            String line;
            while ((line = r.readLine()) != null) out.append(line).append("\n");
            r.close();
            BufferedReader er = new BufferedReader(new InputStreamReader(p.getErrorStream()));
            while ((line = er.readLine()) != null) out.append(line).append("\n");
            er.close();
            p.waitFor();
        } catch (Throwable t) {
            out.append("ERR: ").append(t);
        }
        return out.toString();
    }
}
