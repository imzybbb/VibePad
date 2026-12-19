"""
VibePad Windows Companion Server v1.6
- Dual PC ASR Backend: SenseVoice CPU (default, zh-locked, 4 threads) + optional Faster-Whisper Large-v3-Turbo GPU (CUDA 12 / RTX)
- Zero-loss latency speedup: WebSocket binary PCM frames (VP01) + decoupled async clipboard restoration + non-text clipboard guard
- Zero-config Agent alerts: read-only Windows Notification Center monitor (wpndatabase.db) with app whitelist & idle check + HTTP :8766/notify
- LAN UDP auto-discovery (port 8767) + optional WebSocket auth token (default open)
- Multimodal CF_DIB image paste + foreground window awareness + hotwords.json live reload
"""

import asyncio
import base64
import ctypes
import importlib.util
import io
import json
import os
import re
import site
import socket
import sys
import sqlite3
import struct
import threading
import time
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import numpy as np
import pyautogui
import pyperclip
import websockets

pyautogui.FAILSAFE = False
pyautogui.PAUSE = 0.008

HOST = "0.0.0.0"
WS_PORT = 8765
HTTP_NOTIFY_PORT = 8766
UDP_DISCOVERY_PORT = 8767
SERVER_VERSION = "1.6.0"

BASE_DIR = Path(__file__).resolve().parent
CONFIG_FILE = BASE_DIR / "server_config.json"
HOTWORDS_FILE = BASE_DIR / "hotwords.json"
MODEL_DIR = BASE_DIR / "models" / "sensevoice-int8"
MODEL_FILE = MODEL_DIR / "model.int8.onnx"
TOKENS_FILE = MODEL_DIR / "tokens.txt"

MIRROR_URLS = [
    "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
    "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
]

DEFAULT_SERVER_CONFIG = {
    "asr_engine": "sensevoice",
    "sensevoice": {"language": "zh", "num_threads": 4},
    "whisper_gpu": {
        "model": "deepdml/faster-whisper-large-v3-turbo-ct2",
        "fallback_model": "large-v3-turbo",
        "device": "cuda",
        "compute_type": "float16",
        "language": "zh",
        "beam_size": 2,
        "vad_filter": False,
        "hf_mirror": "https://hf-mirror.com",
        "initial_prompt": "以下是中文和英文混合的编程开发语音，包含常见术语：流式、解耦、轮询、剪贴板、独显、热词、WebSocket、API、GitHub、Cursor、VS Code、Antigravity、Python、Kotlin、Compose、SenseVoice、Whisper。",
    },
    "security": {"auth_token": ""},
    "notification_monitor": {
        "enabled": True,
        "idle_threshold_sec": 15,
        "app_whitelist": [
            "antigravity", "code", "vscode", "cursor", "windowsterminal",
            "powershell", "pwsh", "chrome", "msedge", "firefox",
            "claude", "chatgpt", "gemini", "windsurf", "trae",
        ],
    },
}

asr_lock = threading.RLock()  # RLock：is_active_asr_ready()/build_asr_status_payload() 会重入
sensevoice_recognizer = None
whisper_model = None
active_asr_engine = "sensevoice"
asr_status_text = "初始化中"
whisper_pkg_installed = False

_hotwords_cache = {"mtime": -1.0, "data": {}}
_config_cache = {"mtime": -1.0, "data": DEFAULT_SERVER_CONFIG}
_dll_handles = []

_clipboard_lock = threading.Lock()
_clipboard_gen = 0
_clipboard_restore_timer = None

CONNECTED_CLIENTS = set()
MAIN_LOOP = None
LAST_WINDOW_CONTEXT = {
    "app": "",
    "title": "",
    "context": "",
    "suggested_preset": None,
    "suggested_page": None,
}


def register_windows_nvidia_dlls() -> None:
    """Expose pip-installed nvidia-cublas-cu12 and nvidia-cudnn-cu12 DLLs on Windows."""
    if os.name != "nt":
        return
    roots = []
    try:
        roots.extend(site.getsitepackages())
    except Exception:
        pass
    try:
        user_site = site.getusersitepackages()
        if user_site:
            roots.append(user_site)
    except Exception:
        pass

    added = []
    for root in roots:
        nvidia_dir = Path(root) / "nvidia"
        if not nvidia_dir.is_dir():
            continue
        for pkg in nvidia_dir.iterdir():
            for sub in ("bin", "lib"):
                candidate = pkg / sub
                if candidate.is_dir():
                    c_str = str(candidate)
                    if c_str not in added:
                        added.append(c_str)
                        try:
                            if hasattr(os, "add_dll_directory"):
                                _dll_handles.append(os.add_dll_directory(c_str))
                        except Exception:
                            pass
    if added:
        current_path = os.environ.get("PATH", "")
        os.environ["PATH"] = os.pathsep.join(added) + os.pathsep + current_path


def get_lan_ip() -> str:
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as s:
            s.connect(("8.8.8.8", 80))
            return s.getsockname()[0]
    except Exception:
        return "127.0.0.1"


def deep_merge(default_obj: dict, user_obj: dict) -> dict:
    merged = dict(default_obj)
    for k, v in user_obj.items():
        if isinstance(v, dict) and isinstance(merged.get(k), dict):
            merged[k] = deep_merge(merged[k], v)
        else:
            merged[k] = v
    return merged


def load_server_config() -> dict:
    if not CONFIG_FILE.exists():
        try:
            with open(CONFIG_FILE, "w", encoding="utf-8") as f:
                json.dump(DEFAULT_SERVER_CONFIG, f, ensure_ascii=False, indent=2)
        except Exception:
            pass
        return DEFAULT_SERVER_CONFIG
    try:
        mtime = CONFIG_FILE.stat().st_mtime
        if mtime != _config_cache["mtime"]:
            with open(CONFIG_FILE, "r", encoding="utf-8") as f:
                raw = json.load(f)
            _config_cache["data"] = deep_merge(DEFAULT_SERVER_CONFIG, raw)
            _config_cache["mtime"] = mtime
        return _config_cache["data"]
    except Exception as e:
        print(f"[Config] Failed to read server_config.json: {e}")
        return _config_cache["data"]


def save_asr_engine_preference(engine_id: str) -> None:
    cfg = load_server_config()
    cfg["asr_engine"] = engine_id
    try:
        with open(CONFIG_FILE, "w", encoding="utf-8") as f:
            json.dump(cfg, f, ensure_ascii=False, indent=2)
        _config_cache["mtime"] = CONFIG_FILE.stat().st_mtime
        _config_cache["data"] = cfg
    except Exception as e:
        print(f"[Config] Failed to save server_config.json: {e}")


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

    for rule in cfg.get("regex_replacements", []):
        if isinstance(rule, list) and len(rule) == 2:
            try:
                out = re.sub(str(rule[0]), str(rule[1]), out)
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


def is_active_asr_ready() -> bool:
    with asr_lock:
        if active_asr_engine == "whisper_gpu":
            return whisper_model is not None
        return sensevoice_recognizer is not None


def build_asr_status_payload(message: str = "") -> dict:
    with asr_lock:
        engine = active_asr_engine
        ready = (whisper_model is not None) if engine == "whisper_gpu" else (sensevoice_recognizer is not None)
        status = asr_status_text
        avail = whisper_pkg_installed
    payload = {
        "type": "asr_status",
        "pc_asr_ready": ready,
        "pc_asr_engine": engine,
        "whisper_available": avail,
        "pc_asr_status": status,
    }
    if message:
        payload["message"] = message
    return payload


def init_sensevoice_engine() -> bool:
    global sensevoice_recognizer, asr_status_text
    cfg = load_server_config().get("sensevoice", {})
    lang = str(cfg.get("language", "zh"))
    threads = int(cfg.get("num_threads", 4))
    threads = max(2, min(4, threads))

    try:
        import sherpa_onnx
    except ImportError:
        with asr_lock:
            asr_status_text = "未安装 sherpa-onnx"
        print("[ASR] sherpa-onnx not installed; SenseVoice disabled.")
        return False

    try:
        with asr_lock:
            asr_status_text = "正在加载 SenseVoice"
        if not TOKENS_FILE.exists() or TOKENS_FILE.stat().st_size < 10_000:
            download_file_with_fallback("tokens.txt", TOKENS_FILE)
        if not MODEL_FILE.exists() or MODEL_FILE.stat().st_size < 100_000_000:
            download_file_with_fallback("model.int8.onnx", MODEL_FILE)

        rec = sherpa_onnx.OfflineRecognizer.from_sense_voice(
            model=str(MODEL_FILE),
            tokens=str(TOKENS_FILE),
            language=lang,
            use_itn=True,
            num_threads=threads,
        )
        with asr_lock:
            sensevoice_recognizer = rec
            if active_asr_engine == "sensevoice":
                asr_status_text = f"SenseVoice 就绪 ({threads}T)"
        print(f"[ASR] SenseVoice CPU ready (lang={lang}, {threads} threads).")
        return True
    except Exception as e:
        with asr_lock:
            if active_asr_engine == "sensevoice":
                asr_status_text = f"SenseVoice 失败"
        print(f"[ASR] Failed to initialize SenseVoice: {e}")
        return False


def init_whisper_gpu_engine() -> bool:
    global whisper_model, asr_status_text
    cfg = load_server_config().get("whisper_gpu", {})
    model_name = str(cfg.get("model", "deepdml/faster-whisper-large-v3-turbo-ct2"))
    fallback_model = str(cfg.get("fallback_model", "large-v3-turbo"))
    device = str(cfg.get("device", "cuda"))
    compute_type = str(cfg.get("compute_type", "float16"))
    hf_mirror = str(cfg.get("hf_mirror", "https://hf-mirror.com")).strip()
    if hf_mirror:
        os.environ.setdefault("HF_ENDPOINT", hf_mirror)

    register_windows_nvidia_dlls()

    try:
        from faster_whisper import WhisperModel
    except ImportError:
        with asr_lock:
            asr_status_text = "需运行 install-whisper-gpu.bat"
        print("[ASR] faster-whisper not installed. Run pc-server/install-whisper-gpu.bat first.")
        return False

    with asr_lock:
        asr_status_text = "正在加载 Whisper GPU"
    broadcast_from_thread(build_asr_status_payload("正在加载 Whisper v3-Turbo GPU 模型（首次会自动下载）"))

    candidates = [model_name]
    if fallback_model and fallback_model != model_name:
        candidates.append(fallback_model)

    last_err = None
    for cand in candidates:
        try:
            print(f"[ASR] Loading Faster-Whisper '{cand}' on {device} ({compute_type}) ...")
            model = WhisperModel(cand, device=device, compute_type=compute_type)
            with asr_lock:
                whisper_model = model
                asr_status_text = f"Whisper GPU 就绪 ({compute_type})"
            print(f"[ASR] Faster-Whisper GPU ready: {cand}")
            return True
        except Exception as e:
            last_err = e
            print(f"[ASR] Failed loading Whisper '{cand}': {e}")

    with asr_lock:
        asr_status_text = "Whisper GPU 加载失败"
    print(f"[ASR] Whisper GPU unavailable ({last_err}).")
    return False


def switch_pc_asr_engine(target: str) -> None:
    global active_asr_engine, asr_status_text
    target = "whisper_gpu" if target == "whisper_gpu" else "sensevoice"

    if target == "whisper_gpu":
        with asr_lock:
            already_loaded = whisper_model is not None
            active_asr_engine = "whisper_gpu"
            if already_loaded:
                asr_status_text = "Whisper GPU 就绪"
        if already_loaded:
            save_asr_engine_preference("whisper_gpu")
            broadcast_from_thread(build_asr_status_payload("已切换至 Whisper v3-Turbo GPU"))
            return
        ok = init_whisper_gpu_engine()
        if ok:
            save_asr_engine_preference("whisper_gpu")
            broadcast_from_thread(build_asr_status_payload("Whisper v3-Turbo GPU 已就绪"))
        else:
            with asr_lock:
                active_asr_engine = "sensevoice"
                asr_status_text = "已回退 SenseVoice" if sensevoice_recognizer is not None else "Whisper 未就绪"
            if sensevoice_recognizer is None:
                init_sensevoice_engine()
            broadcast_from_thread(build_asr_status_payload("Whisper GPU 不可用，请先运行 install-whisper-gpu.bat（已回退 SenseVoice）"))
    else:
        with asr_lock:
            already_loaded = sensevoice_recognizer is not None
            active_asr_engine = "sensevoice"
            if already_loaded:
                asr_status_text = "SenseVoice 就绪"
        if not already_loaded:
            init_sensevoice_engine()
        save_asr_engine_preference("sensevoice")
        broadcast_from_thread(build_asr_status_payload("已切换至 SenseVoice CPU"))


def init_startup_asr() -> None:
    global active_asr_engine, whisper_pkg_installed
    register_windows_nvidia_dlls()
    whisper_pkg_installed = importlib.util.find_spec("faster_whisper") is not None
    preferred = str(load_server_config().get("asr_engine", "sensevoice")).strip()
    if preferred == "whisper_gpu" and whisper_pkg_installed:
        active_asr_engine = "whisper_gpu"
        if not init_whisper_gpu_engine():
            active_asr_engine = "sensevoice"
            init_sensevoice_engine()
    else:
        active_asr_engine = "sensevoice"
        init_sensevoice_engine()
    broadcast_from_thread(build_asr_status_payload())


def transcribe_pcm16(pcm_bytes: bytes, sample_rate: int = 16000) -> str:
    samples = np.frombuffer(pcm_bytes, dtype=np.int16).astype(np.float32) / 32768.0
    if samples.size < sample_rate // 5:
        return ""

    with asr_lock:
        engine = active_asr_engine
        w_model = whisper_model
        s_rec = sensevoice_recognizer

    if engine == "whisper_gpu" and w_model is not None:
        w_cfg = load_server_config().get("whisper_gpu", {})
        lang = str(w_cfg.get("language", "zh")).strip() or None
        beam_size = int(w_cfg.get("beam_size", 2))
        vad_filter = bool(w_cfg.get("vad_filter", False))
        initial_prompt = str(w_cfg.get("initial_prompt", "")).strip() or None
        segments, _ = w_model.transcribe(
            samples,
            language=lang,
            beam_size=beam_size,
            vad_filter=vad_filter,
            condition_on_previous_text=False,
            initial_prompt=initial_prompt,
        )
        return "".join(seg.text for seg in segments).strip()

    if s_rec is not None:
        stream = s_rec.create_stream()
        stream.accept_waveform(sample_rate, samples)
        s_rec.decode_stream(stream)
        return stream.result.text.strip()

    return ""


def parse_binary_audio_packet(payload: bytes):
    """Parse VP01 binary audio frame: magic(4) + flags(1) + rsv(1) + sr_khz(uint16 LE) + pcm16le."""
    if len(payload) <= 8 or payload[:4] != b"VP01":
        return None
    flags = payload[4]
    sr_khz = struct.unpack_from("<H", payload, 6)[0]
    sample_rate = max(8000, min(48000, sr_khz * 1000)) if sr_khz else 16000
    auto_enter = bool(flags & 0x01)
    return payload[8:], sample_rate, auto_enter


def clipboard_has_unicode_text() -> bool:
    if os.name != "nt":
        return True
    try:
        CF_UNICODETEXT = 13
        return bool(ctypes.windll.user32.IsClipboardFormatAvailable(CF_UNICODETEXT))
    except Exception:
        return True


def _restore_clipboard_if_current(gen: int, previous: str) -> None:
    with _clipboard_lock:
        if gen != _clipboard_gen:
            return
    try:
        pyperclip.copy(previous)
    except Exception:
        pass


def paste_text_fast(text: str, auto_enter: bool = False) -> None:
    """Instant Ctrl+V paste with decoupled async clipboard restoration (zero blocking on client)."""
    global _clipboard_gen, _clipboard_restore_timer

    previous = ""
    if clipboard_has_unicode_text():
        try:
            previous = pyperclip.paste()
        except Exception:
            previous = ""

    with _clipboard_lock:
        _clipboard_gen += 1
        my_gen = _clipboard_gen
        if _clipboard_restore_timer is not None:
            _clipboard_restore_timer.cancel()
            _clipboard_restore_timer = None

    pyperclip.copy(text)
    time.sleep(0.025)
    pyautogui.hotkey("ctrl", "v")
    if auto_enter:
        time.sleep(0.04)
        pyautogui.press("enter")

    if previous:
        timer = threading.Timer(0.18, _restore_clipboard_if_current, args=(my_gen, previous))
        timer.daemon = True
        with _clipboard_lock:
            if my_gen == _clipboard_gen:
                _clipboard_restore_timer = timer
                timer.start()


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
        dib_bytes = bmp_io.getvalue()[14:]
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


def get_windows_idle_seconds() -> float:
    if os.name != "nt":
        return 999.0
    try:
        class LASTINPUTINFO(ctypes.Structure):
            _fields_ = [("cbSize", ctypes.c_uint), ("dwTime", ctypes.c_uint)]

        lii = LASTINPUTINFO()
        lii.cbSize = ctypes.sizeof(LASTINPUTINFO)
        if not ctypes.windll.user32.GetLastInputInfo(ctypes.byref(lii)):
            return 0.0
        tick_now = ctypes.windll.kernel32.GetTickCount()
        elapsed_ms = (tick_now - lii.dwTime) & 0xFFFFFFFF
        return elapsed_ms / 1000.0
    except Exception:
        return 0.0


def parse_toast_payload_xml(raw_payload) -> tuple[str, str]:
    if not raw_payload:
        return "", ""
    try:
        xml_str = raw_payload.decode("utf-8", errors="ignore") if isinstance(raw_payload, (bytes, bytearray)) else str(raw_payload)
        root = ET.fromstring(xml_str)
        texts = ["".join(el.itertext()).strip() for el in root.iter() if el.tag.endswith("text")]
        texts = [t for t in texts if t]
        if not texts:
            return "", ""
        title = texts[0][:60]
        body = " ".join(texts[1:])[:140] if len(texts) > 1 else ""
        return title, body
    except Exception:
        return "", ""


def windows_notification_monitor_loop() -> None:
    if os.name != "nt":
        return
    local_app = os.environ.get("LOCALAPPDATA", "")
    if not local_app:
        return
    db_path = Path(local_app) / "Microsoft" / "Windows" / "Notifications" / "wpndatabase.db"
    wal_path = Path(str(db_path) + "-wal")
    if not db_path.exists():
        print("[NotifMon] wpndatabase.db not found; Windows notification auto-forward inactive.")
        return

    def open_ro():
        uri = f"file:{urllib.request.pathname2url(str(db_path))}?mode=ro&immutable=0"
        return sqlite3.connect(uri, uri=True, timeout=1.0)

    last_seen_id = 0
    try:
        with open_ro() as conn:
            row = conn.execute("SELECT COALESCE(MAX(Id), 0) FROM Notification").fetchone()
            last_seen_id = int(row[0]) if row else 0
        print(f"[NotifMon] Watching Windows Notification Center (baseline Id={last_seen_id}).")
    except Exception as e:
        print(f"[NotifMon] Initial read failed: {e}")
        return

    last_mtime = 0.0
    while True:
        time.sleep(1.0)
        cfg = load_server_config().get("notification_monitor", {})
        if not cfg.get("enabled", True) or not CONNECTED_CLIENTS:
            continue
        try:
            m1 = db_path.stat().st_mtime if db_path.exists() else 0.0
            m2 = wal_path.stat().st_mtime if wal_path.exists() else 0.0
            cur_mtime = max(m1, m2)
            if cur_mtime <= last_mtime:
                continue
            last_mtime = cur_mtime

            with open_ro() as conn:
                rows = conn.execute(
                    """
                    SELECT n.Id, COALESCE(h.PrimaryId, ''), n.Payload
                    FROM Notification n
                    LEFT JOIN NotificationHandler h ON n.HandlerId = h.RecordId
                    WHERE n.Id > ?
                    ORDER BY n.Id ASC
                    LIMIT 10
                    """,
                    (last_seen_id,),
                ).fetchall()

            if not rows:
                continue

            idle_sec = get_windows_idle_seconds()
            idle_threshold = float(cfg.get("idle_threshold_sec", 15))
            whitelist = [str(x).lower() for x in cfg.get("app_whitelist", []) if str(x).strip()]

            for notif_id, primary_id, payload in rows:
                last_seen_id = max(last_seen_id, int(notif_id))
                app_id_low = str(primary_id).lower()
                if whitelist and not any(w in app_id_low for w in whitelist):
                    continue
                if idle_threshold > 0 and idle_sec < idle_threshold:
                    continue
                title, body = parse_toast_payload_xml(payload)
                if not title and not body:
                    continue
                print(f"[NotifMon] Forward ({primary_id}, idle={idle_sec:.1f}s): {title} - {body}")
                broadcast_from_thread({
                    "type": "agent_alert",
                    "title": title or "电脑通知",
                    "body": body or primary_id,
                    "level": "done",
                })
        except sqlite3.OperationalError:
            # Windows briefly locks db while writing; safely retry next second
            pass
        except Exception as e:
            print(f"[NotifMon] Error: {e}")


def udp_discovery_loop() -> None:
    sock = None
    try:
        sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        sock.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        sock.bind((HOST, UDP_DISCOVERY_PORT))
        hostname = socket.gethostname()
        print(f"Discover: UDP :{UDP_DISCOVERY_PORT} (auto-discovery active)")
        while True:
            data, addr = sock.recvfrom(1024)
            try:
                msg = json.loads(data.decode("utf-8", errors="ignore"))
                if msg.get("type") != "vibepad_discover":
                    continue
                cfg = load_server_config()
                auth_req = bool(str(cfg.get("security", {}).get("auth_token", "")).strip())
                with asr_lock:
                    eng = active_asr_engine
                reply = json.dumps({
                    "type": "vibepad_host",
                    "name": hostname,
                    "ip": get_lan_ip(),
                    "port": WS_PORT,
                    "version": SERVER_VERSION,
                    "auth_required": auth_req,
                    "asr_engine": "Whisper GPU" if eng == "whisper_gpu" else "SenseVoice",
                }, ensure_ascii=False).encode("utf-8")
                sock.sendto(reply, addr)
            except Exception:
                pass
    except Exception as e:
        print(f"[Discovery] UDP listener unavailable on :{UDP_DISCOVERY_PORT}: {e}")
    finally:
        if sock:
            sock.close()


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
                ctypes.c_void_p, ctypes.c_uint, ctypes.c_wchar_p, ctypes.POINTER(ctypes.c_ulong),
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
        return {"app": "Terminal", "title": title[:60], "context": "terminal", "suggested_preset": None, "suggested_page": "terminal"}
    if "antigravity" in p or "antigravity" in t:
        return {"app": "Antigravity", "title": title[:60], "context": "ide_antigravity", "suggested_preset": "antigravity", "suggested_page": "custom"}
    if "cursor" in p or " - cursor" in t:
        return {"app": "Cursor", "title": title[:60], "context": "ide_cursor", "suggested_preset": "cursor", "suggested_page": "custom"}
    if p == "code.exe" or "visual studio code" in t:
        return {"app": "VS Code", "title": title[:60], "context": "ide_vscode", "suggested_preset": "vscode", "suggested_page": "custom"}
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
        return {"app": friendly, "title": title[:60], "context": "chat_app", "suggested_preset": "chat_app", "suggested_page": "custom"}

    clean_app = os.path.splitext(proc_name)[0] if proc_name else ""
    return {"app": clean_app[:18], "title": title[:60], "context": "other", "suggested_preset": None, "suggested_page": None}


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
            self._send_json(200, {
                "ok": True,
                "version": SERVER_VERSION,
                "clients": len(CONNECTED_CLIENTS),
                "asr_engine": active_asr_engine,
                "asr_ready": is_active_asr_ready(),
            })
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
        paste_text_fast("git status", auto_enter=True)
        return "终端：git status"
    if action == "term_git_diff":
        paste_text_fast("git diff", auto_enter=True)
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


async def process_pcm_audio(ws, pcm_bytes: bytes, sr: int, auto_enter: bool) -> None:
    if not is_active_asr_ready():
        await ws.send(json.dumps({"type": "ack", "message": f"电脑端 {active_asr_engine} 正在加载模型，请稍候"}))
        return
    t0 = time.time()
    raw_text = await asyncio.to_thread(transcribe_pcm16, pcm_bytes, sr)
    final_text = await asyncio.to_thread(postprocess_transcript, raw_text) if raw_text else ""
    cost_ms = int((time.time() - t0) * 1000)
    if final_text:
        print(f"[PC-ASR:{active_asr_engine} {cost_ms}ms] {final_text} (enter={auto_enter})")
        await asyncio.to_thread(paste_text_fast, final_text, auto_enter)
        await ws.send(json.dumps({"type": "transcript", "text": final_text, "ms": cost_ms}))
    else:
        await ws.send(json.dumps({"type": "ack", "message": "未识别到有效语音"}))


def extract_query_token(ws) -> str:
    raw_path = getattr(getattr(ws, "request", None), "path", None) or getattr(ws, "path", "/ws")
    qs = urllib.parse.parse_qs(urllib.parse.urlparse(raw_path).query)
    return (qs.get("token", [""])[0]).strip()


async def handle_client(ws):
    peer = ws.remote_address
    expected_token = str(load_server_config().get("security", {}).get("auth_token", "")).strip()
    if expected_token:
        got_token = extract_query_token(ws)
        if got_token != expected_token:
            print(f"[Auth] Rejected unauthorized client {peer}")
            await ws.close(code=4001, reason="invalid_token")
            return

    CONNECTED_CLIENTS.add(ws)
    print(f"[VibePad] Client connected: {peer} (total={len(CONNECTED_CLIENTS)})")
    with asr_lock:
        eng = active_asr_engine
        ready = is_active_asr_ready()
        status = asr_status_text
        w_avail = whisper_pkg_installed

    await ws.send(json.dumps({
        "type": "hello",
        "version": SERVER_VERSION,
        "pc_asr_ready": ready,
        "pc_asr_engine": eng,
        "whisper_available": w_avail,
        "pc_asr_status": status,
        "capabilities": [
            "hotwords", "prompt_macro", "terminal_actions",
            "image_paste", "window_context", "agent_alert",
            "binary_audio", "dual_asr_engine", "udp_discovery",
        ],
    }, ensure_ascii=False))

    if LAST_WINDOW_CONTEXT.get("app"):
        await ws.send(json.dumps({"type": "window_context", **LAST_WINDOW_CONTEXT}, ensure_ascii=False))

    try:
        async for raw in ws:
            if isinstance(raw, (bytes, bytearray)):
                parsed = parse_binary_audio_packet(bytes(raw))
                if parsed is not None:
                    pcm_bytes, sr, auto_enter = parsed
                    await process_pcm_audio(ws, pcm_bytes, sr, auto_enter)
                continue

            try:
                data = json.loads(raw)
            except json.JSONDecodeError:
                continue

            msg_type = data.get("type")
            if msg_type == "ping":
                with asr_lock:
                    eng = active_asr_engine
                    status = asr_status_text
                    w_avail = whisper_pkg_installed
                await ws.send(json.dumps({
                    "type": "pong",
                    "ts": data.get("ts", 0),
                    "pc_asr_ready": is_active_asr_ready(),
                    "pc_asr_engine": eng,
                    "whisper_available": w_avail,
                    "pc_asr_status": status,
                }, ensure_ascii=False))
            elif msg_type == "set_pc_engine":
                target = str(data.get("engine", "sensevoice"))
                threading.Thread(target=switch_pc_asr_engine, args=(target,), daemon=True).start()
            elif msg_type == "text":
                text = str(data.get("text", "")).strip()
                auto_enter = bool(data.get("auto_enter", False))
                skip_pp = bool(data.get("skip_postprocess", False))
                if text:
                    final_text = text if skip_pp else await asyncio.to_thread(postprocess_transcript, text)
                    print(f"[Text] {final_text} (enter={auto_enter})")
                    await asyncio.to_thread(paste_text_fast, final_text, auto_enter)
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
                if b64:
                    await process_pcm_audio(ws, base64.b64decode(b64), sr, auto_enter)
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
    cfg = load_server_config()
    auth_enabled = bool(str(cfg.get("security", {}).get("auth_token", "")).strip())
    print("=" * 64)
    print(f"VibePad v{SERVER_VERSION} PC Companion Server (Dual-ASR + Auto-Notify)")
    print(f"WebSocket : ws://{lan_ip}:{WS_PORT}/ws (auth={'ON' if auth_enabled else 'OFF'})")
    print(f"Config    : {CONFIG_FILE.name} | Hotwords: {HOTWORDS_FILE.name}")
    start_notify_http_server()
    threading.Thread(target=udp_discovery_loop, daemon=True).start()
    print("=" * 64)

    threading.Thread(target=init_startup_asr, daemon=True).start()
    if os.name == "nt":
        threading.Thread(target=window_watcher_loop, daemon=True).start()
        threading.Thread(target=windows_notification_monitor_loop, daemon=True).start()

    async with websockets.serve(handle_client, HOST, WS_PORT, max_size=20 * 1024 * 1024):
        await asyncio.Future()


if __name__ == "__main__":
    if not acquire_single_instance():
        sys.exit(0)
    asyncio.run(main())
