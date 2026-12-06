# NoSafeVolume · 小天才手表「听力保护提醒」去除模块

一个 LSPosed 模块：连接蓝牙耳机后调大音量时，**不再弹出“听力保护提醒”，音量直接生效**。

> 已在小天才 Z11（`monaco_go`，Android 11，桌面 14.6.00.946000）上实测通过。

![弹窗截图](docs/dialog.png)

---

## 它解决什么问题

小天才桌面在检测到蓝牙耳机、且音量超过安全阈值时会弹出：

> **听力保护提醒**
> 长时间聆听高音量，可能会损伤听力。确定调大音量？
>
> ［取消］ ［确定］

每换一次耳机 / 重连一次就要点一次“确定”，很烦。本模块把“点确定”这一步自动完成，**不显示任何弹窗**，而且第一下按音量键就直接生效。

---

## 兼容性

| 设备 | 系统 | 桌面版本 | 状态 |
| --- | --- | --- | --- |
| 小天才 Z11（`monaco_go`） | Android 11（SDK 30） | `14.6.00.Develop_Qcom_AW_Launcher_J2527_G91a2a639a1`（946000） | ✅ 已实测 |
| 其他使用同版本 XTC 桌面的机型 | Android 11 | 同上 | ⚠️ 理论可用，未测试 |

依赖：

- 已 root（Magisk）
- 已安装 **LSPosed**（本项目在 LSPosed 1.9.2.10 / Riru 环境验证）
- 作用域：`com.xtc.i3launcher`（小天才桌面）

> 模块只作用于桌面进程，不修改系统分区，不 hook 系统框架，卸载即恢复。

---

## 安装

1. 下载 [`release/NoSafeVolume-1.1.1.apk`](release/NoSafeVolume-1.1.1.apk) 并安装；
2. 打开 LSPosed 管理器 → 模块 → 启用 **音量自由**；
3. 在“作用域”里勾选 **小天才桌面**（模块已内置 `xposedscope`，它会直接出现在**推荐应用**列表里）；
4. 重启手表。

> 从 v1.0.0 升级：v1.1.0 起更换了签名，需先卸载旧版再安装；
> v1.1.0 → v1.1.1 签名一致，可以直接覆盖安装。

如果你的 LSPosed 是带 `lspd-cli` 的手表定制版，也可以一条命令：

```bat
adb install -r -t NoSafeVolume-1.0.apk
adb shell su -c "/data/adb/modules/riru_lsposed/lspd-cli activate com.xtc.nosafevolume --scope com.xtc.i3launcher"
adb reboot
```

---

## 验证

连接蓝牙耳机，按音量键往上调：

- 不再弹“听力保护提醒”，音量直接变大 → 成功；
- 想确认模块在工作：

```bat
adb logcat -d | findstr NoSafeVolume
```

正常应看到：

```text
LSPosed-Bridge: NoSafeVolume: loaded in com.xtc.i3launcher
LSPosed-Bridge: NoSafeVolume: hooked com.xtc.i3launcher.vf.b()
LSPosed-Bridge: NoSafeVolume: hooked com.android.systemui.volume.VolumeDialogActivity.a()
LSPosed-Bridge: NoSafeVolume: hooked com.xtc.i3launcher.vf.a()
```

每次音量越过安全阈值、模块执行“自动确定”时，还会出现：

```text
LSPosed-Bridge: NoSafeVolume: disableSafeMediaVolume() called
```

---

## 工作原理

弹窗不是系统框架弹的，而是**小天才桌面自带的组件**（`com.xtc.i3launcher` 里打包了一份
`com.android.systemui.volume.VolumeDialogActivity`）。调用链：

```text
AudioService
  └─ IVolumeController.displaySafeVolumeWarning()          // 系统请求显示安全音量警告
       └─ com.xtc.i3launcher.vf$a.displaySafeVolumeWarning()
            └─ com.xtc.i3launcher.vf.b()
                 └─ startActivity(VolumeDialogActivity)
                      └─ onCreate() → a()                // 构造“听力保护提醒”对话框
```

对话框里 **“确定”** 按钮真正执行的是：

```java
AudioManagerEx.getInstance(context).disableSafeMediaVolume();
finish();
```

而 `AudioService.disableSafeMediaVolume()` 除了关闭安全音量，还会把
`mPendingVolumeCommand`（被安全音量“挂起”的那次音量调整）**立即执行** ——
所以点“确定”后音量会直接跳到目标值。

模块就是替用户“点确定”，但连对话框都不创建：

| Hook | 行为 |
| --- | --- |
| `com.xtc.i3launcher.vf.b()` | 直接调用 `disableSafeMediaVolume()`，不再启动弹窗 Activity；延迟 150ms，等系统写好 pending 音量，保证第一下按键就生效 |
| `VolumeDialogActivity.a()` | 兜底：如果 Activity 仍被其他路径拉起，立即关闭安全音量并 `finish()`，不构造对话框 |
| `com.xtc.i3launcher.vf.a()` | 只打日志，用于确认蓝牙连接后桌面是否把自己注册成音量控制器 |

> 系统的安全音量状态会在每个蓝牙连接事件里重新武装（`AudioService` 的
> `mBlueSafeFirstControl` / `mBlueSafeVolumeState`），因此模块是在**每次弹窗触发点**
> 拦截，而不是简单改一次设置。

---

## 从源码构建

不需要 Gradle / Android Studio，一条命令即可（Windows / Linux / macOS）：

```bash
python scripts/build.py
```

产物：`build/NoSafeVolume.apk`。

### 环境要求

- JDK 17+（设置 `JAVA_HOME`，或 `javac` 在 `PATH` 中）
- Android SDK（设置 `ANDROID_HOME`），需要：
  - `build-tools`（含 `aapt2`、`d8`、`zipalign`、`apksigner`）
  - 任意一个 `platforms/android-*/android.jar`
- Python 3.8+

### 为什么不用 Gradle

这是一个只有 100 多行代码的 Xposed 模块，不需要任何第三方依赖。
仓库内置了 [Xposed API 编译期桩](stubs/README.md)，构建脚本直接调用
`javac → d8 → aapt2 → zipalign → apksigner`，**离线可构建、无 AGP 版本烦恼**。

CI 见 [`.github/workflows/build.yml`](.github/workflows/build.yml)：
每次 push 构建 APK 产物；打 `v*` tag 会自动创建 Release。

### 目录结构

```text
.
├─ app/src/main/
│  ├─ AndroidManifest.xml          # LSPosed 模块清单（含 xposedscope 推荐作用域）
│  ├─ assets/xposed_init           # 入口类 com.xtc.nosafevolume.MainHook
│  ├─ res/values/arrays.xml        # xposedscope：推荐应用 = com.xtc.i3launcher
│  └─ java/com/xtc/nosafevolume/
│     └─ MainHook.java             # 全部 hook 逻辑
├─ stubs/                          # 仅编译期使用的 Xposed API 桩
├─ scripts/build.py                # 一键构建脚本
├─ docs/dialog.png                 # 弹窗截图
├─ release/                        # 已签名成品（debug 签名）
└─ .github/workflows/build.yml     # CI
```

> 自行构建的 APK 会使用本机 `.keystore/debug.keystore` 签名，与 `release/` 里的成品
> 签名不同；先卸载旧版再安装即可。

---

## 常见问题

**装了没效果？**

1. 确认 LSPosed 里模块已启用、作用域勾选了 `com.xtc.i3launcher`；
2. 确认重启过手表（或至少重启过桌面进程）；
3. 看 `logcat | findstr NoSafeVolume` 是否有 `hooked` 日志，以及调音量时是否出现
   `disableSafeMediaVolume() called`。

**桌面更新后失效？**

模块按桌面 `14.6.00` 的实际混淆符号（`vf`、`vf$a`、`VolumeDialogActivity.a()`）编写。
桌面大版本更新后符号可能变化，日志里会出现 `hook vf.b failed`——**不会影响系统**，
只是模块失效，需要按新版本重新定位。

**蓝牙耳机下拖动音量条没反应 / 要在设置里调一次才恢复？**

这是 v1.1.0 及更早版本的 bug：`com.xtc.i3launcher.vf` 里有 4 个同名字段 `a`，
旧代码按名字取到了 `vf$a`，`AudioManagerEx.getInstance()` 抛 `NoSuchMethodError`，
安全音量一直关不掉，音量一直被系统“挂起”。
v1.1.1 已改为按类型/`ActivityThread.currentApplication()` 取 Context，升级即可。

**其他小天才机型能用吗？**

只要桌面包名仍是 `com.xtc.i3launcher`、且版本/混淆结构一致，理论可用；否则需要适配。
欢迎提 Issue 附上桌面版本号和 `logcat`。

**想恢复原来的提示？**

在 LSPosed 里停用模块并重启即可。系统的安全音量策略会按原有逻辑重新生效。

---

## 风险与免责声明

- 本模块会关闭系统的**听力保护 / 安全音量**限制。长时间高音量聆听确实可能损伤听力，
  请自行控制音量。
- 本项目仅用于个人设备的研究与自定义，**按“现状”提供，不提供任何担保**；
  因使用本模块造成的设备异常、听力损伤或其他后果由使用者自行承担。
- 请勿将本模块用于任何违法用途。

---

## 许可证

[MIT](LICENSE)

## 致谢

- [LSPosed](https://github.com/LSPosed/LSPosed) — 模块运行框架
- 小天才（XTC）桌面 `VolumeDialogActivity` 的原始实现
