# 汽水助手 · 安卓 APK（由 AScript 脚本移植）

把 [wei6718189/qishuiAScriptProject](https://github.com/wei6718189/qishuiAScriptProject)（AScript / iOS 版自动看广告脚本）
的业务链，移植成一个**安卓原生 APK**：装上手机、开无障碍就能跑，不用电脑、不用 AScript、不用 Root。

## 直接下载

- 直链（永远指向最新构建）：
  `https://github.com/qiuyuxiaoc-byte/qishui-auto-apk/releases/latest/download/qishui-auto.apk`
- 或：本仓库 **Releases** 页 → 最新一版 → `qishui-auto.apk`
- 或：**Actions** → 最新一次 `build-apk` → Artifacts → `qishui-auto-apk.zip`（需登录）

> 调试签名包，可以直接安装，系统会提示「未知来源」。

## 装法

1. 装 `qishui-auto.apk`（允许「未知来源」/ 安装未知应用）
2. 打开「汽水助手」→ 点「开启无障碍」→ 系统列表里打开「汽水助手」
3. 回到 App → 点「开始自动领取」
4. 切到汽水音乐（App 会自动帮你启动）

## 业务链（与原脚本一致）

```
启动汽水音乐 → 跳开屏广告 → 关续费会员弹窗
  → 进广告入口（「立即解锁/领取」优先，其次右上角「免」）
  → 等广告结束（视频广告 / 直播间广告）→ 点「领取成功」
  → 点弹窗「领取奖励」→ 自动进入下一轮
  → 连续 N 轮没领到就停（默认 10）
```

## 参数

| 项 | 默认 | 说明 |
|---|---|---|
| 最多轮数 | 30 | 防死循环 |
| 连续失败就停 | 10 | 连续这么多轮没领到 → 认为当日额度用完 |
| 等广告超时 | 30 秒 | 一轮广告最长等多久 |
| 自动进入广告 | 开 | 自动点「免 / 立即解锁」 |
| 坐标盲点 | 关 | 文字找不到时按坐标硬点（识别率差时再开） |

## 仓库结构

```
.
├── source/qishuiAScriptProject/   # 原始源码（AScript/iOS，仅供对照）
│   ├── __init__.py                # 原脚本主入口，业务链来源
│   └── res/img/                   # 原模板图（找图标 / 关直播间按钮）
├── app/src/main/java/com/dsh/qishui/
│   ├── AutoEngine.java            # 自动化引擎：业务链全部阶段
│   ├── QishuiService.java         # AccessibilityService 接入
│   ├── MainActivity.java          # 界面：开关、参数、日志、页面文字 dump
│   ├── Config.java                # 参数
│   └── LogBus.java                # 日志总线
└── .github/workflows/build.yml    # GitHub Actions：构建 + 出 artifact + 发 Release
```

- 源码版本：`wei6718189/qishuiAScriptProject@b690f4c`（2026-09-17）
- 原脚本是 iOS 的 AScript 运行环境（`ascript.ios.*` + WebDriverAgent），**本身无法直接打成 APK**；
  所以这里保留源码做对照，安卓端用 `AccessibilityService` 读控件树 + `dispatchGesture` 手势点击重写同样的业务链。

## 实现说明

- 用 `AccessibilityService` 读控件树，按**正则文字 + 屏幕百分比区域**定位目标
- 点不动控件时退回 `dispatchGesture` 手势点击
- 汽水音乐若把文字画在自绘视图里（控件树读不到），打开「看当前页面文字」能把页面上所有可读文本连同 X%/Y% 打出来，据此微调区域
- 包名 `com.luna.music`（汽水音乐），minSdk 24 / targetSdk 34

## 编译

推送到 GitHub 自动构建（`.github/workflows/build.yml`）。本地：

```bash
gradle :app:assembleDebug   # JDK 17 + Android SDK 34
```

产物：`app/build/outputs/apk/debug/app-debug.apk`
