# 语镜 · MagicProp

一款为**近景纸牌魔术**打造的“预言”辅助工具（Android）。

## 核心效果

观众说出一张牌（例如“方块七”），App 在后台用离线语音识别听到，随后把这张牌的**实拍照片**写进手机相册，并把照片时间伪造到过去（默认 30 分钟前，可调天数/分钟）。你把手机递给观众翻相册时，照片看上去是演出前就拍好的——预言成立。

App 本身全程不上屏，观众看不到任何界面；命中时用手震动作提示表演者，避免出现声音。

## 技术栈

- Kotlin + Jetpack Compose（Material 3）+ Hilt + KSP
- 离线语音识别：[Vosk](https://alphacephei.com/vosk/)（中文小模型随包内嵌，大模型可下载或从 zip 导入）
- 识别增强：Vosk grammar 限定为 52 张牌名 + 谐音变体；拼音 Levenshtein 兜底；花色/点数分次说可在 15 秒窗口内合并
- 前台服务持续监听（`foregroundServiceType=microphone`）
- 相册写入：直接写 `Pictures/MagicProp/`，并通过 `MediaStore` 回写 `DATE_TAKEN` / `DATE_ADDED` 实现时间提前

## 目录结构

```
app/src/main/java/com/magicprop/
├── repository/   # 牌面映射、牌面仓库、拼音模糊匹配、相册写入、CSV 导出
├── service/      # 语音监听前台服务、模型下载服务
├── stt/          # Vosk 引擎、grammar 生成、VAD、模型下载/解压/校验、内存守卫
└── ui/           # Compose 主界面、ViewModel、主题
app/src/main/assets/
├── cards/            # 52 张牌面图（红桃/方块/梅花/黑桃 × A~K）
└── vosk-model-small/ # 内嵌小模型，首次启动解压
```

## 构建

- JDK 21、Android SDK 34、Gradle 8.14（wrapper 已入库）
- 首次构建前创建 `local.properties` 写入 `sdk.dir=...`
- 版本：1.1.0.alpha（versionCode 3），applicationId `com.magicprop`，minSdk 26

## 未入库的内容

| 排除项 | 原因 |
|---|---|
| `app/release.jks` | 签名私钥，不应进版本库；release 构建需自备该文件 |
| `local.properties` | 本机 SDK 路径，每台机器不同 |
| `build/`、`*.apk` | 构建产物；APK 单个 100 MB+，超过 GitHub 单文件限制 |
| `hs_err_pid*.log` | Gradle 崩溃日志 |

> 注意：`app/build.gradle.kts` 里的 release 签名口令目前是明文写死的。若本仓库将来转为公开，请先把口令改为从 `local.properties` 或环境变量读取。

## 用途声明

仅用于纸牌魔术表演与娱乐。请不要用于任何声称具有真实预测能力、或误导他人的场合。
