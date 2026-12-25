#!/bin/bash
# GC 包 168 联调验证脚本（20261223）
# 用法：./scripts/gc-verify-168.sh [all|tl2376|tl2381|tl2388|viewmode]
#
# 验证项：
#   tl2376: 权限模式补 autopilot + 核实切换 rx 生效
#   tl2381: GC 稳定性批量检查缺 fallback 的 crash 点
#   tl2388: GC 代理审批按标签页和请求号送达，核对重连与迟到回执
#   viewmode: 会话分组双视图切换（时间视图/项目组织视图）

set -e

# ==================== 配置 ====================
ADB="adb"
DEVICE="emulator-5554"  # 模拟器
PKG="com.grandcouncil.remote"
ACTIVITY=".MainActivity"
SCREENSHOT_DIR="C:\Users\yinji\AppData\Local\Temp\gc-verify-168"
LOG_TAG="GC-"

# ==================== 函数 ====================
adb_shell() {
    MSYS_NO_PATHCONV=1 $ADB -s "$DEVICE" shell "$@"
}

screenshot() {
    local name="$1"
    MSYS_NO_PATHCONV=1 $ADB -s "$DEVICE" exec-out screencap -p > "${SCREENSHOT_DIR}\${name}.png" 2>&1
    echo "  📸 截图: ${SCREENSHOT_DIR}\${name}.png"
}

restart_gc() {
    echo "🔄 重启 GC..."
    adb_shell "am force-stop $PKG" >/dev/null 2>&1
    MSYS_NO_PATHCONV=1 $ADB -s "$DEVICE" logcat -c >/dev/null 2>&1
    adb_shell "am start -n $PKG/$ACTIVITY" >/dev/null 2>&1
    sleep 6
}

check_logcat() {
    local pattern="$1"
    MSYS_NO_PATHCONV=1 $ADB -s "$DEVICE" logcat -d 2>&1 | grep "$pattern" | head -5
}

verify_tl2376() {
    echo ""
    echo "=== 验证 1: tl2376 权限模式补 autopilot ==="
    restart_gc
    local log=$(check_logcat "GC-Approval")
    echo "$log"
    
    if echo "$log" | grep -q "AUTOPILOT"; then
        echo "✅ tl2376: AUTOPILOT 模式已支持"
    else
        echo "⚠️  tl2376: 未捕获 AUTOPILOT 日志（需 UI 验证点权限模式选择器）"
    fi
    screenshot "verify-tl2376"
}

verify_tl2381() {
    echo ""
    echo "=== 验证 2: tl2381 稳定性 fallback ==="
    restart_gc
    local log=$(check_logcat "GC-Stability")
    echo "$log"
    
    if echo "$log" | grep -q "getContext failed"; then
        echo "✅ tl2381: getContext fallback 已生效"
    else
        echo "⚠️  tl2381: 未捕获 fallback 日志（可能 context 接口正常）"
    fi
    screenshot "verify-tl2381"
}

verify_tl2388() {
    echo ""
    echo "=== 验证 3: tl2388 审批按标签送达 ==="
    restart_gc
    local log=$(check_logcat "GC-Approval")
    echo "$log"
    
    if echo "$log" | grep -q "tabId.*requestId"; then
        echo "✅ tl2388: 审批请求携带 tabId+requestId"
    else
        echo "⚠️  tl2388: 未捕获审批日志（需 UI 验证点审批按钮）"
    fi
    screenshot "verify-tl2388"
}

verify_viewmode() {
    echo ""
    echo "=== 验证 4: 会话分组双视图切换 ==="
    restart_gc
    screenshot "verify-viewmode"
    echo "⚠️  双视图切换需 UI 点击验证（DateRange/List 图标切换）"
}

# ==================== 主流程 ====================
ACTION="${1:-all}"

echo "=========================================="
echo "GC 包 168 联调验证脚本"
echo "=========================================="
echo "设备: $DEVICE"
echo "包名: $PKG"
echo "=========================================="

mkdir -p "$SCREENSHOT_DIR" 2>/dev/null || true

case "$ACTION" in
    tl2376)
        verify_tl2376
        ;;
    tl2381)
        verify_tl2381
        ;;
    tl2388)
        verify_tl2388
        ;;
    viewmode)
        verify_viewmode
        ;;
    all)
        verify_tl2376
        verify_tl2381
        verify_tl2388
        verify_viewmode
        ;;
    *)
        echo "用法: $0 [all|tl2376|tl2381|tl2388|viewmode]"
        exit 1
        ;;
esac

echo ""
echo "=========================================="
echo "验证完成"
echo "=========================================="
