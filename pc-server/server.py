"""
VibePad Windows Companion Server v1.4
- Hot-reloads hotwords.json for coding term correction, filler cleanup & optional LLM polish
- Supports Phone Local SenseVoice text, PC Local SenseVoice PCM audio, Prompt Macros,
  Terminal/Git actions, horizontal cursor scrubbing, vertical scroll, and MS Pinyin Shift toggle
"""

import asyncio
import base64
import ctypes
import json
import os
import re
import sys
import socket
import threading
import time
import urllib.request
from pathlib import Path

import numpy as np
import pyautogui
import pyperclip
import websockets

pyautogui.FAILSAFE = False
pyautogui.PAUSE = 0.01

HOST = "0.0.0.0"
PORT = 8765
SERVER_VERSION = "1.4.0"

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
    # Replace longest keys first to prevent partial overlaps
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
        print("[ASR] sherpa-onnx not installed; PC local ASR disabled (text-paste mode still works).")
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
    print(f"[VibePad] Client connected: {peer}")
    await ws.send(json.dumps({
        "type": "hello",
        "version": SERVER_VERSION,
        "pc_asr_ready": recognizer is not None,
        "capabilities": ["hotwords", "prompt_macro", "terminal_actions"],
    }))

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
        print(f"[VibePad] Client disconnected: {peer}")


async def main():
    lan_ip = get_lan_ip()
    print("=" * 58)
    print(f"VibePad v{SERVER_VERSION} PC Companion Server (SenseVoice + Hotwords)")
    print(f"Address : {lan_ip}:{PORT}")
    print(f"Hotwords: {HOTWORDS_FILE.name} (live reload enabled)")
    print("=" * 58)

    threading.Thread(target=init_pc_sensevoice, daemon=True).start()

    async with websockets.serve(handle_client, HOST, PORT, max_size=20 * 1024 * 1024):
        await asyncio.Future()


_instance_mutex = None


def acquire_single_instance() -> bool:
    """Windows 命名互斥量：同一时间只允许一个 VibePad 服务实例。"""
    global _instance_mutex
    if os.name != "nt":
        return True
    try:
        import ctypes as _ct
        from ctypes import wintypes
        k32 = _ct.WinDLL("kernel32", use_last_error=True)
        k32.CreateMutexW.restype = wintypes.HANDLE
        k32.CreateMutexW.argtypes = [wintypes.LPVOID, wintypes.BOOL, wintypes.LPCWSTR]
        h = k32.CreateMutexW(None, False, f"VibePadServerMutex{PORT}")
        if not h:
            return True
        if _ct.get_last_error() == 183:  # ERROR_ALREADY_EXISTS
            return False
        _instance_mutex = h
        return True
    except Exception:
        return True


def port_available(port: int = PORT) -> bool:
    s = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    try:
        s.bind(("0.0.0.0", port))
        return True
    except OSError:
        return False
    finally:
        s.close()


if __name__ == "__main__":
    if not acquire_single_instance() or not port_available(PORT):
        print(f"[VibePad] 已有 VibePad 服务在运行（端口 {PORT}），本次启动退出。")
        sys.exit(0)
    try:
        asyncio.run(main())
    except OSError as e:
        print(f"[VibePad] 端口 {PORT} 被占用，无法启动：{e}")
        sys.exit(0)
