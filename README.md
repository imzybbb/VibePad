# VibePad

> 把手机变成 Vibe Coding 的物理控制器：Android 双模控制器 App + Windows 离线语音服务。

VibePad 由两块组成：

- **Android App**（Kotlin + Jetpack Compose）：按住说话、自定义键位、光标/滚轮触控、实体音量键盲操，支持「局域网 WebSocket」与「纯蓝牙 HID」两种连接模式。
- **Windows 端**（Python）：`pc-server/server.py` 是 WebSocket 语音服务（内置 SenseVoice int8 离线识别，识别后直接剪贴板粘贴上屏）；`pc-server/launcher/panel.py` 是快捷启动面板（一键启停服务、显示本机 IP、下载模型、托盘常驻）。

## 功能一览

### Android 端（v1.6.2）

- **双模连接**
  - **局域网 WebSocket 模式**：默认地址 `192.168.1.100:8765`（占位默认值，连不上就在 App 设置里改成电脑实际 IP），路径 `/ws`，2.2 秒断线自动重连，显示 RTT 延迟。
  - **纯蓝牙 HID 模式**：基于 Android 原生 `BluetoothHidDevice` 复合键鼠描述符，电脑端零安装即可触发快捷键、滚轮、方向键，以及英文/符号逐字键入；内置 120 秒蓝牙可发现开关，可选实验性 Windows Alt-GBK 中文键入。
- **双端离线 SenseVoice 语音引擎**（原地录音，无输入法弹窗）
  - **电脑本地引擎**：手机按住说话，通过 `AudioRecord` 录 16kHz 单声道 16-bit PCM，松手推给 Windows `server.py`（`sherpa-onnx` CPU 离线跑 SenseVoice int8），识别后自动剪贴板无损粘贴上屏并回传文字预览。
  - **手机本地引擎**：App 内集成 `sherpa-onnx` v2.0.4 Android AAR，设置页按需下载 SenseVoice int8 模型（约 228 MB，支持 `hf-mirror.com` 与 HuggingFace 官方源），端侧离线转写后只把纯文本传给电脑（局域网粘贴 / 蓝牙逐字键入英文符号）。
  - **电脑热键兜底**：`Ctrl+Shift+D`、`Win+H`、`F13`。
- **全自定义按键布局（4 键 / 6 键可切换）**
  - 默认 6 键：`退格（长按连删）`、`空格`、`中英切换`（微软拼音 Left Shift，电脑端用 Win32 `keybd_event` 扫描码 `0x2A` 注入）、`新对话`、`停止回答（Esc）`、`切换模型（Ctrl+Shift+M）`。
  - 设置页 13 种预设动作任绑每个槽位，另有 `采纳`、`回输入框`、`换行 Shift+Enter`、`Open Agent`、`开关边栏`、`语音开关 Ctrl+Shift+D`、`全选清空`；内置 4 套客户端预设（对话客户端 / Antigravity / Cursor / VS Code）。
- **双向「光标与滚轮区」**：横向滑动发送左/右方向键微调光标，纵向滑动控制滚动，单次滑动自动锁定轴向。
- **v1.4 交互增强**
  - 按住说话滑动分支：上滑松手 = 取消本次录音（红色反馈），右滑松手 = 识别完自动回车直发（绿色反馈），原地松手 = 按默认设置粘贴/发送。
  - 三页横滑按键区：第 1 页 4/6 键快捷键；第 2 页 6 个自定义 Prompt 短语宏（标题 / 短语 / 是否自动回车均可改）；第 3 页终端与 Git 专页（Ctrl+C、↑+Enter、git status、git diff、Ctrl+L、Tab）。
  - 语音历史胶囊（最近 20 条）：顶栏时钟图标展开，支持一键重发粘贴 / 粘贴并回车 / 复制 / 清空。
  - **v1.5 新增**
  - 扩展页改为默认关闭（可独立开关）：设置页新增「显示 Prompt 宏页面」「显示终端与 Git 页面」两个开关，默认均为 false；关闭时主屏回归简洁单页自定义键并隐藏底部翻页条，设置里的 Prompt 短语编辑器也随之收起。语音历史、按住说话滑动分支（上滑取消 / 右滑直发）与 `hotwords.json` 沿用 v1.4。
  - 多模态图片直贴：局域网模式顶栏新增相机图标，支持拍照或相册选图，端侧校正 EXIF 方向并压缩为 1600px JPEG 发送（消息类型 `image_paste`）；电脑端写入 Windows 原生 CF_DIB 剪贴板并自动 Ctrl+V 粘贴（默认不自动回车）。
  - Agent 完工震动提醒：电脑端新增本地 HTTP 接口 `http://127.0.0.1:8766/notify`（支持 GET/POST）与 `/health`；触发后通过 WebSocket 广播 `agent_alert`，手机端三连强震动并弹系统通知与顶部可消除横幅。
  - 窗口感知自动适配：电脑端每 0.6s 通过 Win32 API 轮询当前前台软件，推送 `window_context` 到手机；手机状态卡实时显示电脑前台软件名，并按设置自动匹配快捷键预设/翻页。

  - **v1.6 新增**
  - 电脑端双语音推理引擎（手机设置页一键切换）：「SenseVoice CPU」默认锁定中文语境（zh）、4 线程；「Faster-Whisper Large-v3-Turbo GPU」走 CUDA 12 / cuDNN 9（float16），模型 `deepdml/faster-whisper-large-v3-turbo-ct2` 经 `hf-mirror.com` 自动下载，内置程序员术语 `initial_prompt`。
  - 延迟优化：粘贴与剪贴板还原解耦（Ctrl+V 后立即解锁手机，旧剪贴板还原改后台异步；剪贴板为图片/非文本自动跳过备份）；手机录音自动裁切首尾空白静音；音频改用 WebSocket 二进制帧（VP01 协议）直传，兼容旧 JSON 帧。
  - 局域网自动发现：电脑端 UDP 8767 发现服务，手机设置页「扫描局域网电脑」列出后点选连接。
  - 可选连接密码：`server_config.json` 的 `security.auth_token`（默认留空免密），WebSocket 鉴权 `?token=...`，校验失败关闭码 4001。

  - **v1.6.1 修复**
  - 按住说话零阻塞：`AudioRecord` 建/录/放 + 静音裁切移到独立 `VibePad-AudioWorker` 串行线程，20ms 小帧读取，主线程零阻塞；抬起 160ms 完整退场动画、按下 50ms 瞬响应。
  - 快速连点会话隔离（`sessionId`）：按 < 250ms 立即作废并提示「说话时间过短」，不抢麦、不卡 UI。
  - 识别卡死修复：`ack` 未识别到语音、断线或 > 8 秒超时自动解锁，可连续抢按；电脑端 `server.py` 上游已合入 `RLock` 死锁修复。

  - **v1.6.2 修复**
  - 语音尾音完整性：抬起仍 0ms 收回界面，但后台音频线程继续采集 260ms 尾音（期间再按立刻抢占新会话）；静音裁切阈值 0.012 → 0.006（前留 200ms / 后留 280ms），结尾追加 250ms 静音缓冲防 CTC 模型吞末字。
  - 手机本地引擎锁 `language = "zh"`（消除短句蹦日文假名）；录音源从 `VOICE_RECOGNITION` 切回 `MIC` 并加带上限的轻度自动增益归一化（最高 5x，静音底噪不放大）。
  - 蓝牙 HID 模式防呆：切到蓝牙模式时若当前停在「电脑本地引擎」自动改手机本地引擎（有模型时）或电脑热键；报错/拦截/未识别/说话过短时自动清空旧转写残留。

- **实体音量键盲操 + 后台保活**：前台接管音量键（按住音量下 = 按住说话，单按音量上 = 回车）；连接、蓝牙与端侧推理托管在 `VibeLinkService` 前台保活服务，`MainActivity` 配置了 `configChanges`，分屏/浮窗/退后台不断连。
- **视觉规范**：纯黑 OLED 工业风（`#0A0A0A` 画布 / `#151516` 卡片 / `#2E63FF` 单主色 / 零 Emoji 等线宽矢量图标 / `tabular-nums` 等宽数字）。

### Windows 端

- `server.py`：WebSocket 服务（`0.0.0.0:8765`，`max_size=20MB`），内置 SenseVoice int8 离线识别（`sherpa-onnx` CPU，6 线程），热词纠偏 / 口水词清洗（热加载），单实例保护（命名互斥量 + 端口检查）。
- `hotwords.json`：热词纠偏表与可选 OpenAI 兼容轻量 LLM 润色开关（默认关闭，填 API Key 可启用）。
- 本地 HTTP 接口（v1.5）：`http://127.0.0.1:8766/notify?title=...&msg=...`（GET/POST）向已连接的手机广播 `agent_alert`（完工震动提醒）；`/health` 返回 `{"ok": true, "version": "1.5.0", "clients": N}`。
- 图片粘贴（v1.5）：收到 `image_paste` 后将图片写入 Windows 原生 CF_DIB 剪贴板并自动 Ctrl+V 粘贴。
- 窗口感知（v1.5）：每 0.6s 轮询当前前台窗口标题/进程，向手机推送 `window_context`。
- 双推理引擎（v1.6）：`server_config.json` 的 `asr_engine` 为 `sensevoice`（默认，CPU/zh/4 线程）或 `whisper_gpu`（faster-whisper large-v3-turbo，CUDA 12 / cuDNN 9 float16）。
- 面板双引擎（v1.6）：启动面板里「当前引擎」下拉可自由切换 SenseVoice / Whisper GPU（写入 `server_config.json` 并自动重启服务）；Whisper 区有「安装依赖」「下载模型」按钮，状态徽章显示 未安装/未下载模型/已就绪。
- 通知中心监听（v1.6）：只读监测 Windows 通知中心数据库 `wpndatabase.db`，命中 `server_config.json` 的 `notification_monitor.app_whitelist` 且电脑键鼠空闲超过 15 秒时自动通知手机；8766 `/notify` 接口继续保留。
- UDP 自动发现（v1.6）：监听 UDP 8767，响应局域网内手机的扫描请求（返回主机名/端口/版本）。
- 可选连接密码（v1.6）：`server_config.json` 的 `security.auth_token`，空 = 免密。
- `launcher/panel.py`：PyQt6 面板 —— 启动/停止服务、显示本机可用地址（可一键复制）、模型下载（进度/断点续传/失败换源）、实时日志、最小化到托盘（可单实例，再次打开只会唤起已有面板）。

## 仓库结构

```
VibePad/
├── app/                              # Android 工程（Kotlin + Jetpack Compose）
├── gradle/  build.gradle.kts  settings.gradle.kts  gradle.properties
├── download-aar.bat                  # 本地 Android Studio 构建前拉取 sherpa-onnx AAR
├── .github/workflows/build-apk.yml   # 推送到 main 时自动云端构建 Debug APK
├── pc-server/
│   ├── server.py                     # Windows 语音服务（WebSocket + SenseVoice + 热词）
│   ├── hotwords.json                 # 热词纠偏 / 口水词清洗（热加载）
│   ├── requirements.txt              # websockets / pyautogui / pyperclip / numpy / sherpa-onnx / Pillow
│   ├── requirements-gpu.txt          # faster-whisper + nvidia-cublas-cu12 + nvidia-cudnn-cu12（GPU 引擎）
│   ├── install-whisper-gpu.bat       # 一键安装 GPU 引擎依赖
│   ├── server_config.json            # 双引擎 / 白名单 / 空闲阈值 / 可选 auth_token（留空）
│   ├── start.bat                     # 直接启动 server.py
│   └── launcher/                     # 快捷启动面板（PyQt6）
│       ├── panel.py
│       ├── requirements.txt          # PyQt6
│       ├── start.bat                 # 首次运行自动建 venv、装依赖并启动面板
│       └── assets/icon.ico
└── README.md
```

## 架构

```
手机 App (Kotlin)
   ├─ 按住说话：16kHz PCM ──ws://<PC_IP>:8765/ws──▶  pc-server：SenseVoice 离线识别 ──▶ 剪贴板粘贴上屏 + 回传文本
   ├─ 文本 / 按键 / 滚动 / 光标 ───────────────────▶  pc-server：pyautogui 注入键鼠
   └─ 蓝牙 HID 模式 ────────────────────────────────▶  Windows 原生蓝牙键鼠（电脑零安装）
```

## 下载与安装（Releases）

到 [Releases](../../releases) 下载双端成品：

| 文件 | 说明 |
| --- | --- |
| `VibePad-v1.6.2-android.apk` | 安卓安装包（Android 9+） |
| `VibePad-PC-Launcher-v1.6.2.zip` | Windows 端：`VibePadPanel.exe` 快捷启动面板 + `pc-server` 源码 |

### Android 端

1. 下载 APK 装到 Android 9+ 手机（允许未知来源安装）。
2. 打开 App，默认就是「局域网 WebSocket」模式。

### Windows 端

前置：Python 3.10+（安装时勾选 **Add python.exe to PATH**）。

1. 解压 `VibePad-PC-Launcher-v1.6.2.zip`。
2. 首次先双击 `pc-server\launcher\start.bat`：自动创建 `pc-server\.venv`、安装依赖并打开面板（只需一次）。
3. 之后直接双击 `VibePadPanel.exe` 即可打开面板（可最小化到托盘，单实例）。
4. 面板里点「启动服务」；「语音识别引擎」点「下载模型」（或首次启动服务时自动下载 228 MB 模型，走 hf-mirror）。
5. 把面板上显示的地址（形如 `192.168.x.x:8765`，同网段的那个）填进手机 App 的局域网设置，点「连接桌面端」。

不用面板也行：`pip install -r pc-server/requirements.txt` 后 `python pc-server/server.py`。

## 使用说明

### 局域网模式

- 手机与电脑必须在同一局域网且能互通；面板会同时显示主地址和其他网卡地址，选跟手机同网段的那个。
- 如果 Windows 防火墙弹窗，选「允许」，或手动为 Python 放行 8765 TCP / 8766 TCP / 8767 UDP 入站。
- 手机设置页「扫描局域网电脑」可自动发现电脑（UDP 8767）；在 `server_config.json` 填 `security.auth_token` 可加连接密码。
- 语音：按住「按住说话」或音量下键 → 松手 → 电脑端识别并粘贴到当前光标处。

### 蓝牙 HID 模式

1. 手机系统蓝牙里和 Windows 完成配对（在 App 设置点「开启 120 秒可发现」更省事）。
2. App 顶部切到「蓝牙 HID」，选已配对电脑，点「连接」。
3. 电脑端无需安装任何软件；英文/符号可直接逐字键入（中文方案见 App 内说明与实验性开关）。

### 实体音量键

- 前台时：**按住音量下键 = 按住说话**，**单按音量上键 = 回车发送**。

## 双端通信协议

WebSocket：`ws://<PC_IP>:8765/ws`（`max_size = 20MB`）。消息为 JSON：

| type | 方向 | 字段 | 说明 |
| --- | --- | --- | --- |
| `ping` | 手机 → 电脑 | `ts` | 回复 `pong`（带 `ts`、`pc_asr_ready`） |
| `hello` | 电脑 → 手机 | `pc_asr_ready` | 连接建立时发送 |
| `text` | 手机 → 电脑 | `text`, `auto_enter` | 粘贴文本（可选回车） |
| `audio_pcm` | 手机 → 电脑 | `pcm_b64`, `sample_rate`, `auto_enter` | 16kHz int16 PCM → PC SenseVoice 识别 → 回传 `transcript` |
| `key` | 手机 → 电脑 | `action`, `preset` | `enter` / `accept` / `reject` / `focus` / `new_chat` / `ptt_down` / `ptt_up` / `backspace` / `space` / `toggle_cn_en` / `new_line` / `win_h_down` / `win_h_up` … |
| `scroll` | 手机 → 电脑 | `delta` | 滚轮 |
| `cursor` | 手机 → 电脑 | `dir`: `left` / `right` | 左右方向键 |
| `image_paste` | 手机 → 电脑 | `image_b64`, `auto_enter` | v1.5：图片（JPEG base64）→ 写入 CF_DIB 剪贴板并 Ctrl+V 粘贴 |
| `window_context` | 电脑 → 手机 | 前台软件名等 | v1.5：窗口感知，供手机自动适配预设 |
| `agent_alert` | 电脑 → 手机 | `title`, `msg` | v1.5：Agent 完工提醒 → 手机三连震动 + 通知横幅 |
| 二进制帧 | 手机 → 电脑 | VP01 | v1.6：录音音频二进制直传（省 Base64 33%，兼容旧 JSON `audio_pcm`） |
| `set_pc_engine` | 手机 → 电脑 | `engine` | v1.6：切换电脑端推理引擎（sensevoice / whisper_gpu） |
| `asr_status` | 电脑 → 手机 | `engine`, `ready`, `available` | v1.6：引擎状态回传 |

## 构建

### Android

- **云端（推荐）**：push 到 `main` 分支 → GitHub Actions 自动下载 `sherpa-onnx-2.0.4.aar` → `gradle assembleDebug` → 在运行记录底部下载 `VibePad-v1.6.2-debug-apk` 工件（解压即 `app-debug.apk`）。
- **本地**：Android Studio（Ladybug 或更新，JDK 17）打开本目录；先运行 `download-aar.bat`（下载 `app/libs/sherpa-onnx.aar`），再 `Build → Build Bundle(s) / APK(s) → Build APK(s)`。

### Windows 端

- 依赖：`pc-server/requirements.txt`（websockets / pyautogui / pyperclip / numpy / sherpa-onnx / Pillow）、可选 GPU 引擎 `pc-server/requirements-gpu.txt`（faster-whisper + CUDA 12/cuDNN 9 wheels，RTX 独显），面板依赖 `pc-server/launcher/requirements.txt`（PyQt6）。
- GPU 引擎：运行 `pc-server\install-whisper-gpu.bat`（或在 venv 里 `pip install -r pc-server/requirements-gpu.txt`），server.py 会自动注册 pip 装好的 NVIDIA DLL 目录，无需另装 CUDA Toolkit；手机设置页可切 PC 引擎。
- 模型：首次启动自动下载到 `pc-server/models/sensevoice-int8/`（`tokens.txt` + `model.int8.onnx` ≈ 228 MB）；也可以用面板的「下载模型」按钮（支持断点续传）。
- 也可以自己建环境：`uv venv .venv --python 3.11` + `uv pip install -r requirements.txt`。

## 常见问题

- **手机连不上**：先确认手机和电脑在同一局域网并能互通（看面板的「其他地址」里有没有同网段 IP）；再查 Windows 防火墙是否放行 8765 入站。
- **服务好像开了好几个 / 端口被占**：`server.py` 自带单实例互斥（命名互斥量 + 端口检查），重复启动会直接退出；面板「停止服务」会按进程树结束。
- **模型下载慢或失败**：默认走 `hf-mirror.com`，失败自动切 `huggingface.co`，支持断点续传；也可手动把 `tokens.txt` 与 `model.int8.onnx` 放进 `pc-server/models/sensevoice-int8/`。
- **更新 App**：到 Releases 下载新 APK 覆盖安装（设置与模型会保留）。

## 第三方与致谢

- [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) — 端侧/桌面离线语音识别框架（SenseVoice int8）
- [SenseVoice](https://github.com/FunAudioLLM/SenseVoice) — 语音识别模型
- OkHttp、Jetpack Compose、Kotlin、PyQt6

## 许可

[MIT + NO CLAUDE (MITNC-1.0)](LICENSE)
