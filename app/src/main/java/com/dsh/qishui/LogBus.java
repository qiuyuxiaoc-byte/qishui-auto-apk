package com.dsh.qishui;

import android.os.Handler;
import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/** 极简日志总线：引擎写，界面收 */
public class LogBus {

    public interface Sink {
        void onLog(String line);
    }

    private static final List<Sink> SINKS = new CopyOnWriteArrayList<>();
    private static final List<String> HISTORY = new CopyOnWriteArrayList<>();
    private static final SimpleDateFormat FMT = new SimpleDateFormat("HH:mm:ss", Locale.CHINA);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static void addSink(Sink s) {
        if (s != null && !SINKS.contains(s)) SINKS.add(s);
    }

    public static void removeSink(Sink s) {
        SINKS.remove(s);
    }

    public static List<String> history() {
        return new ArrayList<>(HISTORY);
    }

    public static void log(String msg) {
        final String line = "[" + FMT.format(new Date()) + "] " + msg;
        HISTORY.add(line);
        while (HISTORY.size() > 500) HISTORY.remove(0);
        android.util.Log.i("qishui", line);
        MAIN.post(new Runnable() {
            @Override public void run() {
                for (Sink s : SINKS) {
                    try { s.onLog(line); } catch (Throwable ignored) { }
                }
            }
        });
    }
}
