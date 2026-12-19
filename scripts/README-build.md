# GC 构建脚本

## 快速出包

```bash
# 构建 debug 包（测试用）
./scripts/gc-build.sh debug

# 构建 release 包（正式发布）
./scripts/gc-build.sh release

# 构建并安装到平板
./scripts/gc-build.sh debug install
```

## 脚本功能

✅ 自动设置签名环境变量（不会 unset）  
✅ 构建 debug 或 release 包  
✅ 自动验签（SHA-1 = 270a2efb...）  
✅ 可选自动安装到设备  
✅ 签名不匹配时自动卸载重装  

## 详细文档

完整流程、签名配置、常见问题见：  
📄 [GC构建出包流程-20261219.md](../docs/GC构建出包流程-20261219.md)

## 注意事项

⚠️ **禁止手动 unset SIGNING_* 环境变量**（会导致 debug 默认签名）  
⚠️ **必须使用脚本构建**，不要手动执行 gradlew  
⚠️ **alias 是 `grandcouncil`**，不是 `grandcouncil-release`  
