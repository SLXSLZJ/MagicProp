# MagicProp - Claude Code 执行指南

## 项目结构 (25 文件)

```
MagicProp/
├── settings.gradle.kts                          # Gradle 项目设置
├── build.gradle.kts                             # 根构建脚本
├── gradle.properties                            # Gradle 属性
├── gradle/
│   ├── libs.versions.toml                       # 版本目录 (AGP 8.5.2 / Kotlin 2.0.0 / Hilt 2.51.1)
│   └── wrapper/
│       └── gradle-wrapper.properties            # Gradle 8.14
├── app/
│   ├── build.gradle.kts                         # App 模块构建脚本
│   ├── proguard-rules.pro                       # ProGuard 规则 (保留 Vosk)
│   └── src/main/
│       ├── AndroidManifest.xml                  # 权限 + 前台服务声明
│       ├── java/com/magicprop/
│       │   ├── MagicPropApp.kt                  # Application + Hilt + 通知渠道
│       │   ├── di/AppModule.kt                  # Hilt DI 模块
│       │   ├── repository/
│       │   │   ├── CardMapping.kt               # 牌面映射字典 + 解析器
│       │   │   ├── CardRepository.kt            # 卡片仓库 (扫描/重命名/触发)
│       │   │   ├── CsvExporter.kt               # CSV 导出工具
│       │   │   └── MediaStoreWriter.kt          # MediaStore 安全写入
│       │   ├── service/
│       │   │   └── VoskForegroundService.kt     # 前台服务 + 音频循环
│       │   ├── stt/
│       │   │   └── VoskRecognizer.kt            # Vosk 引擎 + 状态机
│       │   └── ui/
│       │       ├── MainActivity.kt              # Compose 主界面
│       │       ├── MainViewModel.kt             # ViewModel
│       │       └── theme/                       # Material3 主题
│       └── res/
│           ├── drawable/ic_notification.xml     # 通知图标
│           └── values/                          # strings / themes
└── scripts/
    └── pre_check_cards.py                       # Python 预检工具
```

## 分步执行指令

### Step 1: 生成 Gradle Wrapper

```bash
cd C:\Users\35081\MagicProp
gradle wrapper
```

> 若全局 Gradle 不可用，手动下载:
> https://services.gradle.org/distributions/gradle-8.14-bin.zip
> 解压后运行 `bin/gradle.bat wrapper`

### Step 2: Gradle 同步验证

```bash
# 在 Android Studio 中打开项目，或命令行执行:
./gradlew.bat assembleDebug --dry-run
```

**检查点:**
- [x] `libs.versions.toml` 版本解析成功
- [x] Kotlin 2.0.0 + Compose Compiler 插件兼容
- [x] Hilt 2.51.1 + KSP 2.0.0-1.0.21 匹配
- [x] Vosk SDK 从 Maven Central 下载成功

### Step 3: Vosk 模型准备

1. 下载中文模型: `vosk-model-small-cn-0.22` (~50MB)
   - 地址: https://alphacephei.com/vosk/models
2. 解压到手机: `/sdcard/MagicProp/vosk-model-cn/`
   - 确保目录下有 `am/`、`conf/`、`graph/` 子目录
3. 在 App 界面填入模型路径

### Step 4: 牌面图片准备

1. 将52张纸牌照片放入: `/sdcard/MagicProp/cards/`
2. 建议使用标准命名: `heart_A.jpg`, `spade_K.png` 等
3. 使用预检工具验证:
   ```bash
   python scripts/pre_check_cards.py /sdcard/MagicProp/cards/
   python scripts/pre_check_cards.py /sdcard/MagicProp/cards/ --fix
   python scripts/pre_check_cards.py /sdcard/MagicProp/cards/ --export-csv mapping.csv
   ```

### Step 5: 真机调试权限清单

首次安装后需手动授权:

| 权限 | 触发时机 | 说明 |
|------|----------|------|
| `RECORD_AUDIO` | 首次启动服务 | 麦克风语音识别 |
| `POST_NOTIFICATIONS` | 首次启动服务 (API 33+) | 前台服务通知 |
| `FOREGROUND_SERVICE` | 自动 (声明即得) | 后台常驻 |
| `FOREGROUND_SERVICE_MICROPHONE` | 自动 (API 34+) | 麦克风类型前台服务 |

**ADB 快速授权 (调试用):**
```bash
adb shell pm grant com.magicprop android.permission.RECORD_AUDIO
adb shell pm grant com.magicprop android.permission.POST_NOTIFICATIONS
```

### Step 6: 编译 & 安装

```bash
./gradlew.bat assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### Step 7: Git 初始化与分模块提交

```bash
cd C:\Users\35081\MagicProp
git init
git branch -M main

# 提交 1: Gradle 配置
git add settings.gradle.kts build.gradle.kts gradle.properties gradle/ app/build.gradle.kts app/proguard-rules.pro
git commit -m "build: Gradle 8.14 + AGP 8.5.2 + Kotlin 2.0.0 配置"

# 提交 2: Manifest 与资源
git add app/src/main/AndroidManifest.xml app/src/main/res/
git commit -m "manifest: 权限声明 + 前台服务 + 通知渠道资源"

# 提交 3: 核心层 (Application + DI + CardMapping)
git add app/src/main/java/com/magicprop/MagicPropApp.kt app/src/main/java/com/magicprop/di/ app/src/main/java/com/magicprop/repository/CardMapping.kt
git commit -m "core: Hilt DI + 牌面映射字典"

# 提交 4: 语音识别引擎
git add app/src/main/java/com/magicprop/stt/ app/src/main/java/com/magicprop/service/
git commit -m "feat: Vosk 离线语音识别 + 前台服务 + ≤2s连续匹配状态机"

# 提交 5: 数据层
git add app/src/main/java/com/magicprop/repository/CardRepository.kt app/src/main/java/com/magicprop/repository/MediaStoreWriter.kt app/src/main/java/com/magicprop/repository/CsvExporter.kt
git commit -m "feat: CardRepository + MediaStore写入 + CSV导出"

# 提交 6: UI 层
git add app/src/main/java/com/magicprop/ui/
git commit -m "ui: Compose 极简设置页 + ViewModel绑定"

# 提交 7: Python 辅助脚本
git add scripts/
git commit -m "tool: Python 牌面预检与映射导出脚本"
```

---

## GLM-5.1 → Claude Code 协同工作流

### /write 分段执行策略

由于项目文件较多，建议分段喂给 Claude Code:

```
# 段 1: 基础设施 (已由本次会话完成)
→ Gradle configs + Manifest + Resources + App/DI/Mapping

# 段 2: 核心引擎
→ VoskRecognizer + VoskForegroundService
→ 验证: 确认状态机逻辑、AudioRecord 初始化、通知更新

# 段 3: 数据层
→ CardRepository + MediaStoreWriter + CsvExporter
→ 验证: 确认 MediaStore API 使用、CSV 编码

# 段 4: UI
→ MainActivity + MainViewModel + Theme
→ 验证: 确认 Compose 编译、权限流程、状态绑定

# 段 5: 集成验证
→ gradlew assembleDebug
→ ADB 安装真机测试
```

### 构建验证命令

```bash
# 编译检查
./gradlew.bat assembleDebug 2>&1 | tail -20

# Lint 检查
./gradlew.bat lintDebug 2>&1 | tail -20

# 查看 APK 信息
aapt dump badging app/build/outputs/apk/debug/app-debug.apk | head -10

# 设备安装与日志
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb logcat -s VoskForegroundService VoskRecognizer CardRepository MediaStoreWriter
```

### 常见问题排查

| 问题 | 原因 | 解决 |
|------|------|------|
| Vosk `UnsatisfiedLinkError` | ABI 不匹配 | 确认设备架构, 检查 `ndk.abiFilters` |
| `foregroundServiceType` 崩溃 | API 34 需要类型声明 | 已在 Manifest 声明 `microphone` |
| MediaStore 写入 0 字节 | `IS_PENDING` 未清除 | 已在 finally 块清除 |
| 权限被拒后服务崩溃 | 未 catch SecurityException | 已在 Service 中捕获 |
| Vosk 模型加载失败 | 路径错误或文件不完整 | 检查目录下有 am/conf/graph 子目录 |
