# 中国象棋 · 离线纯净原生 Android

> 一款零权限、全离线的原生 Android 中国象棋。纯 Java + 自定义 View，无 Gradle、无第三方依赖、无网络请求。

**下载 APK**：[GitHub Releases · v2.12](https://github.com/jinkdx/xiangqi-android/releases/tag/v2.12) · [在线下载页](https://a434d3eb11dfbde11.app.workbuddy.host/?sharecode=JTXIN7GGUG)

| 项 | 值 |
| --- | --- |
| 包名 | `com.pure.chess` |
| 当前版本 | 2.12（versionCode 19） |
| 最低系统 | Android 5.0（minSdk 21）· targetSdk 34 |
| APK | `xiangqi-pure.apk` · 320,607 字节 · MD5 `247a5cb99bf3c662aba8f10bcf089388` |
| 权限 | **零权限** |
| 签名 | v1 + v2 + v3，同签名可直接覆盖安装 |

## 特性

- **木质棋盘 + 楷体雕刻感棋子**：采用車/馬/砲/將/士/象等传统字形，棋子文字居中校准
- 完整中国象棋走子规则、将军判定与胜负判定，支持悔棋
- **人机对战**：多档难度，打开即默认「中级 · 执红先行」；AI 走子速度可调，便于看清
- **双人同屏**：可选「黑子旋转 180°」——只旋转黑色棋子的朝向，不翻转整盘
- **声画同步**：落子木质碰撞音效 +「将军」「吃」语音播报，均在走子动画结束后触发
- 走子动画、提示、新局、认输、底部选项抽屉（难度 / 先后手 / 音效 / 速度 / 黑子方向）
- 内置**残局关卡**（`Puzzle`），另有 `tools/` 下的残局生成与求解工具
- 崩溃步骤日志与离线诊断页，方便无网络环境排查问题

## 源码结构

```text
AndroidManifest.xml        清单（minSdk 21 / targetSdk 34 / 零权限）
src/com/pure/chess/        全部 Java 源码（纯代码 UI）
assets/voice_check.wav     「将军」语音
assets/voice_capture.wav   「吃」语音
tools/                     残局生成 / 求解工具（GenPuzzles、Solver）
res/mipmap-*/              ic_launcher 图标（含自适应前景）
res/values/                strings.xml / styles.xml
assets/kai.ttf             楷体字形子集（棋子文字）
build.sh                   手工构建脚本
.gitignore                 排除 build/ 产物与密钥
```

| 类 | 职责 |
| --- | --- |
| `Board.java` | 棋盘状态、走子规则、将军与胜负判定 |
| `Engine.java` | 多档人机 AI 搜索与局面评估 |
| `BoardView.java` | 木质纹理预渲染、棋子绘制、走子动画、黑子旋转 180° |
| `MainActivity.java` | 顶栏 / 棋盘 / 底部栏 / 选项抽屉、对局流程、音效与播报调度 |
| `Snd.java` | 程序化合成木质落子声与语音播放 |
| `Puzzle.java` | 残局关卡数据 |
| `Crash.java` / `CrashActivity.java` | 崩溃步骤日志与离线诊断页 |

## 从源码构建

本工程**不使用 Gradle**，直接调用 Android SDK 命令行工具手工构建。

### 环境要求

- JDK 11+（`javac --release 11`）
- Android SDK：`build-tools 34.0.0` + `platforms/android-34`
- `zip` / `jar`（JDK 自带）、`keytool`
- 一个签名 keystore

### 步骤

```bash
# 1) 生成调试签名库（一次性）
keytool -genkeypair -v -keystore /tmp/xiangqi.keystore -alias chess \
  -keyalg RSA -keysize 2048 -validity 10000 \
  -storepass '<你的口令>' -keypass '<你的口令>'

# 2) 修改 build.sh 顶部的 SDK 路径、工程路径和 apksigner 口令，使其匹配本机
# 3) 构建
bash build.sh
```

产物为 `xiangqi-pure.apk`（已 zipalign 对齐、v1+v2+v3 签名）。

> **关于 `build.sh`**：脚本内保留了原开发机的绝对路径（`/root/proj/...`、`/opt/android-sdk`）和一个**本地调试用的示例口令**；`keystore` 文件本身**未随仓库分发**。公开仓库里该口令只是示例值，clone 后请改成自己的路径与口令，**切勿把真实发布密钥的口令写进版本库**。

### 构建链

```text
aapt2 compile --dir res                  -> res.zip
aapt2 link -A assets -I android.jar      -> base.apk
javac --release 11 -cp android.jar       -> *.class
jar cf classes.jar
d8 --min-api 21 --lib android.jar        -> classes.dex
zip -j base.apk classes.dex
zipalign -f 4                            -> aligned.apk
apksigner sign --v1/v2/v3                -> 最终 APK
```

## 版本历史

- **v2.3**：首版，完整走子规则 + 人机对战。
- **v2.3 → v2.12 迭代**：木质棋盘与楷体雕刻棋子、字形与居中修正、程序化音效与语音播报、人机默认中级执红、双人黑子旋转 180°、走子动画与声画同步、AI 速度可调；并陆续修复返回手势失效、棋盘色彩闪变、进入即自动走棋、报「吃」过早等问题。
- **v2.12（当前）**：versionCode 19，见 [Release v2.12](https://github.com/jinkdx/xiangqi-android/releases/tag/v2.12)。

## 隐私与承诺

- **零权限**：`AndroidManifest.xml` 不申请任何权限
- 无广告、无登录、无统计 SDK、无网络请求、不收集任何信息
- 字体与音效全部随包内置，**完全离线运行**
- 界面为纯代码绘制的自定义 View，无 XML 布局、无第三方依赖

## 许可

本项目采用 [MIT License](LICENSE) 开源，可自由使用、修改与再分发（包括商用），只需保留版权与许可声明。
棋类规则与通用棋谱格式属公有领域常识。
