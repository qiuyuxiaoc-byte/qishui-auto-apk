package com.dsh.qishui;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.view.accessibility.AccessibilityManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/** 主界面：开无障碍、开始/停止、调参数、看日志、状态自检 */
public class MainActivity extends Activity implements LogBus.Sink {

    private TextView tvStatus;
    private TextView tvLog;
    private ScrollView logScroll;
    private Button btnStart;
    private Button btnStop;
    private EditText etRounds;
    private EditText etIdle;
    private EditText etTimeout;
    private CheckBox cbAutoEnter;
    private CheckBox cbBlind;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable statusTick = new Runnable() {
        @Override public void run() {
            refreshStatus();
            ui.postDelayed(this, 1500L);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        tvStatus = findViewById(R.id.tvStatus);
        tvLog = findViewById(R.id.tvLog);
        logScroll = (ScrollView) tvLog.getParent();
        btnStart = findViewById(R.id.btnStart);
        btnStop = findViewById(R.id.btnStop);
        etRounds = findViewById(R.id.etRounds);
        etIdle = findViewById(R.id.etIdle);
        etTimeout = findViewById(R.id.etTimeout);
        cbAutoEnter = findViewById(R.id.cbAutoEnter);
        cbBlind = findViewById(R.id.cbBlind);

        findViewById(R.id.btnAccess).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    Toast.makeText(MainActivity.this,
                            "在列表里找到「汽水助手」并打开", Toast.LENGTH_LONG).show();
                } catch (Throwable t) {
                    Toast.makeText(MainActivity.this, "打不开无障碍设置：" + t, Toast.LENGTH_LONG).show();
                }
            }
        });

        findViewById(R.id.btnCheck).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                selfCheck();
            }
        });

        findViewById(R.id.btnOpenApp).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                openTarget();
            }
        });

        findViewById(R.id.btnDump).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                LogBus.log("---- 当前页面文字 ----");
                String dump = AutoEngine.dumpTexts();
                for (String line : dump.split("\n")) {
                    if (!TextUtils.isEmpty(line)) LogBus.log("  " + line);
                }
                LogBus.log("---- dump 结束 ----");
            }
        });

        btnStart.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                applyConfig();
                if (!QishuiService.isConnected() && !accessibilityEnabled()) {
                    Toast.makeText(MainActivity.this,
                            "系统里还没打开无障碍：先点「开启无障碍」", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    return;
                }
                if (AutoEngine.isRunning()) {
                    Toast.makeText(MainActivity.this, "已经在跑了", Toast.LENGTH_SHORT).show();
                    return;
                }
                // 服务实例可能还没绑定好，交给引擎等它连上（最多 20 秒）
                AutoEngine.start(QishuiService.getInstance());
                Toast.makeText(MainActivity.this, "已开始，切到汽水音乐", Toast.LENGTH_SHORT).show();
            }
        });

        btnStop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                AutoEngine.stop();
                Toast.makeText(MainActivity.this, "已请求停止", Toast.LENGTH_SHORT).show();
            }
        });

        LogBus.addSink(this);
        for (String line : LogBus.history()) appendLog(line);

        LogBus.log("界面就绪");
        if (!QishuiService.isConnected()) {
            LogBus.log("提示：点「开启无障碍」打开「汽水助手」；连不上就点「状态自检」把内容发我");
        }
    }

    private void applyConfig() {
        Config.maxRounds = parseInt(etRounds, 30, 1, 200);
        Config.maxIdle = parseInt(etIdle, 10, 1, 100);
        int sec = parseInt(etTimeout, 30, 5, 300);
        Config.adTimeoutMs = sec * 1000;
        Config.autoEnterAd = cbAutoEnter.isChecked();
        Config.blindTap = cbBlind.isChecked();
        LogBus.log("参数：轮数=" + Config.maxRounds + " 连续失败停=" + Config.maxIdle
                + " 广告超时=" + sec + "s 自动进广告=" + Config.autoEnterAd
                + " 坐标盲点=" + Config.blindTap);
    }

    private int parseInt(EditText et, int def, int min, int max) {
        try {
            int v = Integer.parseInt(et.getText().toString().trim());
            if (v < min) v = min;
            if (v > max) v = max;
            return v;
        } catch (Throwable t) {
            return def;
        }
    }

    private void openTarget() {
        try {
            Intent it = getPackageManager().getLaunchIntentForPackage(Config.PKG);
            if (it == null) {
                Toast.makeText(this, "没装汽水音乐（" + Config.PKG + "）", Toast.LENGTH_LONG).show();
                return;
            }
            startActivity(it);
        } catch (Throwable t) {
            Toast.makeText(this, "打开失败：" + t, Toast.LENGTH_LONG).show();
        }
    }

    /** 系统设置里是否登记了本服务（哪怕进程里还没拿到实例） */
    private boolean accessibilityEnabled() {
        if (QishuiService.isConnected()) return true;
        try {
            String s = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            return s != null && s.contains(getPackageName()) && s.contains("QishuiService");
        } catch (Throwable t) {
            return false;
        }
    }

    /** 把能查到的状态全打出来：连不上时看这个 */
    private void selfCheck() {
        LogBus.log("======== 状态自检 ========");
        LogBus.log("包名: " + getPackageName());
        LogBus.log("服务实例（进程内）: " + (QishuiService.isConnected() ? "有 ✅" : "没有"));
        LogBus.log("引擎: " + (AutoEngine.isRunning() ? "运行中" : "没跑"));

        try {
            AccessibilityManager am = (AccessibilityManager)
                    getSystemService(ACCESSIBILITY_SERVICE);
            LogBus.log("系统无障碍总开关: " + (am != null && am.isEnabled() ? "开" : "关"));
            if (am != null) {
                List<AccessibilityServiceInfo> list = am.getEnabledAccessibilityServiceList(
                        AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
                LogBus.log("系统里已启用的服务 " + list.size() + " 个：");
                for (AccessibilityServiceInfo info : list) {
                    LogBus.log("  · " + info.getId());
                }
            }
        } catch (Throwable t) {
            LogBus.log("读 AccessibilityManager 失败: " + t);
        }

        try {
            String s = Settings.Secure.getString(getContentResolver(),
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            LogBus.log("ENABLED_ACCESSIBILITY_SERVICES=" + (s == null ? "null" : s));
            int on = Settings.Secure.getInt(getContentResolver(),
                    Settings.Secure.ACCESSIBILITY_ENABLED, 0);
            LogBus.log("ACCESSIBILITY_ENABLED=" + on);
        } catch (Throwable t) {
            LogBus.log("读 Settings 失败: " + t);
        }

        if (!QishuiService.isConnected()) {
            LogBus.log("结论：系统里如果上面列到 「" + getPackageName()
                    + "/.QishuiService」但这里显示没有实例 → 系统只是记了开关没绑定，"
                    + "去设置里关掉再打开一次；小米/澎湃还要给「无省电限制」");
        }
        LogBus.log("======== 自检结束 ========");
    }

    private void refreshStatus() {
        boolean connected = QishuiService.isConnected();
        boolean enabled = accessibilityEnabled();
        if (connected) {
            tvStatus.setText("无障碍服务：已连接 ✅");
            tvStatus.setTextColor(Color.parseColor("#0E7C57"));
        } else if (enabled) {
            tvStatus.setText("无障碍服务：系统已开启（等绑定…连不上点「状态自检」）");
            tvStatus.setTextColor(Color.parseColor("#B26A00"));
        } else {
            tvStatus.setText("无障碍服务：未开启");
            tvStatus.setTextColor(Color.parseColor("#C62828"));
        }
        btnStart.setEnabled(!AutoEngine.isRunning());
        btnStop.setEnabled(AutoEngine.isRunning());
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
        ui.removeCallbacks(statusTick);
        ui.post(statusTick);
    }

    @Override
    protected void onPause() {
        ui.removeCallbacks(statusTick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(statusTick);
        LogBus.removeSink(this);
        super.onDestroy();
    }

    private void appendLog(String msg) {
        tvLog.append(msg.concat("\n"));
        if (logScroll != null) {
            logScroll.post(new Runnable() {
                @Override public void run() {
                    logScroll.fullScroll(View.FOCUS_DOWN);
                }
            });
        }
    }

    @Override
    public void onLog(String line) {
        appendLog(line);
    }
}
