"""
VibePad Windows Companion Server v1.5
- Multimodal: receives phone photos/screenshots -> writes Windows CF_DIB clipboard -> auto Ctrl+V
- Reverse link 1: HTTP POST/GET http://127.0.0.1:8766/notify -> broadcasts Agent completion alert & vibration to phone
- Reverse link 2: polls Windows foreground app -> pushes window_context to auto-adapt preset & deck page
- Voice: Phone/PC offline SenseVoice + hotwords.json live reload + optional LLM polish (default OFF)
"""

import asyncio
import base64
import ctypes
import io
import json
import os
import re
import socket
import sys
import threading
import time
import urllib.parse
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import numpy as np
import pyautogui
import pyperclip
import websockets

pyautogui.FAILSAFE = False
pyautogui.PAUSE = 0.01

HOST = "0.0.0.0"
WS_PORT = 8765
HTTP_NOTIFY_PORT = 8766
SERVER_VERSION = "1.5.0"

BASE_DIR = Path(__file__).resolve().parent
HOTWORDS_FILE = BASE_DIR / "hotwords.json"
MODEL_DIR = BASE_DIR / "models" / "sensevoice-int8"
MODEL_FILE = MODEL_DIR / "model.int8.onnx"
TOKENS_FILE = MODEL_DIR / "tokens.txt"

MIRROR_URLS = [
    "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
    "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
]

recognizer = None
asr_lock = threading.Lock()
_hotwords_cache = {"mtime": -1.0, "data": {}}

CONNECTED_CLIENTS = set()
MAIN_LOOP = None
LAST_WINDOW_CONTEXT = {
    "app": "",
    "title": "",
    "context": "",
    "suggested_preset": None,
    "suggested_page": None,
}


def get_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"


def load_hotwords_config() -> dict:
    if not HOTWORDS_FILE.exists():
        return {}
    try:
        mtime = HOTWORDS_FILE.stat().st_mtime
        if mtime != _hotwords_cache["mtime"]:
            with open(HOTWORDS_FILE, "r", encoding="utf-8") as f:
                _hotwords_cache["data"] = json.load(f)
            _hotwords_cache["mtime"] = mtime
        return _hotwords_cache["data"]
    except Exception as e:
        print(f"[Hotwords] Failed to read hotwords.json: {e}")
        return _hotwords_cache["data"]


def polish_with_llm(text: str, llm_cfg: dict) -> str:
    api_key = str(llm_cfg.get("api_key", "")).strip()
    if not llm_cfg.get("enabled") or not api_key:
        return text
    base_url = str(llm_cfg.get("base_url", "https://api.deepseek.com/v1")).rstrip("/")
    model = str(llm_cfg.get("model", "deepseek-chat"))
    timeout_sec = float(llm_cfg.get("timeout_sec", 4.0))
    sys_prompt = str(llm_cfg.get("system_prompt", "只修正口语错字和术语，直接返回结果。"))

    payload = json.dumps({
        "model": model,
        "temperature": 0.1,
        "messages": [
            {"role": "system", "content": sys_prompt},
            {"role": "user", "content": text},
        ],
    }).encode("utf-8")

    req = urllib.request.Request(
        f"{base_url}/chat/completions",
        data=payload,
        headers={
            "Content-Type": "application/json",
            "Authorization": f"Bearer {api_key}",
        },
        method="POST",
    )
    try:
        with urllib.request.urlopen(req, timeout=timeout_sec) as resp:
            body = json.loads(resp.read().decode("utf-8"))
            polished = body["choices"][0]["message"]["content"].strip()
            return polished if polished else text
    except Exception as e:
        print(f"[LLM Polish] Fallback to cleaned text ({e})")
        return text


def postprocess_transcript(text: str) -> str:
    cfg = load_hotwords_config()
    if not cfg.get("enabled", True):
        return text

    out = text.strip()
    for pat in cfg.get("filler_patterns", []):
        try:
            out = re.sub(pat, "", out)
        except re.error:
            pass

    replacements = cfg.get("replacements", {})
    for src in sorted(replacements.keys(), key=len, reverse=True):
        dst = str(replacements[src])
        if src:
            out = out.replace(src, dst)

    out = re.sub(r"\s{2,}", " ", out).strip()
    llm_cfg = cfg.get("llm_polish", {})
    if isinstance(llm_cfg, dict) and llm_cfg.get("enabled"):
        out = polish_with_llm(out, llm_cfg)
    return out


def download_file_with_fallback(filename: str, dest: Path) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    part = dest.with_suffix(dest.suffix + ".part")
    last_err = None
    for base in MIRROR_URLS:
        url = f"{base}/{filename}"
        print(f"[Model] Downloading {filename} from {base} ...")
        try:
            req = urllib.request.Request(url, headers={"User-Agent": f"VibePad/{SERVER_VERSION}"})
            with urllib.request.urlopen(req, timeout=60) as resp, open(part, "wb") as out:
                total = int(resp.headers.get("Content-Length", "0"))
                downloaded = 0
                last_print = 0.0
                while True:
                    chunk = resp.read(256 * 1024)
                    if not chunk:
                        break
                    out.write(chunk)
                    downloaded += len(chunk)
                    now = time.time()
                    if total > 0 and now - last_print >= 1.5:
                        last_print = now
                        pct = downloaded * 100.0 / total
                        print(f"[Model] {filename}: {downloaded // (1024*1024)} / {total // (1024*1024)} MB ({pct:.1f}%)")
            part.replace(dest)
            print(f"[Model] Saved {dest}")
            return
        except Exception as e:
            last_err = e
            print(f"[Model] Failed from {base}: {e}")
    raise RuntimeError(f"Unable to download {filename}: {last_err}")


def init_pc_sensevoice() -> None:
    global recognizer
    try:
        import sherpa_onnx
    except ImportError:
        print("[ASR] sherpa-onnx not installed; PC local ASR disabled (text & image modes still work).")
        return

    try:
        if not TOKENS_FILE.exists() or TOKENS_FILE.stat().st_size < 10_000:
            download_file_with_fallback("tokens.txt", TOKENS_FILE)
        if not MODEL_FILE.exists() or MODEL_FILE.stat().st_size < 100_000_000:
            download_file_with_fallback("model.int8.onnx", MODEL_FILE)

        threads = max(2, min(6, (os.cpu_count() or 4)))
        rec = sherpa_onnx.OfflineRecognizer.from_sense_voice(
            model=str(MODEL_FILE),
            tokens=str(TOKENS_FILE),
            language="auto",
            use_itn=True,
            num_threads=threads,
        )
        with asr_lock:
            recognizer = rec
        print(f"[ASR] PC SenseVoice ready ({threads} CPU threads).")
    except Exception as e:
        print(f"[ASR] Failed to initialize PC SenseVoice: {e}")


def transcribe_pcm16(pcm_bytes: bytes, sample_rate: int = 16000) -> str:
    with asr_lock:
        rec = recognizer
    if rec is None:
        return ""
    samples = np.frombuffer(pcm_bytes, dtype=np.int16).astype(np.float32) / 32768.0
    if samples.size < sample_rate // 5:
        return ""
    stream = rec.create_stream()
    stream.accept_waveform(sample_rate, samples)
    rec.decode_stream(stream)
    return stream.result.text.strip()


def set_windows_clipboard_dib(dib_bytes: bytes) -> bool:
    if os.name != "nt":
        return False

    CF_DIB = 8
    GMEM_MOVEABLE = 0x0002

    user32 = ctypes.windll.user32
    kernel32 = ctypes.windll.kernel32

    user32.OpenClipboard.argtypes = [ctypes.c_void_p]
    user32.OpenClipboard.restype = ctypes.c_bool
    user32.EmptyClipboard.argtypes = []
    user32.EmptyClipboard.restype = ctypes.c_bool
    user32.SetClipboardData.argtypes = [ctypes.c_uint, ctypes.c_void_p]
    user32.SetClipboardData.restype = ctypes.c_void_p
    user32.CloseClipboard.argtypes = []
    user32.CloseClipboard.restype = ctypes.c_bool

    kernel32.GlobalAlloc.argtypes = [ctypes.c_uint, ctypes.c_size_t]
    kernel32.GlobalAlloc.restype = ctypes.c_void_p
    kernel32.GlobalLock.argtypes = [ctypes.c_void_p]
    kernel32.GlobalLock.restype = ctypes.c_void_p
    kernel32.GlobalUnlock.argtypes = [ctypes.c_void_p]
    kernel32.GlobalUnlock.restype = ctypes.c_bool
    kernel32.GlobalFree.argtypes = [ctypes.c_void_p]
    kernel32.GlobalFree.restype = ctypes.c_void_p

    h_mem = kernel32.GlobalAlloc(GMEM_MOVEABLE, len(dib_bytes))
    if not h_mem:
        return False

    ptr = kernel32.GlobalLock(h_mem)
    if not ptr:
        kernel32.GlobalFree(h_mem)
        return False

    ctypes.memmove(ptr, dib_bytes, len(dib_bytes))
    kernel32.GlobalUnlock(h_mem)

    opened = False
    for _ in range(5):
        if user32.OpenClipboard(None):
            opened = True
            break
        time.sleep(0.03)

    if not opened:
        kernel32.GlobalFree(h_mem)
        return False

    try:
        user32.EmptyClipboard()
        res = user32.SetClipboardData(CF_DIB, h_mem)
        if not res:
            kernel32.GlobalFree(h_mem)
            return False
        return True
    finally:
        user32.CloseClipboard()


def paste_image_bytes(image_bytes: bytes, auto_enter: bool = False) -> tuple[bool, str]:
    try:
        from PIL import Image
    except ImportError:
        return False, "电脑端缺少 Pillow 依赖，请重新运行 start.bat 安装"

    try:
        img = Image.open(io.BytesIO(image_bytes)).convert("RGB")
        bmp_io = io.BytesIO()
        img.save(bmp_io, format="BMP")
        dib_bytes = bmp_io.getvalue()[14:]  # Strip 14-byte BMP file header for CF_DIB
        if not set_windows_clipboard_dib(dib_bytes):
            return False, "写入 Windows 图片剪贴板失败"
        time.sleep(0.06)
        pyautogui.hotkey("ctrl", "v")
        if auto_enter:
            time.sleep(0.25)
            pyautogui.press("enter")
        return True, f"图片已粘贴（{img.width}x{img.height}）"
    except Exception as e:
        return False, f"图片处理失败：{e}"


def get_windows_foreground_info() -> tuple[str, str]:
    if os.name != "nt":
        return "", ""
    try:
        user32 = ctypes.windll.user32
        kernel32 = ctypes.windll.kernel32

        user32.GetForegroundWindow.restype = ctypes.c_void_p
        user32.GetWindowTextLengthW.argtypes = [ctypes.c_void_p]
        user32.GetWindowTextLengthW.restype = ctypes.c_int
        user32.GetWindowTextW.argtypes = [ctypes.c_void_p, ctypes.c_wchar_p, ctypes.c_int]
        user32.GetWindowThreadProcessId.argtypes = [ctypes.c_void_p, ctypes.POINTER(ctypes.c_ulong)]

        hwnd = user32.GetForegroundWindow()
        if not hwnd:
            return "", ""

        length = user32.GetWindowTextLengthW(hwnd)
        title_buf = ctypes.create_unicode_buffer(length + 1)
        if length > 0:
            user32.GetWindowTextW(hwnd, title_buf, length + 1)
        title = title_buf.value

        pid = ctypes.c_ulong(0)
        user32.GetWindowThreadProcessId(hwnd, ctypes.byref(pid))

        proc_name = ""
        if pid.value:
            PROCESS_QUERY_LIMITED_INFORMATION = 0x1000
            kernel32.OpenProcess.argtypes = [ctypes.c_uint, ctypes.c_bool, ctypes.c_ulong]
            kernel32.OpenProcess.restype = ctypes.c_void_p
            kernel32.QueryFullProcessImageNameW.argtypes = [
                ctypes.c_void_p,
                ctypes.c_uint,
                ctypes.c_wchar_p,
                ctypes.POINTER(ctypes.c_ulong),
            ]
            kernel32.CloseHandle.argtypes = [ctypes.c_void_p]

            h_proc = kernel32.OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION, False, pid.value)
            if h_proc:
                try:
                    size = ctypes.c_ulong(512)
                    exe_buf = ctypes.create_unicode_buffer(512)
                    if kernel32.QueryFullProcessImageNameW(h_proc, 0, exe_buf, ctypes.byref(size)):
                        proc_name = os.path.basename(exe_buf.value)
                finally:
                    kernel32.CloseHandle(h_proc)
        return proc_name, title
    except Exception:
        return "", ""


def classify_window_context(proc_name: str, title: str) -> dict:
    p = proc_name.lower()
    t = title.lower()

    if any(k in p for k in ("windowsterminal", "wt.exe", "powershell", "pwsh", "cmd.exe", "mintty", "wezterm", "alacritty", "conhost")):
        return {
            "app": "Terminal",
            "title": title[:60],
            "context": "terminal",
            "suggested_preset": None,
            "suggested_page": "terminal",
        }
    if "antigravity" in p or "antigravity" in t:
        return {
            "app": "Antigravity",
            "title": title[:60],
            "context": "ide_antigravity",
            "suggested_preset": "antigravity",
            "suggested_page": "custom",
        }
    if "cursor" in p or " - cursor" in t:
        return {
            "app": "Cursor",
            "title": title[:60],
            "context": "ide_cursor",
            "suggested_preset": "cursor",
            "suggested_page": "custom",
        }
    if p == "code.exe" or "visual studio code" in t:
        return {
            "app": "VS Code",
            "title": title[:60],
            "context": "ide_vscode",
            "suggested_preset": "vscode",
            "suggested_page": "custom",
        }
    if any(k in p for k in ("chrome", "msedge", "firefox", "arc", "brave", "chatgpt", "claude", "dia")):
        friendly = "Browser"
        if "msedge" in p:
            friendly = "Edge"
        elif "chrome" in p:
            friendly = "Chrome"
        elif "claude" in p or "claude" in t:
            friendly = "Claude"
        elif "chatgpt" in p or "chatgpt" in t:
            friendly = "ChatGPT"
        elif "gemini" in t:
            friendly = "Gemini"
        return {
            "app": friendly,
            "title": title[:60],
            "context": "chat_app",
            "suggested_preset": "chat_app",
            "suggested_page": "custom",
        }

    clean_app = os.path.splitext(proc_name)[0] if proc_name else ""
    return {
        "app": clean_app[:18],
        "title": title[:60],
        "context": "other",
        "suggested_preset": None,
        "suggested_page": None,
    }


async def broadcast_json(payload: dict) -> None:
    if not CONNECTED_CLIENTS:
        return
    raw = json.dumps(payload, ensure_ascii=False)
    dead = []
    for client in list(CONNECTED_CLIENTS):
        try:
            await client.send(raw)
        except Exception:
            dead.append(client)
    for client in dead:
        CONNECTED_CLIENTS.discard(client)


def broadcast_from_thread(payload: dict) -> None:
    if MAIN_LOOP is not None and MAIN_LOOP.is_running():
        asyncio.run_coroutine_threadsafe(broadcast_json(payload), MAIN_LOOP)


def window_watcher_loop() -> None:
    global LAST_WINDOW_CONTEXT
    last_sig = ("", "")
    while True:
        time.sleep(0.6)
        proc_name, title = get_windows_foreground_info()
        if not proc_name:
            continue
        ctx = classify_window_context(proc_name, title)
        sig = (ctx["app"], ctx["context"])
        if sig != last_sig:
            last_sig = sig
            LAST_WINDOW_CONTEXT = ctx
            if CONNECTED_CLIENTS:
                broadcast_from_thread({"type": "window_context", **ctx})


class NotifyHandler(BaseHTTPRequestHandler):
    def log_message(self, format, *args):
        pass

    def _send_json(self, code: int, obj: dict):
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_GET(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path == "/health":
            self._send_json(200, {"ok": True, "version": SERVER_VERSION, "clients": len(CONNECTED_CLIENTS)})
            return
        if parsed.path == "/notify":
            qs = urllib.parse.parse_qs(parsed.query)
            title = (qs.get("title", ["Agent 完工"])[0]).strip() or "Agent 完工"
            body = (qs.get("body", qs.get("msg", ["任务已结束，请回来验收"]))[0]).strip()
            level = (qs.get("level", ["done"])[0]).strip() or "done"
            print(f"[Notify] {title}: {body}")
            broadcast_from_thread({"type": "agent_alert", "title": title, "body": body, "level": level})
            self._send_json(200, {"ok": True, "delivered_to": len(CONNECTED_CLIENTS)})
            return
        self._send_json(404, {"ok": False, "error": "not_found"})

    def do_POST(self):
        parsed = urllib.parse.urlparse(self.path)
        if parsed.path != "/notify":
            self._send_json(404, {"ok": False, "error": "not_found"})
            return
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length).decode("utf-8", errors="ignore") if length > 0 else ""
        title = "Agent 完工"
        body = "任务已结束，请回来验收"
        level = "done"
        if raw.strip():
            try:
                obj = json.loads(raw)
                title = str(obj.get("title", title)).strip() or title
                body = str(obj.get("body", obj.get("message", obj.get("msg", body)))).strip()
                level = str(obj.get("level", level)).strip() or level
            except json.JSONDecodeError:
                body = raw.strip()[:120]
        print(f"[Notify] {title}: {body}")
        broadcast_from_thread({"type": "agent_alert", "title": title, "body": body, "level": level})
        self._send_json(200, {"ok": True, "delivered_to": len(CONNECTED_CLIENTS)})


def start_notify_http_server() -> None:
    try:
        httpd = ThreadingHTTPServer((HOST, HTTP_NOTIFY_PORT), NotifyHandler)
        threading.Thread(target=httpd.serve_forever, daemon=True).start()
        print(f"Notify  : http://127.0.0.1:{HTTP_NOTIFY_PORT}/notify (POST/GET)")
    except Exception as e:
        print(f"[Notify] Failed to bind HTTP port {HTTP_NOTIFY_PORT}: {e}")


def tap_left_shift_ms_ime() -> None:
    if os.name == "nt":
        VK_LSHIFT = 0xA0
        SCAN_LSHIFT = 0x2A
        KEYEVENTF_KEYUP = 0x0002
        user32 = ctypes.windll.user32
        user32.keybd_event(VK_LSHIFT, SCAN_LSHIFT, 0, 0)
        time.sleep(0.03)
        user32.keybd_event(VK_LSHIFT, SCAN_LSHIFT, KEYEVENTF_KEYUP, 0)
    else:
        pyautogui.press("shiftleft")


def paste_text(text: str, auto_enter: bool = False) -> None:
    previous = ""
    try:
        previous = pyperclip.paste()
    except Exception:
        pass

    pyperclip.copy(text)
    time.sleep(0.03)
    pyautogui.hotkey("ctrl", "v")
    if auto_enter:
        time.sleep(0.05)
        pyautogui.press("enter")

    if previous:
        time.sleep(0.15)
        try:
            pyperclip.copy(previous)
        except Exception:
            pass


def trigger_key_action(action: str, preset: str = "chat_app") -> str:
    if action == "backspace":
        pyautogui.press("backspace")
        return "退格"
    if action == "space":
        pyautogui.press("space")
        return "空格"
    if action == "toggle_cn_en":
        tap_left_shift_ms_ime()
        return "已切换中英文（Shift）"
    if action == "enter":
        pyautogui.press("enter")
        return "已发送 Enter"
    if action == "new_line":
        pyautogui.hotkey("shift", "enter")
        return "已另起一行"
    if action == "accept":
        if preset == "vscode":
            pyautogui.press("tab")
        else:
            pyautogui.hotkey("ctrl", "enter")
        return "已采纳修改"
    if action == "reject":
        pyautogui.press("esc")
        return "已停止回答"
    if action == "focus":
        if preset == "chat_app":
            pyautogui.hotkey("shift", "esc")
        else:
            pyautogui.hotkey("ctrl", "l")
        return "已回到输入框"
    if action == "new_chat":
        if preset == "chat_app":
            pyautogui.hotkey("ctrl", "shift", "o")
        elif preset == "antigravity":
            pyautogui.hotkey("ctrl", "shift", "l")
        else:
            pyautogui.hotkey("ctrl", "n")
        return "已发起新对话"
    if action == "switch_model":
        pyautogui.hotkey("ctrl", "shift", "m")
        return "已切换模型"
    if action == "open_agent":
        pyautogui.hotkey("ctrl", "shift", "x")
        return "已打开 Open Agent"
    if action == "toggle_sidebar":
        pyautogui.hotkey("ctrl", "\\")
        return "已切换边栏"
    if action == "voice_toggle":
        pyautogui.hotkey("ctrl", "shift", "d")
        return "已触发语音开关（Ctrl+Shift+D）"
    if action == "clear_input":
        pyautogui.hotkey("ctrl", "a")
        time.sleep(0.03)
        pyautogui.press("backspace")
        return "已全选清空"
    if action == "term_ctrl_c":
        pyautogui.hotkey("ctrl", "c")
        return "终端：Ctrl+C 强停"
    if action == "term_rerun":
        pyautogui.press("up")
        time.sleep(0.04)
        pyautogui.press("enter")
        return "终端：重跑上条命令"
    if action == "term_git_status":
        paste_text("git status", auto_enter=True)
        return "终端：git status"
    if action == "term_git_diff":
        paste_text("git diff", auto_enter=True)
        return "终端：git diff"
    if action == "term_clear":
        pyautogui.hotkey("ctrl", "l")
        return "终端：清屏"
    if action == "term_tab":
        pyautogui.press("tab")
        return "终端：Tab 补全"
    if action == "win_h_down":
        pyautogui.hotkey("win", "h")
        return "已启动 Windows 语音输入"
    if action == "win_h_up":
        pyautogui.hotkey("win", "h")
        return "已停止 Windows 语音输入"
    if action == "ptt_down":
        pyautogui.keyDown("f13")
        return "F13 按下"
    if action == "ptt_up":
        pyautogui.keyUp("f13")
        return "F13 松开"
    return ""


async def handle_client(ws):
    peer = ws.remote_address
    CONNECTED_CLIENTS.add(ws)
    print(f"[VibePad] Client connected: {peer} (total={len(CONNECTED_CLIENTS)})")
    await ws.send(json.dumps({
        "type": "hello",
        "version": SERVER_VERSION,
        "pc_asr_ready": recognizer is not None,
        "capabilities": ["hotwords", "prompt_macro", "terminal_actions", "image_paste", "window_context", "agent_alert"],
    }))
    if LAST_WINDOW_CONTEXT.get("app"):
        await ws.send(json.dumps({"type": "window_context", **LAST_WINDOW_CONTEXT}, ensure_ascii=False))

    try:
        async for raw in ws:
            try:
                data = json.loads(raw)
            except json.JSONDecodeError:
                continue

            msg_type = data.get("type")
            if msg_type == "ping":
                await ws.send(json.dumps({
                    "type": "pong",
                    "ts": data.get("ts", 0),
                    "pc_asr_ready": recognizer is not None,
                }))
            elif msg_type == "text":
                text = str(data.get("text", "")).strip()
                auto_enter = bool(data.get("auto_enter", False))
                skip_pp = bool(data.get("skip_postprocess", False))
                if text:
                    final_text = text if skip_pp else await asyncio.to_thread(postprocess_transcript, text)
                    print(f"[Text] {final_text} (enter={auto_enter})")
                    await asyncio.to_thread(paste_text, final_text, auto_enter)
                    await ws.send(json.dumps({"type": "ack", "message": "已发送并回车" if auto_enter else "已粘贴上屏"}))
            elif msg_type == "image_paste":
                b64 = str(data.get("data_b64", ""))
                auto_enter = bool(data.get("auto_enter", False))
                if b64:
                    img_bytes = base64.b64decode(b64)
                    ok, msg = await asyncio.to_thread(paste_image_bytes, img_bytes, auto_enter)
                    print(f"[Image] {msg} ({len(img_bytes) // 1024} KB)")
                    await ws.send(json.dumps({"type": "ack", "message": msg}))
            elif msg_type == "audio_pcm":
                b64 = str(data.get("pcm_b64", ""))
                sr = int(data.get("sample_rate", 16000))
                auto_enter = bool(data.get("auto_enter", False))
                if recognizer is None:
                    await ws.send(json.dumps({"type": "ack", "message": "电脑端 SenseVoice 正在加载模型，请稍候"}))
                    continue
                if b64:
                    pcm_bytes = base64.b64decode(b64)
                    t0 = time.time()
                    raw_text = await asyncio.to_thread(transcribe_pcm16, pcm_bytes, sr)
                    final_text = await asyncio.to_thread(postprocess_transcript, raw_text) if raw_text else ""
                    cost_ms = int((time.time() - t0) * 1000)
                    if final_text:
                        print(f"[PC-ASR {cost_ms}ms] {final_text} (enter={auto_enter})")
                        await asyncio.to_thread(paste_text, final_text, auto_enter)
                        await ws.send(json.dumps({"type": "transcript", "text": final_text, "ms": cost_ms}))
                    else:
                        await ws.send(json.dumps({"type": "ack", "message": "未识别到有效语音"}))
            elif msg_type == "key":
                action = str(data.get("action", ""))
                preset = str(data.get("preset", "chat_app"))
                msg = await asyncio.to_thread(trigger_key_action, action, preset)
                if msg:
                    print(f"[Key] {action} ({preset})")
                    await ws.send(json.dumps({"type": "ack", "message": msg}))
            elif msg_type == "scroll":
                delta = int(data.get("delta", 0))
                if delta != 0:
                    await asyncio.to_thread(pyautogui.scroll, delta * 60)
            elif msg_type == "cursor":
                direction = str(data.get("dir", "right"))
                key = "right" if direction == "right" else "left"
                await asyncio.to_thread(pyautogui.press, key)
    except websockets.ConnectionClosed:
        pass
    finally:
        CONNECTED_CLIENTS.discard(ws)
        print(f"[VibePad] Client disconnected: {peer} (total={len(CONNECTED_CLIENTS)})")


# ---------- 单实例保护：同一端口只允许一个 VibePad 服务 ----------
_MUTEX_HANDLE = None


def acquire_single_instance() -> bool:
    """用 Windows 命名互斥量 + 端口探测，防止开多个 VibePad 服务。"""
    global _MUTEX_HANDLE
    if os.name == "nt":
        import ctypes
        kernel32 = ctypes.windll.kernel32
        name = f"VibePadServerMutex{WS_PORT}"
        _MUTEX_HANDLE = kernel32.CreateMutexW(None, False, name)
        if _MUTEX_HANDLE and kernel32.GetLastError() == 183:  # ERROR_ALREADY_EXISTS
            print(f"[VibePad] 已有 VibePad 服务在运行（互斥量 {name}），本次启动退出")
            return False
    probe = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    probe.settimeout(0.5)
    try:
        probe.connect(("127.0.0.1", WS_PORT))
        probe.close()
        print(f"[VibePad] 端口 {WS_PORT} 已被占用（已有 VibePad 服务在运行），本次启动退出")
        return False
    except OSError:
        return True
    finally:
        try:
            probe.close()
        except Exception:
            pass


async def main():
    global MAIN_LOOP
    MAIN_LOOP = asyncio.get_running_loop()
    lan_ip = get_lan_ip()
    print("=" * 62)
    print(f"VibePad v{SERVER_VERSION} PC Companion Server (Multimodal + Reverse Link)")
    print(f"WebSocket : ws://{lan_ip}:{WS_PORT}/ws")
    print(f"Hotwords  : {HOTWORDS_FILE.name} (live reload, LLM polish OFF by default)")
    start_notify_http_server()
    print("=" * 62)

    threading.Thread(target=init_pc_sensevoice, daemon=True).start()
    if os.name == "nt":
        threading.Thread(target=window_watcher_loop, daemon=True).start()

    async with websockets.serve(handle_client, HOST, WS_PORT, max_size=20 * 1024 * 1024):
        await asyncio.Future()


if __name__ == "__main__":
    if not acquire_single_instance():
        sys.exit(0)
    asyncio.run(main())
