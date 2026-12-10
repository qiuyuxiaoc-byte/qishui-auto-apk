package com.dsh.qishui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** 主界面：开无障碍、开始/停止、调参数、看日志 */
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
                if (!QishuiService.isConnected()) {
                    Toast.makeText(MainActivity.this,
                            "无障碍还没开：先点「开启无障碍」", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
                    return;
                }
                if (AutoEngine.isRunning()) {
                    Toast.makeText(MainActivity.this, "已经在跑了", Toast.LENGTH_SHORT).show();
                    return;
                }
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
            LogBus.log("提示：无障碍没开 → 点「开启无障碍」，在系统列表里打开「汽水助手」");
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

    @Override
    protected void onResume() {
        super.onResume();
        boolean on = accessibilityEnabled();
        if (QishuiService.isConnected()) {
            tvStatus.setText("无障碍服务：已连接 ✅");
            tvStatus.setTextColor(Color.parseColor("#0E7C57"));
        } else if (on) {
            tvStatus.setText("无障碍服务：已开启（等待连接…）");
            tvStatus.setTextColor(Color.parseColor("#B26A00"));
        } else {
            tvStatus.setText("无障碍服务：未开启");
            tvStatus.setTextColor(Color.parseColor("#C62828"));
        }
        btnStart.setEnabled(!AutoEngine.isRunning());
        btnStop.setEnabled(AutoEngine.isRunning());
    }

    @Override
    protected void onDestroy() {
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
