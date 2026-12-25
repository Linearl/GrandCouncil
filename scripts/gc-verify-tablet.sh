#!/bin/bash
# GC 平板联调验证脚本（20261225）
# 用法：./scripts/gc-verify-tablet.sh [all|tl2477|tl2476|tl2474|tl2479|tl2478|tl2475]

set -e

# ==================== 配置 ====================
ADB="adb"
DEVICE="HA2GNPQ9"  # 平板
PKG="com.grandcouncil.remote"
ACTIVITY=".MainActivity"
SCREENSHOT_DIR="C:\Users\yinji\AppData\Local\Temp\gc-verify-tablet"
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

verify_tl2477() {
    echo ""
    echo "=== 验证 1: tl2477 effort 切换断链修复 ==="
    restart_gc
    local log=$(check_logcat "GC-Effort")
    echo "$log"
    
    if echo "$log" | grep -q "effortCommand"; then
        echo "✅ tl2477: effortCommand 已调用"
    else
        echo "⚠️  tl2477: 未捕获 effortCommand 日志（需 UI 验证点 effort 切换）"
    fi
    screenshot "verify-tl2477"
}

verify_tl2476() {
    echo ""
    echo "=== 验证 2: tl2476 配置健壮性批次 ==="
    restart_gc
    screenshot "verify-tl2476"
    echo "⚠️  tl2476: 需 UI 验证配置页面渲染和启用禁用开关"
}

verify_tl2474() {
    echo ""
    echo "=== 验证 3: tl2474 servepool 网关缺陷批次 ==="
    restart_gc
    local log=$(check_logcat "GC-Connection")
    echo "$log"
    
    if echo "$log" | grep -q "501\|error\|failed"; then
        echo "⚠️  tl2474: 捕获到连接错误（需排查）"
    else
        echo "✅ tl2474: 连接正常"
    fi
    screenshot "verify-tl2474"
}

verify_tl2479() {
    echo ""
    echo "=== 验证 4: tl2479 构建信息注入 ==="
    restart_gc
    screenshot "verify-tl2479"
    echo "⚠️  tl2479: 需 UI 验证关于区构建信息显示"
}

verify_tl2478() {
    echo ""
    echo "=== 验证 5: tl2478 消息时间戳渲染 ==="
    restart_gc
    screenshot "verify-tl2478"
    echo "⚠️  tl2478: 需 UI 验证消息气泡时间戳显示"
}

verify_tl2475() {
    echo ""
    echo "=== 验证 6: tl2475 客户端缺陷批次 ==="
    restart_gc
    screenshot "verify-tl2475"
    echo "⚠️  tl2475: 需 UI 验证会话页顶部/待办列表/摘要渲染"
}

# ==================== 主流程 ====================
ACTION="${1:-all}"

echo "=========================================="
echo "GC 平板联调验证脚本"
echo "=========================================="
echo "设备: $DEVICE"
echo "包名: $PKG"
echo "=========================================="

mkdir -p "$SCREENSHOT_DIR" 2>/dev/null || true

case "$ACTION" in
    tl2477)
        verify_tl2477
        ;;
    tl2476)
        verify_tl2476
        ;;
    tl2474)
        verify_tl2474
        ;;
    tl2479)
        verify_tl2479
        ;;
    tl2478)
        verify_tl2478
        ;;
    tl2475)
        verify_tl2475
        ;;
    all)
        verify_tl2477
        verify_tl2476
        verify_tl2474
        verify_tl2479
        verify_tl2478
        verify_tl2475
        ;;
    *)
        echo "用法: $0 [all|tl2477|tl2476|tl2474|tl2479|tl2478|tl2475]"
        exit 1
        ;;
esac

echo ""
echo "=========================================="
echo "验证完成"
echo "=========================================="
