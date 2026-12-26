# 电池保护（BatteryGuard）

一款在 Android 手机本地运行的低电量自动关机工具：默认在**电量 ≤ 5% 且未在充电**时，通过 Android 官方无障碍接口操作系统电源菜单并点击「关机」。无需 Root、无需解锁 Bootloader、无需电脑常驻，也不申请联网权限。

- **应用名**：电池保护 / 通知与桌面显示「低电量自动关机」
- **英文项目名**：BatteryGuard
- **包名**：`io.dsh.batteryguard`
- **版本**：`1.0.0`（versionCode `1`）
- **系统要求**：Android 10+（minSdk 29 / targetSdk 35）
- **安装包**：[dist/BatteryGuard-1.0.0.apk](dist/BatteryGuard-1.0.0.apk)（约 62 KiB）

> ⚠️ 这是会自动执行真实关机的个人工具，不是演示动画。请先阅读「安全边界与已知限制」，确认你确实需要它，并保留足够的低电量缓冲。

## 功能

- 电量阈值可在 **1%–20%** 之间调整，默认 `5%`，保存于应用私有 SharedPreferences。
- 仅在电池供电且电量不高于阈值时触发；充电中（AC/USB/无线）或电量回升时不会关机，并重新布防。
- 前台守护服务通过系统电量广播监控状态，常驻低优先级通知显示当前电量和阈值。
- 触发后唤醒屏幕，通过无障碍服务打开系统电源菜单，只匹配 `systemui` / `android` 窗口里的关机/确认控件。
- 无障碍服务未连接或没点到时会提醒并约每 15 秒重试；成功后或用户手动取消后不反复触发，待重新充电、电量回升或重新开启开关再布防。
- 重启手机或应用更新后，如果开关仍开启，`BootReceiver` 会尝试恢复守护。

## 安装与开启

```bash
adb install -r BatteryGuard-1.0.0.apk
```

APK 是 release 构建（`debuggable=false`），使用个人侧载的 Android debug 证书签名，只用于个人侧载，不是应用商店或系统签名包。

1. 打开应用「低电量自动关机」，确认「自动关机」开关已打开。
2. 按界面提示授予通知权限、允许忽略电池优化，并在系统「无障碍」设置中开启本应用的 `低电量自动关机` 服务。
3. 三项运行权限都显示就绪后，通知栏会显示前台守护状态。可把阈值留在默认 5%。
4. 拔掉充电器正常使用，达到阈值会自动调出电源菜单并关机；关机后需要手动按电源键重新开机。
5. 关闭方法：在应用里关掉开关，或在系统设置 → 无障碍 → 已下载的应用中关闭本服务；卸载应用即可移除全部功能。

不同系统可能把「无障碍」放在「辅助功能」「快捷与辅助」等不同菜单下；应用内的按钮会尝试跳转到对应系统设置页。

## 权限与隐私

| 权限 | 用途 |
| --- | --- |
| `RECEIVE_BOOT_COMPLETED` | 重启后恢复用户已开启的守护 |
| `FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` | 低电量守护前台服务 |
| `POST_NOTIFICATIONS` | 显示常驻状态和权限异常提醒 |
| `WAKE_LOCK` | 触发时短时唤醒屏幕 |
| `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` | 申请加入电池优化白名单，避免低电量时被提前杀死 |
| 绑定 `PowerAccessibilityService` 的无障碍能力 | 仅在低电量触发流程中操作系统电源菜单 |

- **没有 `INTERNET` 权限**，也没有广告、统计或第三方 SDK。
- 无障碍服务的 `AccessibilityEvent` 回调为空，不读取、保存、上传微信、相册、聊天、输入内容或其他应用的数据。
- 只在已决定触发的关机流程中检查窗口节点，并严格过滤包名、控件文字/描述；不会执行全局自动点击。
- 无障碍是强能力，开启前请自行审查源码；不需要时请关闭服务或卸载。

## 安全边界与已知限制

- 自动关机可能中断通话、下载、闹钟、导航或其他正在进行的任务；请不要把 20% 之类的高阈值当日常省电模式，也不要在需要保持联络的场景依赖它。建议先充电测试，保留 5% 左右缓冲。
- 通过系统电源菜单的控件文字/资源完成点击，不同 Android 版本、语言和厂商 SystemUI 可能改变结构。若控件变化，可能无法关机，应用会停止反复骚扰并提醒；请先在具体机型验证。
- 应用会先唤醒屏幕再操作，但**锁屏/安全锁屏、不同语言与深度定制 ROM 下未全部实测**；已验证范围是 Android 15 原厂零售系统、亮屏界面。系统大版本升级后可能需要更新匹配规则。
- 需要用户主动开启无障碍并允许电池优化白名单；系统策略、厂商管家或用户手动取消无障碍授权都可能阻止触发。
- 如果用户手动取消系统关机确认，应用不会强行反复关机。
- 自动关机不是电池硬件保护电路，也不保证延长电池寿命；软件仅在阈值处断电，反复深度放电反而可能不利于锂电池，建议谨慎评估。
- 本项目是个人侧载工具，按现状提供，不提供任何明示或暗示的适用性保证；因自动关机造成的数据丢失、任务中断或其他损失由使用者自行承担。仅支持 Android，**不支持 HarmonyOS NEXT 的 APK 安装**。

## 源码结构

纯 Java + 原生 Android SDK；运行时无 AndroidX 或第三方依赖，测试使用 JUnit。

- `app/src/main/java/io/dsh/batteryguard/MainActivity.java`：设置界面、权限引导与开关
- `BatteryGuardService.java`：电量监听、触发/重试、常驻通知
- `PowerAccessibilityService.java`：只针对系统电源菜单的无障碍桥
- `BatteryRingView.java`：电量环形视图
- `BatteryRules.java`：阈值、充电判定、ring scale 等纯逻辑
- `GuardPrefs.java`、`BootReceiver.java`：本地偏好和开机恢复
- `app/src/test/java/io/dsh/batteryguard/BatteryRulesTest.java`：4 个 JUnit 规则测试

## 构建与测试

需要 JDK 17、Android SDK Platform 35、Build-Tools 35.0.0；Gradle Wrapper 固定 8.9。

```bash
./gradlew assembleRelease
./gradlew testDebugUnitTest

# Windows
gradlew.bat assembleRelease
gradlew.bat testDebugUnitTest
```

Release 输出位于 `app/build/outputs/apk/release/app-release.apk`。仓库构建配置使用个人 debug 签名；自行分发请改成自己的 release keystore。

4 个规则单元测试覆盖：5% 触发、6% 不触发、充电不触发、阈值与 ring scale 换算。仓库不包含真实设备序列号、系统设置转储、本地 QA 截图或签名私钥。
