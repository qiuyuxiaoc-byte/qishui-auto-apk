package com.dsh.qishui;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/** 无障碍服务：只负责把系统事件转给引擎，不做别的 */
public class QishuiService extends AccessibilityService {

    private static QishuiService instance;

    public static QishuiService getInstance() {
        return instance;
    }

    public static boolean isConnected() {
        return instance != null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        LogBus.log("无障碍服务已连接 ✅");
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        // 引擎自己轮询，不需要事件驱动
    }

    @Override
    public void onInterrupt() {
        // 无
    }

    @Override
    public boolean onUnbind(Intent intent) {
        instance = null;
        AutoEngine.stop();
        LogBus.log("无障碍服务被关闭");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        AutoEngine.stop();
        super.onDestroy();
    }
}
