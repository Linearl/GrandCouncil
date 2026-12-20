#!/bin/bash
# GC 联调验证脚本（20261220 固化）
# 用法：./scripts/gc-lint.sh [all|models|effort|autopilot|new-session]
#
# 功能：
#   1. 触发 GC 启动（force-stop + start）
#   2. 抓 logcat 验证关键功能（models 拉取/effort 等）
#   3. 截图存档
#   4. 逐项报告验证结果
#
# 示例：
#   ./scripts/gc-lint.sh all          # 全部验证
#   ./scripts/gc-lint.sh models       # 只验模型列表
#   ./scripts/gc-lint.sh effort       # 只验 effort

set -e

# ==================== 配置 ====================
ADB="adb"
DEVICE="adb-HA2GNPQ9-iwL8pZ._adb-tls-connect._tcp"  # 平板（mDNS，端口会变，以 adb devices 为准）
PKG="com.grandcouncil.remote"
ACTIVITY=".MainActivity"
SCREENSHOT_DIR="C:\\Users\\yinji\\AppData\\Local\\Temp\\gc-lint"
LOG_TAG="GC-Models"

# ==================== 函数 ====================
adb_shell() {
    MSYS_NO_PATHCONV=1 $ADB -s "$DEVICE" shell "$@"
}

screenshot() {
    local name="$1"
    MSYS_NO_PATHCONV=1 $ADB -s "$DEVICE" exec-out screencap -p > "${SCREENSHOT_DIR}\\${name}.png" 2>&1
    echo "  📸 截图: ${SCREENSHOT_DIR}\\${name}.png"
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

verify_models() {
    echo ""
    echo "=== 验证 1: 模型列表（tl2353/2374/2383）==="
    restart_gc
    local log=$(check_logcat "$LOG_TAG")
    echo "$log"

    if echo "$log" | grep -q "models success"; then
        local count=$(echo "$log" | grep "models success" | head -1 | grep -o '[0-9]* entries')
        echo "✅ 模型列表拉取成功: $count"
    elif echo "$log" | grep -q "models failed"; then
        echo "❌ 模型列表拉取失败"
        echo "$log" | grep "models failed" | head -1
    else
        echo "⚠️  未捕获 models 日志（可能未触发）"
    fi
    screenshot "lint-models"
}

verify_effort() {
    echo ""
    echo "=== 验证 2: effort 动态过滤（tl2375）==="
    restart_gc
    local log=$(check_logcat "$LOG_TAG")
    if echo "$log" | grep -q "models success"; then
        echo "✅ models 拉取成功 → effort 候选应随模型（需 UI 验证点思考档位）"
    else
        echo "❌ models 拉取失败 → effort 候选为空（兜底 auto）"
    fi
    screenshot "lint-effort"
}

verify_new_session() {
    echo ""
    echo "=== 验证 3: 新建对话（tl2373）==="
    echo "⚠️  新建对话需 UI 点击验证（+ 新建按钮）"
    screenshot "lint-new-session"
}

# ==================== 主流程 ====================
ACTION="${1:-all}"

echo "=========================================="
echo "GC 联调验证脚本"
echo "=========================================="
echo "设备: $DEVICE"
echo "包名: $PKG"
echo "=========================================="

mkdir -p "$SCREENSHOT_DIR" 2>/dev/null || true

case "$ACTION" in
    models)
        verify_models
        ;;
    effort)
        verify_effort
        ;;
    new-session)
        verify_new_session
        ;;
    all)
        verify_models
        verify_effort
        verify_new_session
        ;;
    *)
        echo "用法: $0 [all|models|effort|new-session]"
        exit 1
        ;;
esac

echo ""
echo "=========================================="
echo "验证完成"
echo "=========================================="
