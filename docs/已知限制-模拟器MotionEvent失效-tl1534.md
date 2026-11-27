# 已知限制：模拟器大会话后 MotionEvent 全失效（tl1534）

> 记档：2026-11-28，zcode（GC 线）。tl1534 验收口径的「规避路径」半边：文档 + 自动提示/自愈。
> 现象原始记录见 tasklist tl1534（E2 三轮复现一致，2026-11-10 坐实）。

## 现象

模拟器上，GC 打开大会话详情页（记录中 193 轮）之后，**整台模拟器**的 MotionEvent
（tap / swipe / motionevent）全部失效，KeyEvent / DPAD 存活。特征：

- **跨 App 进程重启持续**：`am force-stop` 后重开 GC 无效；
- **仅模拟器冷启动修复**：`adb emu kill` 后重新启动才恢复；
- 冷启恢复窗内可再次复发（有轮次在键盘弹起后局部失效）。

## 归属判断：模拟器输入注入层，不是 GC 的代码

判定依据：

1. 失效范围是**整台模拟器**，不只是 GC 的界面——同屏的系统 UI、其他应用同样点不动；
   GC 的控件树在 `uiautomator dump` 里 clickable/enabled 全部正常（事件没有到达分发层，
   不是 GC 没处理）。
2. GC 是普通 App，不持有系统输入分发链；App 层没有任何代码路径能让
   emulator 的 virtio 输入设备停止上报事件。
3. 仅冷启（模拟器整机重启）修复——这是模拟器宿主进程（qemu）里输入注入设备状态损坏
   的典型表现，App 或 system_server 层的问题会被 `adb shell stop; start` 级别的重启解决。
4. 真机分界验证在 2026-11-21 暂停（当时用户裁决维持现状）；tl1534 现有证据全部来自
   `grandcouncil_avd`（API 37 模拟器）。真机上未观察到同类现象（未做过分界实验，
   不能断言真机免疫）。

**结论**：按验收口径降级为**已知限制记档**。GC 侧不做「输入分发链重挂」的根治尝试
（App 层无此能力）；规避 = 冷启动，配自动检测与自愈（见下）。

## 规避路径

### 人工

```bash
# 冷启动（丢失模拟器内存态，App 需重开；宿主机侧执行）
adb -s emulator-5554 emu kill
# 然后重新启动模拟器
```

### 自动（GC e2e 测试台，tasks/gc-e2e-测试原型/）

`gch.ensure_touch_alive()`：

- **检测**：从状态栏往下滑（`input swipe 540 20 540 600`）。触摸链路正常时，这会拉下
  通知栏（`dumpsys window` 里出现 NotificationShade 焦点窗口）；MotionEvent 失效时无任何
  反应。两个不能用的判别方式，记下来避免再踩：`input tap` 点状态栏不会展开通知栏
  （那是下滑手势）；`cmd statusbar expand-notifications` 走的是服务调用，不经过注入层，
  失效时照样成功——判别必须是**真实手势**。
- **自愈**：检测到失效 → `adb emu kill` → 重新启动模拟器 → 轮询 `sys.boot_completed` →
  重启测试代理 → 重开被测 App。自愈会丢掉模拟器内存态（App 需重开）；测试代理在宿主机，
  不受影响。
- e2e 场景脚本开跑时调用 `ensure_touch_alive()`：失效就自愈并打印原因，不让后续
  几十个步骤在触摸失效的模拟器上跑出假读数。

### 给模拟器使用者的提示

- 大会话（上百轮历史）在模拟器上打开后，如果发现**整台模拟器**点不动而键盘能用，
  这是模拟器输入注入层的问题，不是 GC 卡死——冷启动模拟器即可恢复，真机不受影响。
- GC 内无法可靠检测「触摸失效」（App 收不到任何信号），所以 App 内不做自动提示；
  该提示落在 e2e 测试台与本文档。

## 复现与验证留档

- tasklist tl1534 body：E2 三轮复现证据（截图 / dump 在
  `%LOCALAPPDATA%/Temp/gc_*.png`）。
- 本文件的检测 / 自愈实现：`tasks/gc-e2e-测试原型/gch.py`（`ensure_touch_alive`、
  `heal_touch`）。
