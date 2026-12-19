#!/bin/bash
# GC 构建出包脚本（20261219 固化）
# 用法：./scripts/gc-build.sh [debug|release] [install|verify]
#
# 功能：
#   1. 自动设置签名环境变量（不会 unset）
#   2. 构建 debug 或 release 包
#   3. 可选自动安装到设备
#   4. 验签并显示 SHA-1
#
# 示例：
#   ./scripts/gc-build.sh debug              # 构建 debug 包
#   ./scripts/gc-build.sh release            # 构建 release 包
#   ./scripts/gc-build.sh debug install      # 构建 debug 包并安装到平板
#   ./scripts/gc-build.sh release install    # 构建 release 包并安装
#   ./scripts/gc-build.sh debug verify       # 构建 debug 包并验签

set -e

# ==================== 配置 ====================
# 签名配置（禁止修改，与 credential/grandcouncil-signing.md 一致）
export SIGNING_STORE_FILE="C:\\Users\\yinji\\.grandcouncil-keys\\grandcouncil-release.jks"
export SIGNING_STORE_PASSWORD="3026625Aa"
export SIGNING_KEY_ALIAS="grandcouncil"
export SIGNING_KEY_PASSWORD="3026625Aa"

# 期望的签名 SHA-1
EXPECTED_SHA1="270a2efbd1137634629ae994b06127b6a7a08914"

# 设备序列号（可选，留空则使用默认设备）
DEVICE_SERIAL="192.168.31.35:40141"

# 产物路径
DEBUG_APK="app/build/outputs/apk/standard/debug/app-standard-debug.apk"
RELEASE_APK="app/build/outputs/apk/standard/release/app-standard-release.apk"

# apksigner 路径
APKSIGNER="C:\\Users\\yinji\\AppData\\Local\\Android\\Sdk\\build-tools\\36.0.0\\apksigner.bat"

# ==================== 参数解析 ====================
BUILD_TYPE="${1:-debug}"
ACTION="${2:-}"

# 验证构建类型
if [[ "$BUILD_TYPE" != "debug" && "$BUILD_TYPE" != "release" ]]; then
    echo "❌ 错误：构建类型必须是 debug 或 release"
    echo "用法：./scripts/gc-build.sh [debug|release] [install|verify]"
    exit 1
fi

# ==================== 显示配置 ====================
echo "=========================================="
echo "GC 构建出包脚本"
echo "=========================================="
echo "构建类型：$BUILD_TYPE"
echo "签名配置："
echo "  SIGNING_STORE_FILE=$SIGNING_STORE_FILE"
echo "  SIGNING_KEY_ALIAS=$SIGNING_KEY_ALIAS"
echo "  （密码已设置，不显示）"
echo "=========================================="

# 验证 keystore 文件存在
if [[ ! -f "$SIGNING_STORE_FILE" ]]; then
    echo "❌ 错误：keystore 文件不存在：$SIGNING_STORE_FILE"
    exit 1
fi

# ==================== 构建 ====================
echo ""
echo "开始构建..."
echo ""

if [[ "$BUILD_TYPE" == "debug" ]]; then
    GRADLE_TASK=":app:assembleStandardDebug"
    APK_PATH="$DEBUG_APK"
else
    GRADLE_TASK=":app:assembleStandardRelease"
    APK_PATH="$RELEASE_APK"
fi

# 执行构建
./gradlew "$GRADLE_TASK"

echo ""
echo "✅ 构建成功"
echo "产物路径：$APK_PATH"

# 验证产物存在
if [[ ! -f "$APK_PATH" ]]; then
    echo "❌ 错误：构建产物不存在"
    exit 1
fi

# ==================== 验签 ====================
if [[ "$ACTION" == "verify" || "$ACTION" == "install" ]]; then
    echo ""
    echo "验签..."
    echo ""

    if [[ ! -f "$APKSIGNER" ]]; then
        echo "⚠️  警告：apksigner 不存在，跳过验签"
    else
        # 验签并提取 SHA-1
        SHA1=$("$APKSIGNER" verify --print-certs "$APK_PATH" 2>/dev/null | grep "SHA-1" | head -1 | awk '{print $NF}')

        if [[ "$SHA1" == "$EXPECTED_SHA1" ]]; then
            echo "✅ 验签通过"
            echo "   SHA-1=$SHA1"
        else
            echo "❌ 验签失败"
            echo "   期望 SHA-1=$EXPECTED_SHA1"
            echo "   实际 SHA-1=$SHA1"
            echo ""
            echo "可能原因：构建时未正确设置签名环境变量"
            echo "请使用此脚本构建，不要手动 unset SIGNING_* 环境变量"
            exit 1
        fi
    fi
fi

# ==================== 安装 ====================
if [[ "$ACTION" == "install" ]]; then
    echo ""
    echo "安装到设备..."
    echo ""

    # 检查设备连接
    if [[ -n "$DEVICE_SERIAL" ]]; then
        ADB_CMD="adb -s $DEVICE_SERIAL"
    else
        ADB_CMD="adb"
    fi

    # 尝试安装
    if ! $ADB_CMD install -r "$APK_PATH" 2>&1 | grep -q "Success"; then
        echo "⚠️  覆盖安装失败，尝试卸载后安装..."
        $ADB_CMD uninstall com.grandcouncil.remote || true
        $ADB_CMD install -r "$APK_PATH"
    fi

    echo ""
    echo "✅ 安装成功"
fi

# ==================== 完成 ====================
echo ""
echo "=========================================="
echo "构建完成"
echo "=========================================="
echo "构建类型：$BUILD_TYPE"
echo "产物路径：$APK_PATH"

if [[ -f "$APK_PATH" ]]; then
    SIZE=$(du -h "$APK_PATH" | awk '{print $1}')
    echo "文件大小：$SIZE"
fi

echo "=========================================="
echo ""
echo "下一步："
echo "  1. 测试功能是否正常"
echo "  2. 如需发版，bump 版本号后构建 release 包"
echo "  3. 详细流程见 docs/GC构建出包流程-20261219.md"
echo ""
