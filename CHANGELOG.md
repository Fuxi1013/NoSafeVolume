# Changelog

## v1.0.0 — 2026-12-06

首个版本。

- 移除小天才桌面（`com.xtc.i3launcher`）连接蓝牙耳机后调大音量时弹出的
  “听力保护提醒”对话框；
- 自动执行“确定”逻辑（`AudioManagerEx#disableSafeMediaVolume()`），
  并让被安全音量挂起的音量调整立即生效；
- 已在小天才 Z11（`monaco_go`，Android 11，桌面 `14.6.00.946000`）实测通过。
