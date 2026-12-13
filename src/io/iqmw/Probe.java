package io.iqmw;

import android.util.Log;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.List;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class Probe implements IXposedHookLoadPackage {

    static final String TAG = "IQMW";
    static long lastBeat = 0L;
    static final String PKG = "com.vivo.smartmultiwindow";

    static String prop(String key, String def) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method m = c.getMethod("get", String.class, String.class);
            Object v = m.invoke(null, key, def);
            return v == null ? def : v.toString();
        } catch (Throwable t) {
            return def;
        }
    }

    static long lastSwitchCheck = 0L;
    static int modeCached = 0;
    static String ctxErr = "";

    // 0 = 关闭　1 = 精准拦截（改事件内容）　2 = 硬拦（吞掉事件）
    static int readMode() {
        long now = System.currentTimeMillis();
        if (now - lastSwitchCheck < 300L) return modeCached;
        lastSwitchCheck = now;
        int v = -1;
        try {
            v = modeFromSettings();
        } catch (Throwable t) {
            ctxErr = String.valueOf(t);
        }
        if (v < 0) {
            try {
                String p = prop("iqmw.block", "0");
                v = Integer.parseInt(p.trim());
            } catch (Throwable ignored) {
                v = 0;
            }
        }
        if (v < 0 || v > 3) v = 0;
        if (v != modeCached) {
            Log.i(TAG, "mode -> " + v + (v == 0 ? " (关闭)" : v == 1 ? " (精准拦截)" : " (硬拦)") + (ctxErr.length() > 0 ? " ctxErr=" + ctxErr : ""));
            modeCached = v;
        }
        return v;
    }

    static android.content.Context appCtx() {
        android.content.Context ctx = null;
        try {
            ctx = de.robv.android.xposed.AndroidAppHelper.currentApplication();
        } catch (Throwable ignored) {}
        if (ctx != null) return ctx;
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Method cur = at.getMethod("currentActivityThread");
            Object atm = cur.invoke(null);
            if (atm != null) {
                Method get = at.getMethod("getSystemContext");
                Object o = get.invoke(atm);
                if (o instanceof android.content.Context) return (android.content.Context) o;
            }
        } catch (Throwable ignored) {}
        return null;
    }

    static int modeFromSettings() throws Throwable {
        android.content.Context ctx = appCtx();
        if (ctx == null) throw new IllegalStateException("no context");
        return android.provider.Settings.Global.getInt(ctx.getContentResolver(), "iqmw_block", 0);
    }

    static int beats = 0;

    // 把状态写进多任务自己的私有目录，面板用 root 直接读，绕开 logcat
    static void writeState(int mode, int beat) {
        try {
            android.content.Context ctx = appCtx();
            if (ctx == null) return;
            java.io.File f = new java.io.File(ctx.getFilesDir(), "iqmw_state.txt");
            java.io.FileWriter w = new java.io.FileWriter(f, false);
            w.write("mode=" + mode + "\nbeats=" + beat + "\npid=" + android.os.Process.myPid()
                    + "\nts=" + System.currentTimeMillis() + "\nctxErr=" + ctxErr + "\n");
            w.close();
            f.setReadable(true, false);
        } catch (Throwable t) {
            Log.e(TAG, "writeState failed " + t);
        }
    }

    static boolean isBlocking() {
        return readMode() != 0;
    }

    static String argsToString(Object[] args) {
        if (args == null || args.length == 0) return "[]";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < args.length; i++) {
            if (i > 0) sb.append(", ");
            Object a = args[i];
            if (a instanceof int[]) {
                sb.append(java.util.Arrays.toString((int[]) a));
            } else if (a instanceof List) {
                sb.append("list(").append(((List<?>) a).size()).append(")").append(a);
            } else {
                sb.append(String.valueOf(a));
            }
        }
        sb.append("]");
        return sb.toString();
    }

    static String actionOf(Object info) {
        if (info == null) return "null";
        try {
            Field f = info.getClass().getDeclaredField("mAction");
            f.setAccessible(true);
            return "action=" + f.getInt(info);
        } catch (Throwable t) {
            return "action=?";
        }
    }

    static boolean skipFrame(String cn) {
        if (cn.startsWith("io.iqmw")) return true;
        if (cn.startsWith("java.")) return true;
        if (cn.startsWith("dalvik.")) return true;
        if (cn.startsWith("de.robv")) return true;
        if (cn.contains("XposedBridge")) return true;
        if (cn.contains("XC_MethodHook")) return true;
        if (cn.equals("android.os.Looper")) return true;
        if (cn.startsWith("com.android.internal.os")) return true;
        if (cn.startsWith("com.android.internal.util")) return true;
        return false;
    }

    static String shortStack() {
        StringBuilder sb = new StringBuilder("  <- ");
        StackTraceElement[] st = Thread.currentThread().getStackTrace();
        int c = 0;
        for (StackTraceElement e : st) {
            String cn = e.getClassName();
            if (skipFrame(cn)) continue;
            sb.append(cn).append('.').append(e.getMethodName()).append("  ");
            if (++c >= 6) break;
        }
        return sb.toString();
    }

    static void hookByName(final ClassLoader cl, String className, String method, String[] names, final boolean blockable) {
        try {
            Class<?>[] params = new Class<?>[names.length];
            for (int i = 0; i < names.length; i++) {
                params[i] = Class.forName(names[i], false, cl);
            }
            hookMethod(cl, className, method, params, blockable, false);
        } catch (Throwable t) {
            Log.e(TAG, "hookByName failed " + className + "#" + method + " : " + t);
        }
    }

    static void hookMethod(final ClassLoader cl, String className, String method, Class<?>[] params,
                           final boolean blockable, final boolean logAction) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            if (c == null) {
                Log.e(TAG, "class not found: " + className);
                return;
            }
            Method m = c.getDeclaredMethod(method, params);
            m.setAccessible(true);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    long t = System.currentTimeMillis();
                    if (t - lastBeat > 15000L) {
                        lastBeat = t;
                        beats++;
                        int m = readMode();
                        Log.i(TAG, "alive mode=" + m + " beats=" + beats + (ctxErr.length() > 0 ? " ctxErr=" + ctxErr : ""));
                    }
                    boolean block = blockable && readMode() == 2;
                    String extra = logAction && p.args != null && p.args.length > 0 ? (" " + actionOf(p.args[0])) : "";
                    Log.i(TAG, ">> " + p.method.getDeclaringClass().getName() + "#" + p.method.getName()
                            + " args=" + argsToString(p.args) + extra + (block ? " [BLOCK]" : "") + shortStack());
                    if (block) {
                        p.setResult(null);
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    Log.i(TAG, "<< " + p.method.getName() + " result=" + p.getResult());
                }
            });
            Log.i(TAG, "hooked " + className + "#" + method);
        } catch (Throwable t) {
            Log.e(TAG, "hook failed " + className + "#" + method + " : " + t);
        }
    }

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lp) {
        if ("android".equals(lp.packageName)) {
            Log.i(TAG, "system_server entered, mode=" + readMode());
            hookSystem(lp.classLoader);
            return;
        }
        if (!PKG.equals(lp.packageName)) return;

        Log.i(TAG, "loaded v3.7 in " + lp.processName);
        try {
            XposedBridge.log("IQMW v1.0 loaded in " + lp.processName + " pkg=" + lp.packageName);
        } catch (Throwable ignored) {}

        ClassLoader cl = lp.classLoader;
        String svc = "x1.b";

        hookMethod(cl, svc, "q0", new Class<?>[]{int.class}, true, false);
        hookMethod(cl, svc, "r0", new Class<?>[]{List.class}, true, false);
        hookMethod(cl, svc, "s0", new Class<?>[]{String.class}, true, false);
        hookMethod(cl, svc, "p0", new Class<?>[]{String.class}, true, false);
        hookByName(cl, svc, "N0", new String[]{"android.window.WindowContainerToken", "android.os.Bundle"}, true);
        hookMethod(cl, svc, "n0", new Class<?>[]{android.content.Context.class, int.class}, false, false);
        hookMethod(cl, svc, "o0", new Class<?>[]{int.class}, false, false);
        hookMethod(cl, svc, "l0", new Class<?>[]{int.class}, false, false);
        hookMethod(cl, "com.vivo.smartmultiwindow.utils.n0", "v", new Class<?>[]{android.os.Bundle.class}, false, false);

        try {
            Class<?> infoCls = Class.forName("vivo.app.vivofreeform.VivoFreeformEventInfo", false, cl);
            hookEvent(cl, infoCls);
        } catch (Throwable t) {
            Log.e(TAG, "event hook skipped: " + t);
        }

        hookTipNoise(cl);
    }

    // v3.4：干掉“全屏游戏时小窗自动收起”的提示，以及它背后的收起调度
    static void hookTipNoise(final ClassLoader cl) {
        // 1) 提示 + 收起调度的入口：ScreenObserverService.i(ScreenObserverService) 直接 no-op
        try {
            Class<?> c = XposedHelpers.findClass("com.vivo.smartmultiwindow.services.ScreenObserverService", cl);
            java.lang.reflect.Method m = c.getDeclaredMethod("i", c);
            m.setAccessible(true);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!isBlocking()) return;
                    Log.i(TAG, "[TIP] 跳过 游戏小窗收起提示/调度 args=" + argsToString(p.args) + shortStack());
                    p.setResult(null);
                }
            });
            Log.i(TAG, "hooked ScreenObserverService#i");
        } catch (Throwable t) {
            Log.e(TAG, "hook ScreenObserverService#i failed: " + t);
        }

        // 2) 兜底：本进程里凡是“游戏 + 小窗”的 Toast 文案，一律清空文字，文案换了也拦得住
        try {
            java.lang.reflect.Method m = android.widget.Toast.class.getDeclaredMethod(
                    "makeText", android.content.Context.class, CharSequence.class, int.class);
            m.setAccessible(true);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    if (!isBlocking()) return;
                    if (p.args == null || p.args.length < 2) return;
                    Object t = p.args[1];
                    if (!(t instanceof CharSequence)) return;
                    String s = t.toString();
                    if (s == null) return;
                    if (s.contains("游戏") && (s.contains("小窗") || s.contains("小型窗")
                            || s.contains("小視窗") || s.contains("视窗"))) {
                        Log.i(TAG, "[TIP] 静默 Toast: " + s);
                        p.args[1] = "";
                    }
                }
            });
            Log.i(TAG, "hooked Toast#makeText");
        } catch (Throwable t) {
            Log.e(TAG, "hook Toast#makeText failed: " + t);
        }
    }

    // action 27 = EVENT_SET_SLIDE_PENDING_INFO：收缩要把上一个窗口变成小窗/气球的交接信息
    static void hookEvent(final ClassLoader cl, final Class<?> infoCls) {
        try {
            Class<?> mgr = XposedHelpers.findClass("vivo.app.vivofreeform.VivoFreeformManager", cl);
            java.lang.reflect.Method m = mgr.getDeclaredMethod("onVivoFreeformEvent", infoCls);
            m.setAccessible(true);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    int mode = readMode();
                    Object info = p.args[0];
                    int action = XposedHelpers.getIntField(info, "mAction");
                    String extraTxt = String.valueOf(XposedHelpers.getObjectField(info, "mExtra"));
                    if (action == 0x1b) {
                        Log.i(TAG, ">> event action=27 mode=" + mode + shortStack());
                        if (mode == 2) {
                            Log.i(TAG, "[BLOCK] 吞掉 action=27");
                            p.setResult(null);
                            return;
                        }
                        if (mode == 1) {
                            Object o = XposedHelpers.getObjectField(info, "mExtra");
                            if (o instanceof android.os.Bundle) {
                                android.os.Bundle outer = (android.os.Bundle) o;
                                android.os.Bundle inner = outer.getBundle("info");
                                if (inner == null) inner = outer;
                                inner.putBoolean("pendingMiniFreeForm", false);
                                inner.putFloat("pendingScale", 1.0f);
                                inner.putFloat("startFrameScale", 1.0f);
                                Log.i(TAG, "[PATCH] action=27 inner=" + (inner != outer)
                                        + " mini=" + inner.getBoolean("pendingMiniFreeForm")
                                        + " scale=" + inner.getFloat("pendingScale"));
                            }
                        }
                    } else if (action == 0x8 || action == 0x19 || action == 0x18) {
                        Log.i(TAG, ">> event action=" + action + " mode=" + mode + shortStack());
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam p) {
                    Log.i(TAG, "<< event done");
                }
            });
            Log.i(TAG, "hooked event#onVivoFreeformEvent");
        } catch (Throwable t) {
            Log.e(TAG, "hooked event failed: " + t);
        }
    }


    static void hookSys(final ClassLoader cl, String className, String method, Class<?>[] params,
                        final boolean blockOnly) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            java.lang.reflect.Method m = c.getDeclaredMethod(method, params);
            m.setAccessible(true);
            XposedBridge.hookMethod(m, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam p) {
                    int mode = readMode();
                    if (mode != 3) return;
                    if (blockOnly) {
                        if (fromGesture()) {
                            Log.i(TAG, "[SYS] allow gesture " + p.method.getName());
                            return;
                        }
                        Log.i(TAG, "[SYS] skip " + p.method.getName() + " args=" + argsToString(p.args));
                        p.setResult(null);
                        return;
                    }
                    if (p.args != null && p.args.length == 1 && p.args[0] instanceof Boolean) {
                        p.args[0] = Boolean.FALSE;
                        Log.i(TAG, "[SYS] force false " + p.method.getName());
                    }
                }
            });
            Log.i(TAG, "sys hooked " + className + "#" + method);
        } catch (Throwable t) {
            Log.e(TAG, "sys hook failed " + className + "#" + method + " : " + t);
        }
    }


    static void hookSysAll(final ClassLoader cl, String className, String method, final boolean blockOnly) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(method)) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (readMode() != 3) return;
                        if (blockOnly && fromGesture()) {
                            Log.i(TAG, "[SYS] allow gesture " + p.method.getName() + " args=" + argsToString(p.args));
                            return;
                        }
                        Log.i(TAG, "[SYS] " + p.method.getName() + " args=" + argsToString(p.args)
                                + (blockOnly ? " -> skip" : ""));
                        if (blockOnly) p.setResult(null);
                    }
                });
                n++;
            }
            Log.i(TAG, "sys hooked(all) " + className + "#" + method + " x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "sys hook all failed " + className + "#" + method + " : " + t);
        }
    }


    // 把小窗“迷你模式”标志强制保持为 true，避免第二个窗口出现后老窗口变成可点内容
    static void hookForceMini(final ClassLoader cl, String className, String method) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals(method)) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (readMode() != 3 || !miniLock()) return;
                        if (p.args == null) return;
                        for (int i = 0; i < p.args.length; i++) {
                            if (p.args[i] instanceof Boolean) {
                                if (!((Boolean) p.args[i])) {
                                    Log.i(TAG, "[SYS] force mini=true " + p.method.getName());
                                }
                                p.args[i] = Boolean.TRUE;
                            }
                        }
                    }
                });
                n++;
            }
            Log.i(TAG, "force-mini hooked " + className + "#" + method + " x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "force-mini failed " + className + "#" + method + " : " + t);
        }
    }


    // 判断这次调用是不是来自用户手势（拖到侧边变小球）
    static boolean fromGesture() {
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            String cn = e.getClassName();
            if (cn.contains("GesturesPointerEventListener")) return true;
            if (cn.contains("FreeformGesture")) return true;
            if (cn.contains("InputDispatcher")) return true;
            if (cn.contains("TouchEvent")) return true;
        }
        return false;
    }

    // 只在“新开自由窗口导致的最小化”时拦，用户自己拖到边上的最小化放行
    static void hookMinimizeIfNeed(final ClassLoader cl, String className) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals("minimizeCurrentVisibleFreeformTaskIfNeed")) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (readMode() != 3) return;
                        Log.i(TAG, "[SYS] skip minimizeIfNeed args=" + argsToString(p.args));
                        p.setResult(null);
                    }
                });
                n++;
            }
            Log.i(TAG, "minimize-ifneed hooked " + className + " x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "minimize-ifneed failed " + className + " : " + t);
        }
    }


    static long lastMiniCheck = 0L;
    static boolean miniCached = false;

    static boolean miniLock() {
        long now = System.currentTimeMillis();
        if (now - lastMiniCheck < 300L) return miniCached;
        lastMiniCheck = now;
        boolean v = false;
        try {
            android.content.Context ctx = appCtx();
            if (ctx != null) {
                v = android.provider.Settings.Global.getInt(ctx.getContentResolver(), "iqmw_mini", 0) == 1;
            }
        } catch (Throwable ignored) {}
        miniCached = v;
        return v;
    }

    static boolean fromHome() {
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            String m = e.getMethodName();
            if (m.contains("startHomeOnTaskDisplayArea")) return true;
            if (m.contains("startHomeActivity")) return true;
            if (m.contains("startRecentsActivity")) return true;
            if (m.contains("moveHomeActivityToTop")) return true;
            if (m.contains("exitFreeformWhenStartHome")) return true;
        }
        return false;
    }

    // 批量最小化：开新自由窗口时要拦，Home/最近任务触发时放行
    static void hookMiniAll(final ClassLoader cl, String className) {
        try {
            Class<?> c = XposedHelpers.findClass(className, cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals("miniFreeformAllCurrentFreeformTask")) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (readMode() != 3) return;
                        if (fromHome()) {
                            Log.i(TAG, "[SYS] allow home minimize args=" + argsToString(p.args));
                            return;
                        }
                        Log.i(TAG, "[SYS] skip miniAll args=" + argsToString(p.args));
                        p.setResult(null);
                    }
                });
                n++;
            }
            Log.i(TAG, "miniAll hooked " + className + " x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "miniAll failed " + className + " : " + t);
        }
    }

    static void hookSystem(ClassLoader cl) {
        String vw = "com.android.server.wm.VivoFreeformWindowManager";
        // v3.5：不再强制 pendingMiniWindowMode=false。建窗口时尺寸和身份是两条独立的路，
        // 只改身份会把“按迷你算出来的小尺寸”记成正常尺寸，于是窗口迷你大小、却按正常窗交互，
        // 既点不放大也没法拖窗口。改回原生：出生迷你 → 点一下展开。
        // 不再动横屏标记，否则游戏小窗会被强制竖屏
        try {
            Class<?> taskCls = XposedHelpers.findClass("com.android.server.wm.Task", cl);
            Class<?> infoCls = XposedHelpers.findClass("vivo.app.vivofreeform.VivoFreeformTaskInfo", cl);
            // 只记录，不拦：这条是气球动画信息，拦了气球会不显示
            hookSys(cl, vw, "fillFreeFormMinimizeTransitionInfo", new Class<?>[]{taskCls, infoCls}, false);
        } catch (Throwable t) {
            Log.e(TAG, "task/info class missing: " + t);
        }
        String tda = "com.android.server.wm.VivoTaskDisplayAreaImpl";
        hookMinimizeIfNeed(cl, tda);
        hookMinimizeIfNeed(cl, "com.android.server.wm.VivoFreeformTaskController");
        hookSysAll(cl, tda, "minimizeAllCurrentFreeformTask", false);
        hookMiniAll(cl, "com.android.server.wm.VivoFreeformTaskController");
        hookMiniAll(cl, "com.android.server.wm.VivoTaskDisplayAreaImpl");
        // 正式版不再强制迷你（会吃掉顶栏功能键和小横条）

        // v3.7：游戏双开被收回，走的是“同屏游戏窗口数到上限就收第一个”
        hookGameMinimizeIfNeed(cl);
        hookMaxShowNum(cl);
        hookMiniToken(cl);
        hookDiagMin(cl);
    }

    // 最源头：开第二个游戏时它自己决定要不要把前一个收掉，这里直接让它“不用收”
    static void hookGameMinimizeIfNeed(final ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("com.android.server.wm.VivoFreeformTaskController", cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals("minimizeGameFreeformIfNeed")) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (readMode() != 3) return;
                        Log.i(TAG, "[SYS] skip gameMinIfNeed args=" + argsToString(p.args) + shortStack());
                        p.setResult(Boolean.FALSE);
                    }
                });
                n++;
            }
            Log.i(TAG, "gameMinIfNeed hooked x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "gameMinIfNeed hook failed: " + t);
        }
    }

    // 同屏最多几个“可见”小窗：手机默认 2，游戏到 2 就把前一个收掉。这里抬到 3，源头不再触发
    static void hookMaxShowNum(final ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("com.android.server.wm.VivoFreeformTaskController", cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals("getVivoFreeformTasksMaxShowNum")) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (readMode() != 3) return;
                        p.setResult(Integer.valueOf(3));
                        Log.i(TAG, "[SYS] maxShowNum -> 3");
                    }
                });
                n++;
            }
            Log.i(TAG, "maxShowNum hooked x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "maxShowNum hook failed: " + t);
        }
    }

    // 真正落刀的地方：ATMS.miniMizeWindowVivoFreeformMode(token, true)
    // 只在“开第二个游戏”这条栈里拦，用户自己把小窗拖到边上的收起见放行
    static void hookMiniToken(final ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("com.android.server.wm.ActivityTaskManagerService", cl);
            int n = 0;
            for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                if (!m.getName().equals("miniMizeWindowVivoFreeformMode")) continue;
                m.setAccessible(true);
                XposedBridge.hookMethod(m, new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam p) {
                        if (readMode() != 3) return;
                        if (!fromGameDualOpen()) return;
                        Log.i(TAG, "[SYS] skip miniToken args=" + argsToString(p.args) + shortStack());
                        p.setResult(null);
                    }
                });
                n++;
            }
            Log.i(TAG, "miniToken hooked x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "miniToken hook failed: " + t);
        }
    }

    static boolean fromGameDualOpen() {
        for (StackTraceElement e : Thread.currentThread().getStackTrace()) {
            String m = e.getMethodName();
            if (m.contains("minimizeGameFreeformIfNeed")) return true;
            if (m.contains("GameFreeform")) return true;
        }
        return false;
    }

    // 诊断：把 VivoFreeformTaskController 里所有 minimiz* 的调用都打出来，下次能直接看是谁在收
    static void hookDiagMin(final ClassLoader cl) {
        try {
            Class<?> c = XposedHelpers.findClass("com.android.server.wm.VivoFreeformTaskController", cl);
            int n = 0;
            for (final java.lang.reflect.Method m : c.getDeclaredMethods()) {
                String name = m.getName().toLowerCase();
                boolean hit = name.indexOf("minimiz") >= 0 || name.indexOf("mini") >= 0
                        || name.indexOf("movefreeform") >= 0 || name.indexOf("removefreeform") >= 0
                        || name.indexOf("exitinvisible") >= 0 || name.indexOf("removetop") >= 0
                        || name.indexOf("exitvisible") >= 0 || name.indexOf("hide") >= 0;
                if (!hit) continue;
                if (m.getName().equals("minimizeCurrentVisibleFreeformTaskIfNeed")) continue;
                if (m.getName().equals("miniFreeformAllCurrentFreeformTask")) continue;
                try {
                    m.setAccessible(true);
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void beforeHookedMethod(MethodHookParam p) {
                            if (readMode() != 3) return;
                            Log.i(TAG, "[DIAG] " + p.method.getName() + " args=" + argsToString(p.args));
                        }
                    });
                    n++;
                } catch (Throwable ignored) {}
            }
            Log.i(TAG, "diag hooked x" + n);
        } catch (Throwable t) {
            Log.e(TAG, "diag hook failed: " + t);
        }
    }


}
