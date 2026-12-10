package com.dsh.qishui;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.view.accessibility.AccessibilityEvent;

/** 无障碍服务：负责把系统绑定状态交给引擎，并保持实例可查 */
public class QishuiService extends AccessibilityService {

    private static volatile QishuiService instance;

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
        // 若之前任务还在跑，这里什么都不用做：引擎每次都实时取实例，会自动接着跑
        if (AutoEngine.isRunning()) {
            LogBus.log("  引擎还在跑，继续");
        }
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
        // 系统抖动/重新绑定都会走这里：只记录，不停任务。
        // 任务线程会在每次操作时重新取实例，服务回来就继续。
        LogBus.log("无障碍服务被解绑（系统回收或开关被关），任务暂停等待重连");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        instance = null;
        LogBus.log("无障碍服务被销毁（系统是否仍在开关里显示已开启？点「状态自检」看）");
        super.onDestroy();
    }
}
