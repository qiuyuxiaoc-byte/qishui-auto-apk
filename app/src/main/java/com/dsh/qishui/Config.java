package com.dsh.qishui;

/** 全局参数：MainActivity 里改，引擎直接读 */
public class Config {
    /** 汽水音乐安卓包名 */
    public static final String PKG = "com.luna.music";
    public static final String APP_NAME = "汽水音乐";

    /** 最多跑多少轮 */
    public static int maxRounds = 30;
    /** 连续多少轮没领到就停（当日额度用完的判据） */
    public static int maxIdle = 10;
    /** 等广告结束的最长时间 */
    public static int adTimeoutMs = 30_000;
    /** 等「领取成功」的最长时间 */
    public static int claimTimeoutMs = 20_000;
    /** 等「领取奖励」弹窗的最长时间 */
    public static int rewardTimeoutMs = 15_000;

    /** 是否自动进广告（点「免 / 立即解锁」） */
    public static boolean autoEnterAd = true;
    /** 文字找不到时是否坐标盲点（兜底，默认关） */
    public static boolean blindTap = false;
}
