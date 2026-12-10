package com.dsh.qishui;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.GestureDescription;
import android.content.Intent;
import android.graphics.Path;
import android.graphics.Rect;
import android.util.DisplayMetrics;
import android.view.accessibility.AccessibilityNodeInfo;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 自动化引擎。
 *
 * 业务链与原始 AScript(iOS) 版一致：
 *   启动 App → 跳开屏 → 清续费弹窗 → 进广告入口（免/立即解锁）
 *   → 等广告结束（含直播间广告关闭）→ 点「领取成功」→ 点「领取奖励」
 *   → 自动进下一轮 → 连续 N 轮没领到就停
 *
 * 服务实例不再缓存在启动时：每次操作都问 QishuiService 要最新的实例，
 * 这样系统把无障碍服务解绑又重连时（小米/澎湃常见），任务不会卡死在旧实例上。
 */
public final class AutoEngine {

    private static final String TAG = "AutoEngine";

    private static volatile boolean running = false;
    private static volatile AccessibilityService fallbackSvc;
    private static Thread worker;

    private AutoEngine() { }

    public static boolean isRunning() {
        return running;
    }

    /** 取当前可用的无障碍服务：优先活的实例，其次启动时拿到的那个 */
    private static AccessibilityService svc() {
        QishuiService live = QishuiService.getInstance();
        if (live != null) {
            fallbackSvc = live;
        }
        return fallbackSvc;
    }

    /** 服务是否真的可用了（不是系统设置里的开关，是进程里有没有实例） */
    public static boolean serviceReady() {
        return svc() != null;
    }

    public static synchronized void start(AccessibilityService service) {
        if (running) {
            LogBus.log("已在运行中，忽略重复启动");
            return;
        }
        if (service != null) fallbackSvc = service;
        if (svc() == null) {
            LogBus.log("服务实例还没连上，等系统绑定（最多 20 秒）…");
            long dl = System.currentTimeMillis() + 20000L;
            while (svc() == null && System.currentTimeMillis() < dl) {
                try {
                    Thread.sleep(200L);
                } catch (InterruptedException e) {
                    return;
                }
            }
            if (svc() == null) {
                LogBus.log("还是没连上 → 去系统设置把「汽水助手」关掉再打开一次；"
                        + "小米/澎湃还要在电池里给它「无限制」");
                return;
            }
            LogBus.log("服务已连上，继续");
        }
        running = true;
        worker = new Thread(new Runnable() {
            @Override public void run() {
                try {
                    runAll();
                } catch (Throwable t) {
                    LogBus.log("主流程异常: " + t);
                } finally {
                    running = false;
                    LogBus.log("========== 引擎已停止 ==========");
                }
            }
        }, "qishui-engine");
        worker.setDaemon(true);
        worker.start();
    }

    public static synchronized void stop() {
        running = false;
    }

    // ================= 基础工具 =================

    /** 只表示「用户想让它跑」；服务临时断开不该把任务杀掉 */
    private static boolean alive() {
        return running;
    }

    private static void sleep(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (alive()) {
            long left = end - System.currentTimeMillis();
            if (left <= 0) return;
            try {
                Thread.sleep(Math.min(100L, left));
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private static int[] screen() {
        AccessibilityService s = svc();
        if (s != null) {
            try {
                DisplayMetrics dm = s.getResources().getDisplayMetrics();
                return new int[]{dm.widthPixels, dm.heightPixels};
            } catch (Throwable ignored) { }
        }
        return new int[]{1080, 2400};
    }

    private static List<AccessibilityNodeInfo> allNodes() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        AccessibilityService s = svc();
        if (s == null) return out;
        AccessibilityNodeInfo root;
        try {
            root = s.getRootInActiveWindow();
        } catch (Throwable t) {
            return out;
        }
        if (root == null) return out;
        ArrayDeque<AccessibilityNodeInfo> queue = new ArrayDeque<>();
        queue.add(root);
        int guard = 0;
        while (!queue.isEmpty() && guard++ < 5000) {
            AccessibilityNodeInfo n = queue.poll();
            if (n == null) continue;
            out.add(n);
            try {
                int c = n.getChildCount();
                for (int i = 0; i < c && i < 200; i++) {
                    AccessibilityNodeInfo ch = n.getChild(i);
                    if (ch != null) queue.add(ch);
                }
            } catch (Throwable ignored) { }
        }
        return out;
    }

    private static String textOf(AccessibilityNodeInfo n) {
        try {
            CharSequence t = n.getText();
            if (t != null && t.length() > 0) return t.toString();
        } catch (Throwable ignored) { }
        try {
            CharSequence d = n.getContentDescription();
            if (d != null && d.length() > 0) return d.toString();
        } catch (Throwable ignored) { }
        return "";
    }

    private static boolean matches(AccessibilityNodeInfo n, Pattern p) {
        String t = textOf(n);
        if (t.isEmpty()) return false;
        try {
            return p.matcher(t).find();
        } catch (Throwable e) {
            return false;
        }
    }

    private static Rect rectOf(AccessibilityNodeInfo n) {
        Rect r = new Rect();
        try {
            n.getBoundsInScreen(r);
        } catch (Throwable ignored) { }
        return r;
    }

    /** 在百分比区域里按正则找控件 */
    private static AccessibilityNodeInfo findIn(String regex, double x1, double y1,
                                                double x2, double y2, long timeoutMs) {
        Pattern p;
        try {
            p = Pattern.compile(regex);
        } catch (Throwable t) {
            LogBus.log("正则写错: " + regex);
            return null;
        }
        int[] wh = screen();
        long deadline = System.currentTimeMillis() + Math.max(0, timeoutMs);
        do {
            for (AccessibilityNodeInfo n : allNodes()) {
                if (!matches(n, p)) continue;
                Rect r = rectOf(n);
                if (r.width() <= 0 || r.height() <= 0) continue;
                int cx = r.centerX();
                int cy = r.centerY();
                if (cx < wh[0] * x1 || cx > wh[0] * x2) continue;
                if (cy < wh[1] * y1 || cy > wh[1] * y2) continue;
                return n;
            }
            if (timeoutMs <= 0) return null;
            sleep(250);
        } while (alive() && System.currentTimeMillis() < deadline);
        return null;
    }

    private static boolean exists(String regex, double x1, double y1, double x2, double y2) {
        return findIn(regex, x1, y1, x2, y2, 0) != null;
    }

    private static boolean clickNode(AccessibilityNodeInfo n, String label) {
        if (n == null) return false;
        AccessibilityNodeInfo cur = n;
        for (int i = 0; i < 8 && cur != null; i++) {
            try {
                if (cur.isClickable() && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    LogBus.log("点击[" + label + "] OK（控件）");
                    sleep(700);
                    return true;
                }
            } catch (Throwable ignored) { }
            try {
                cur = cur.getParent();
            } catch (Throwable t) {
                cur = null;
            }
        }
        Rect r = rectOf(n);
        boolean ok = tap(r.centerX(), r.centerY());
        LogBus.log("点击[" + label + "] " + (ok ? "OK（坐标）" : "失败")
                + " @" + r.centerX() + "," + r.centerY());
        sleep(700);
        return ok;
    }

    private static boolean tap(int x, int y) {
        AccessibilityService s = svc();
        if (s == null) {
            LogBus.log("  [跳过] 服务没连上，点不了 (" + x + "," + y + ")");
            return false;
        }
        try {
            Path path = new Path();
            path.moveTo(x, y);
            GestureDescription.StrokeDescription stroke =
                    new GestureDescription.StrokeDescription(path, 0, 60);
            GestureDescription gesture = new GestureDescription.Builder()
                    .addStroke(stroke)
                    .build();
            return s.dispatchGesture(gesture, null, null);
        } catch (Throwable t) {
            return false;
        }
    }

    private static void launchApp() {
        AccessibilityService s = svc();
        if (s == null) {
            LogBus.log("服务没连上，没法启动汽水音乐");
            return;
        }
        try {
            Intent it = s.getPackageManager().getLaunchIntentForPackage(Config.PKG);
            if (it == null) {
                LogBus.log("没找到汽水音乐（" + Config.PKG + "），先装一下");
                return;
            }
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            s.startActivity(it);
            LogBus.log("已发送启动指令");
        } catch (Throwable t) {
            LogBus.log("启动异常: " + t);
        }
    }

    // ================= 各阶段 =================

    /** 开屏广告：右上角「跳过」 */
    private static void skipSplash(long timeoutMs) {
        LogBus.log("阶段一B：找开屏「跳过」");
        long deadline = System.currentTimeMillis() + timeoutMs;
        do {
            AccessibilityNodeInfo n = findIn("跳过", 0.60, 0.01, 1.0, 0.18, 0);
            if (n != null) {
                clickNode(n, "开屏跳过");
                return;
            }
            sleep(200);
        } while (alive() && System.currentTimeMillis() < deadline);
        LogBus.log("  没有开屏跳过（可能没有开屏广告）");
    }

    /** 续费会员弹窗：底部出现「元开通」就点遮罩关掉 */
    private static boolean closePayPopup() {
        if (!exists("元开通|立即开通|开通会员", 0.02, 0.82, 0.98, 1.0)) return false;
        LogBus.log("  检测到续费会员弹窗 → 点上方遮罩关闭");
        int[] wh = screen();
        tap((int) (wh[0] * 0.5), (int) (wh[1] * 0.26));
        sleep(800);
        if (exists("元开通|立即开通|开通会员", 0.02, 0.82, 0.98, 1.0)) {
            AccessibilityService s = svc();
            if (s != null) {
                try {
                    s.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK);
                } catch (Throwable ignored) { }
            }
            sleep(600);
        }
        return true;
    }

    /** 进广告入口：立即解锁/领取 优先，其次右上角「免」 */
    private static boolean enterAd(long timeoutMs) {
        LogBus.log("阶段三：找进广告入口");
        long deadline = System.currentTimeMillis() + timeoutMs;
        do {
            AccessibilityNodeInfo unlock = findIn("立即(解锁|领取)|看广告", 0.02, 0.42, 0.98, 1.0, 0);
            if (unlock != null) {
                clickNode(unlock, "进广告入口");
                sleep(1200);
                return true;
            }

            AccessibilityNodeInfo mian = findIn("免", 0.58, 0.00, 0.98, 0.16, 0);
            if (mian != null) {
                boolean hasPay = exists("元开通|立即开通", 0.02, 0.82, 0.98, 1.0);
                int retry = hasPay ? 2 : 1;
                LogBus.log("  命中「免」，续费弹窗=" + (hasPay ? "有" : "无")
                        + "，最多点 " + retry + " 次");
                for (int i = 0; i < retry && alive(); i++) {
                    clickNode(mian, "免字");
                    if (retry == 1) {
                        sleep(1000);
                        return true;
                    }
                    sleep(700);
                    AccessibilityNodeInfo still = findIn("免", 0.58, 0.00, 0.98, 0.16, 0);
                    if (still == null) {
                        LogBus.log("  「免」已消失 → 进广告成功");
                        sleep(800);
                        return true;
                    }
                    mian = still;
                }
            }
            closePayPopup();
            sleep(250);
        } while (alive() && System.currentTimeMillis() < deadline);
        LogBus.log("  进广告入口超时");
        return false;
    }

    /** 直播间广告：三层关闭（控件 → 关闭符号 → 坐标兜底） */
    private static boolean closeLiveRoom() {
        AccessibilityNodeInfo byText = findIn("^关闭$|关闭", 0.55, 0.00, 1.0, 0.18, 0);
        if (byText != null) return clickNode(byText, "直播间关闭(控件)");

        AccessibilityNodeInfo sym = findIn("[×✕✖✗]", 0.55, 0.00, 1.0, 0.18, 0);
        if (sym != null) return clickNode(sym, "直播间关闭(符号)");

        int[] wh = screen();
        LogBus.log("  用坐标兜底关直播间");
        boolean ok = tap((int) (wh[0] * 0.945), (int) (wh[1] * 0.075));
        sleep(600);
        return ok;
    }

    /** 等广告结束：领取成功 > 直播间 > 倒计时 */
    private static boolean waitAdEnd(long timeoutMs) {
        LogBus.log("阶段四：等广告结束");
        long deadline = System.currentTimeMillis() + timeoutMs;
        int checks = 0;
        int lastSec = -1;
        do {
            checks++;

            if (exists("领取成功", 0.45, 0.00, 1.0, 0.20)) {
                LogBus.log("  第 " + checks + " 次检查检测到「领取成功」");
                return true;
            }

            if (exists("更多直播", 0.55, 0.04, 1.0, 0.20)
                    || exists("关注", 0.0, 0.02, 0.60, 0.14)) {
                LogBus.log("  还在直播间里 → 关它");
                if (closeLiveRoom()) {
                    sleep(1200);
                    continue;
                }
            }

            AccessibilityNodeInfo cd = findIn("秒后可领", 0.45, 0.00, 1.0, 0.14, 0);
            if (cd != null) {
                String t = textOf(cd);
                int sec = -1;
                try {
                    java.util.regex.Matcher m = Pattern.compile("(\\d+)").matcher(t);
                    if (m.find()) sec = Integer.parseInt(m.group(1));
                } catch (Throwable ignored) { }
                if (sec >= 0 && sec != lastSec) {
                    LogBus.log("  倒计时：" + t);
                    lastSec = sec;
                }
            }
            sleep(800);
        } while (alive() && System.currentTimeMillis() < deadline);
        LogBus.log("  等广告超时（可能这轮没有广告）");
        return false;
    }

    /** 领奖两步：领取成功 → 领取奖励 */
    private static boolean claimReward() {
        LogBus.log("阶段五：领奖");
        AccessibilityNodeInfo claim = findIn("领取成功", 0.45, 0.00, 1.0, 0.20, Config.claimTimeoutMs);
        if (claim != null) {
            clickNode(claim, "领取成功");
        } else if (Config.blindTap) {
            int[] wh = screen();
            LogBus.log("  没等到「领取成功」→ 坐标盲点右上角");
            tap((int) (wh[0] * 0.90), (int) (wh[1] * 0.07));
        } else {
            LogBus.log("  [失败] 没等到「领取成功」");
            return false;
        }

        sleep(700);
        AccessibilityNodeInfo reward =
                findIn("领取奖励|立即领取", 0.05, 0.18, 0.95, 0.78, Config.rewardTimeoutMs);
        if (reward != null) {
            clickNode(reward, "领取奖励");
        } else if (Config.blindTap) {
            int[] wh = screen();
            LogBus.log("  没等到「领取奖励」→ 坐标盲点");
            tap((int) (wh[0] * 0.5), (int) (wh[1] * 0.62));
        } else {
            LogBus.log("  [失败] 没等到「领取奖励」弹窗");
            return false;
        }
        sleep(1500);
        LogBus.log("  [成功] 两步完成，等下一轮广告");
        return true;
    }

    // ================= 主流程 =================

    private static void runAll() {
        int[] wh = screen();
        LogBus.log("🎵 汽水音乐自动看广告启动：屏幕 " + wh[0] + "x" + wh[1]
                + "，包名 " + Config.PKG);

        launchApp();
        sleep(1800);
        skipSplash(5000);
        closePayPopup();

        if (Config.autoEnterAd) {
            if (!enterAd(8000)) {
                LogBus.log("没自动进到广告 → 请手动点开一个广告，脚本会接管后续");
            }
        } else {
            LogBus.log("自动进广告已关 → 请手动点开一个广告，脚本接管后续");
        }

        int ok = 0;
        int idle = 0;
        int round = 0;
        while (alive() && round < Config.maxRounds) {
            round++;
            LogBus.log("---- 第 " + round + " 轮 ----");

            boolean adEnd = waitAdEnd(Config.adTimeoutMs);
            boolean done = adEnd && claimReward();

            if (done) {
                ok++;
                idle = 0;
                LogBus.log("  ✅ 累计成功 " + ok + " 次");
            } else {
                idle++;
                LogBus.log("  ⚠️ 连续失败 " + idle + "/" + Config.maxIdle);
                closePayPopup();
                if (idle >= Config.maxIdle) {
                    LogBus.log("连续 " + Config.maxIdle + " 轮没领到 → 可能当日额度用完了，停止");
                    break;
                }
            }
            sleep(1000);
        }
        LogBus.log("任务结束，共领取 " + ok + " 次");
    }

    // ================= 调试：dump 当前页面文字 =================

    public static String dumpTexts() {
        AccessibilityService s = svc();
        if (s == null) {
            return "服务实例没连上（系统里开关可能是开着的，但没绑定到本进程）\n"
                    + "处理：系统设置 → 无障碍 → 汽水助手 → 关掉再打开一次\n"
                    + "小米/澎湃：再给它「无省电限制 / 允许后台活动」\n"
                    + "点「状态自检」能看到系统里到底记了什么";
        }
        StringBuilder sb = new StringBuilder();
        int[] wh = screen();
        AccessibilityNodeInfo root = null;
        try {
            root = s.getRootInActiveWindow();
        } catch (Throwable ignored) { }
        if (root == null) {
            sb.append("服务已连接，但读不到当前窗口（汽水音乐可能用了 FLAG_SECURE 或当前是桌面）\n");
            sb.append("先把汽水音乐切到前台再点这个按钮\n");
            return sb.toString();
        }
        sb.append("屏幕 ").append(wh[0]).append("x").append(wh[1]).append('\n');
        for (AccessibilityNodeInfo n : allNodes()) {
            String t = textOf(n);
            if (t.isEmpty()) continue;
            Rect r = rectOf(n);
            if (r.width() <= 0) continue;
            sb.append("'").append(t).append("' @")
              .append(r.centerX()).append(',').append(r.centerY())
              .append("  x%=").append(Math.round(r.centerX() * 100.0 / wh[0]))
              .append(" y%=").append(Math.round(r.centerY() * 100.0 / wh[1]))
              .append('\n');
        }
        if (sb.length() < 200) {
            sb.append("(页面上没读到文字：汽水音乐可能有自绘界面，那就靠「免/领取成功」这些系统可读文本，"
                    + "再不行才开坐标盲点)\n");
        }
        return sb.toString();
    }
}
