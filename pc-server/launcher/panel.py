#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""VibePad 语音服务面板 — 一键启停电脑端语音服务 / 下载 SenseVoice 引擎"""
from __future__ import annotations

import ctypes
import json
import os
import shutil
import socket
import subprocess
import sys
import urllib.request
from ctypes import wintypes
from pathlib import Path

from PyQt6.QtCore import QEvent, QRectF, Qt, QThread, QTimer, pyqtSignal
from PyQt6.QtGui import QAction, QColor, QFont, QIcon, QPainter
from PyQt6.QtWidgets import (
    QApplication, QComboBox, QFrame, QHBoxLayout, QLabel, QMenu, QPlainTextEdit, QProgressBar,
    QPushButton, QSystemTrayIcon, QVBoxLayout, QWidget,
)

# 冻结成 exe 时 __file__ 在 _MEIPASS 里，应以 exe 所在目录为准
if getattr(sys, "frozen", False):
    BASE = Path(sys.executable).resolve().parent
else:
    BASE = Path(__file__).resolve().parent
# 依次找 server.py 所在目录（兼容本地目录 / 仓库 pc-server/launcher / exe 同级 pc-server）
SERVER_DIR = BASE / "server"
for _cand in (BASE / "server", BASE / "pc-server", BASE, BASE.parent):
    if (_cand / "server.py").exists():
        SERVER_DIR = _cand
        break
VENV_PY = SERVER_DIR / ".venv" / "Scripts" / "python.exe"
SERVER_PY = SERVER_DIR / "server.py"
MODEL_DIR = SERVER_DIR / "models" / "sensevoice-int8"
MODEL_FILE = MODEL_DIR / "model.int8.onnx"
TOKENS_FILE = MODEL_DIR / "tokens.txt"
LOG_FILE = SERVER_DIR / "server.log"
PID_FILE = SERVER_DIR / "server.pid"
_MEIPASS = Path(getattr(sys, "_MEIPASS", "")) if getattr(sys, "frozen", False) else None
if _MEIPASS is not None and (_MEIPASS / "assets" / "icon.ico").exists():
    ICON_FILE = _MEIPASS / "assets" / "icon.ico"
else:
    ICON_FILE = BASE / "assets" / "icon.ico"
PORT = 8765

MODEL_MB = 228.4
MIRRORS = [
    "https://hf-mirror.com/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
    "https://huggingface.co/csukuangfj/sherpa-onnx-sense-voice-zh-en-ja-ko-yue-2024-07-17/resolve/main",
]
FILES = [
    ("tokens.txt", TOKENS_FILE, 10_000),
    ("model.int8.onnx", MODEL_FILE, 100_000_000),
]

CONFIG_FILE = SERVER_DIR / "server_config.json"
GPU_REQS = SERVER_DIR / "requirements-gpu.txt"
HF_CACHE = Path.home() / ".cache" / "huggingface" / "hub"
WHISPER_DEFAULT_REPO = "deepdml/faster-whisper-large-v3-turbo-ct2"

# ── 中性炭黑阶 + 单主色（90 / 8 / 2）──────────────────────────────
BG = "#0E0E0F"
SURFACE = "#17171A"
ELEV = "#222226"
LOG_BG = "#111113"
TXT = "#FAFAFA"
TXT2 = "#A1A1AA"
TXT3 = "#71717A"
ACCENT = "#5B7CFA"
ACCENT_HOVER = "#6E8CFF"
OK = "#34D399"
WARN = "#E5B567"

QSS = f"""
QWidget#root {{ background: {BG}; }}
QFrame#card {{ background: {SURFACE}; border-radius: 16px; }}
QPushButton#primary {{
    background: {ACCENT}; color: #FFFFFF; border: none; border-radius: 10px;
    padding: 0 16px; font-size: 14px; font-weight: 600;
}}
QPushButton#primary:hover {{ background: {ACCENT_HOVER}; }}
QPushButton#primary:disabled {{ background: {ELEV}; color: #5F5F66; }}
QPushButton#ghost {{
    background: {ELEV}; color: {TXT}; border: none; border-radius: 10px;
    padding: 0 16px; font-size: 14px; font-weight: 500;
}}
QPushButton#ghost:hover {{ background: #2B2B31; }}
QPushButton#ghost:disabled {{ background: #1B1B1E; color: #5F5F66; }}
QPushButton#mini {{
    background: {ELEV}; color: {TXT2}; border: none; border-radius: 8px;
    padding: 0 12px; font-size: 12px;
}}
QPushButton#mini:hover {{ background: {ELEV}; color: {TXT}; }}
QProgressBar {{ background: #2A2A30; border: none; border-radius: 3px; min-height: 6px; max-height: 6px; }}
QProgressBar::chunk {{ background: {ACCENT}; border-radius: 3px; }}
QMenu {{
    background: {SURFACE}; color: {TXT}; border: 1px solid #2A2A30;
    border-radius: 10px; padding: 6px;
}}
QMenu::item {{ padding: 7px 18px 7px 12px; border-radius: 6px; }}
QMenu::item:selected {{ background: {ELEV}; }}
QMenu::separator {{ height: 1px; background: #2A2A30; margin: 4px 8px; }}
QPlainTextEdit {{
    background: {LOG_BG}; border: none; border-radius: 12px; padding: 10px;
    color: {TXT2}; font-size: 12px;
}}
"""


def sf(size: int, weight: QFont.Weight = QFont.Weight.Normal) -> QFont:
    f = QFont()
    f.setFamilies(["Inter", "MiSans", "Noto Sans SC", "Microsoft YaHei UI"])
    f.setPixelSize(size)
    f.setWeight(weight)
    return f


def mf(size: int, weight: QFont.Weight = QFont.Weight.Normal) -> QFont:
    f = QFont()
    f.setFamilies(["Cascadia Mono", "Consolas", "Cascadia Code"])
    f.setPixelSize(size)
    f.setWeight(weight)
    try:
        f.setFeature(QFont.Tag("tnum"), 1)
    except Exception:
        pass
    return f


def lbl(text: str, font: QFont, color: str = TXT) -> QLabel:
    w = QLabel(text)
    w.setFont(font)
    w.setStyleSheet(f"color: {color}; background: transparent;")
    return w


def port_open(port: int = PORT) -> bool:
    try:
        with socket.create_connection(("127.0.0.1", port), timeout=0.4):
            return True
    except OSError:
        return False


def all_ips() -> list[str]:
    try:
        ips = sorted(set(r[4][0] for r in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET)))
    except OSError:
        ips = []
    p = primary_ip()
    if p in ips:
        ips.remove(p)
    ips.insert(0, p)
    return ips


def primary_ip() -> str:
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except OSError:
        return "127.0.0.1"


def model_ready() -> bool:
    try:
        return MODEL_FILE.exists() and MODEL_FILE.stat().st_size >= 100_000_000 and \
            TOKENS_FILE.exists() and TOKENS_FILE.stat().st_size >= 10_000
    except OSError:
        return False


def read_server_cfg() -> dict:
    try:
        return json.loads(CONFIG_FILE.read_text(encoding="utf-8"))
    except Exception:
        return {}


def write_asr_engine(engine: str) -> bool:
    try:
        cfg = read_server_cfg()
        cfg["asr_engine"] = engine
        CONFIG_FILE.write_text(json.dumps(cfg, ensure_ascii=False, indent=2), encoding="utf-8")
        return True
    except Exception:
        return False


def whisper_repo_id() -> str:
    return str((read_server_cfg().get("whisper_gpu") or {}).get("model") or WHISPER_DEFAULT_REPO)


def whisper_deps_ready() -> bool:
    return (SERVER_DIR / ".venv" / "Lib" / "site-packages" / "faster_whisper").exists()


def whisper_model_ready() -> bool:
    try:
        d = HF_CACHE / ("models--" + whisper_repo_id().replace("/", "--"))
        if not d.exists():
            return False
        return any(f.stat().st_size > 100_000_000 for f in d.rglob("*.bin"))
    except OSError:
        return False


def terminate_pid(pid: int) -> bool:
    """只终止本面板 venv 的 python 进程（按 exe 路径核对）"""
    k = ctypes.WinDLL("kernel32", use_last_error=True)
    k.OpenProcess.restype = wintypes.HANDLE
    k.OpenProcess.argtypes = [wintypes.DWORD, wintypes.BOOL, wintypes.DWORD]
    k.QueryFullProcessImageNameW.restype = wintypes.BOOL
    k.QueryFullProcessImageNameW.argtypes = [wintypes.HANDLE, wintypes.DWORD, wintypes.LPWSTR, ctypes.POINTER(wintypes.DWORD)]
    k.TerminateProcess.restype = wintypes.BOOL
    k.TerminateProcess.argtypes = [wintypes.HANDLE, wintypes.UINT]
    k.CloseHandle.restype = wintypes.BOOL
    k.CloseHandle.argtypes = [wintypes.HANDLE]

    h = k.OpenProcess(0x0001 | 0x1000, False, pid)
    if not h:
        return False
    try:
        buf = ctypes.create_unicode_buffer(1024)
        size = wintypes.DWORD(1024)
        if not k.QueryFullProcessImageNameW(h, 0, buf, ctypes.byref(size)):
            return False
        if Path(buf.value).resolve() != VENV_PY.resolve():
            return False
        return bool(k.TerminateProcess(h, 0))
    finally:
        k.CloseHandle(h)


class WaveMark(QWidget):
    """五条圆角波形柱（应用标识）"""

    def __init__(self, size: int = 22):
        super().__init__()
        self._size = size
        self.setFixedSize(size, size)

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(ACCENT))
        heights = [0.34, 0.64, 1.0, 0.64, 0.34]
        n = len(heights)
        bw = self._size * 0.115
        gap = (self._size - n * bw) / (n - 1)
        for i, h in enumerate(heights):
            bh = self._size * h
            x = i * (bw + gap)
            y = (self._size - bh) / 2
            p.drawRoundedRect(QRectF(x, y, bw, bh), bw / 2, bw / 2)


class Dot(QWidget):
    def __init__(self, color: str):
        super().__init__()
        self._color = color
        self.setFixedSize(10, 10)

    def set_color(self, color: str):
        self._color = color
        self.update()

    def paintEvent(self, _e):
        p = QPainter(self)
        p.setRenderHint(QPainter.RenderHint.Antialiasing)
        p.setPen(Qt.PenStyle.NoPen)
        p.setBrush(QColor(self._color))
        p.drawEllipse(QRectF(0, 0, 10, 10))


class ServerController:
    def __init__(self):
        self.proc: subprocess.Popen | None = None
        self._log_pos = 0

    def running(self) -> bool:
        return port_open()

    def read_new_log(self) -> str:
        try:
            if not LOG_FILE.exists():
                return ""
            size = LOG_FILE.stat().st_size
            if size < self._log_pos:
                self._log_pos = 0
            if size == self._log_pos:
                return ""
            with open(LOG_FILE, "r", encoding="utf-8", errors="replace") as f:
                f.seek(self._log_pos)
                data = f.read()
                self._log_pos = f.tell()
            return data
        except OSError:
            return ""

    def start(self) -> tuple[bool, str]:
        if port_open():
            return False, "服务已在运行"
        if not SERVER_PY.exists():
            return False, "服务端文件缺失：找不到 server.py"
        if not VENV_PY.exists():
            return False, "尚未安装 Python 依赖：请先运行 pc-server/launcher/start.bat（首次会自动建环境）"
        try:
            LOG_FILE.write_text("", encoding="utf-8")
        except OSError:
            pass
        self._log_pos = 0
        env = dict(**__import__("os").environ)
        env["PYTHONUNBUFFERED"] = "1"
        logf = open(LOG_FILE, "a", encoding="utf-8", errors="replace")
        try:
            self.proc = subprocess.Popen(
                [str(VENV_PY), "-u", str(SERVER_PY)],
                cwd=str(SERVER_DIR), env=env,
                stdin=subprocess.DEVNULL, stdout=logf, stderr=subprocess.STDOUT,
                creationflags=subprocess.CREATE_NO_WINDOW,
            )
        finally:
            logf.close()
        try:
            PID_FILE.write_text(str(self.proc.pid), encoding="utf-8")
        except OSError:
            pass
        return True, ""

    def stop(self) -> tuple[bool, str]:
        pids = set()
        if self.proc is not None and self.proc.poll() is None:
            pids.add(self.proc.pid)
        if PID_FILE.exists():
            try:
                pids.add(int(PID_FILE.read_text().strip()))
            except (ValueError, OSError):
                pass
        for pid in pids:
            # venv 的 python.exe 是跳板，会再拉起真正的 python 子进程 → 要按进程树杀
            subprocess.run(["taskkill", "/PID", str(pid), "/T", "/F"],
                           capture_output=True, creationflags=subprocess.CREATE_NO_WINDOW)
        self.proc = None
        PID_FILE.unlink(missing_ok=True)
        for _ in range(30):
            if not port_open():
                return True, ""
            QThread.msleep(100)
        return False, "端口 8765 仍被占用"


class DownloadWorker(QThread):
    progress = pyqtSignal(int, int)      # done, total
    message = pyqtSignal(str)
    finished_ok = pyqtSignal(bool, str)
    _file_changed = pyqtSignal(str)

    def __init__(self):
        super().__init__()
        self.cancel = False

    def run(self):
        try:
            for name, dest, min_size in FILES:
                if dest.exists() and dest.stat().st_size >= min_size:
                    continue
                self._file_changed.emit(name)
                if not self._fetch_with_mirrors(name, dest):
                    self.finished_ok.emit(False, name)
                    return
                if dest.stat().st_size < min_size:
                    self.finished_ok.emit(False, f"{name} 文件不完整")
                    return
            self.finished_ok.emit(True, "")
        except Exception as e:  # noqa: BLE001
            self.finished_ok.emit(False, str(e))

    def _fetch_with_mirrors(self, name: str, dest: Path) -> bool:
        for base in MIRRORS:
            if self.cancel:
                return False
            try:
                self._download(f"{base}/{name}", dest)
                return True
            except Exception as e:  # noqa: BLE001
                self.message.emit(f"换源重试：{e}")
        return False

    def _download(self, url: str, dest: Path):
        dest.parent.mkdir(parents=True, exist_ok=True)
        part = dest.with_name(dest.name + ".part")
        have = part.stat().st_size if part.exists() else 0
        headers = {"User-Agent": "VibePadPanel/1.0"}
        if have:
            headers["Range"] = f"bytes={have}-"
        req = urllib.request.Request(url, headers=headers)
        with urllib.request.urlopen(req, timeout=60) as r:
            if have and r.status != 206:
                have = 0
                part.unlink(missing_ok=True)
            length = int(r.headers.get("Content-Length") or 0)
            total = have + length if length else 0
            with open(part, "ab" if have else "wb") as f:
                done = have
                self.progress.emit(done, total)
                while True:
                    if self.cancel:
                        raise RuntimeError("已取消")
                    chunk = r.read(256 * 1024)
                    if not chunk:
                        break
                    f.write(chunk)
                    done += len(chunk)
                    self.progress.emit(done, total)
        part.replace(dest)


class CommandWorker(QThread):
    """后台跑一条命令，把输出逐行写进日志"""
    message = pyqtSignal(str)
    finished_ok = pyqtSignal(bool, str)

    def __init__(self, argv: list[str], env_extra: dict | None = None):
        super().__init__()
        self.argv = argv
        self.env_extra = env_extra or {}

    def run(self):
        try:
            env = dict(os.environ)
            env.update(self.env_extra)
            env.setdefault("PYTHONUNBUFFERED", "1")
            proc = subprocess.Popen(
                self.argv, cwd=str(SERVER_DIR), env=env,
                stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
                stdin=subprocess.DEVNULL, text=True, encoding="utf-8",
                errors="replace", creationflags=subprocess.CREATE_NO_WINDOW,
            )
            for line in proc.stdout:
                line = line.rstrip()
                if line:
                    self.message.emit(line)
            rc = proc.wait()
            self.finished_ok.emit(rc == 0, "" if rc == 0 else f"退出码 {rc}")
        except Exception as e:  # noqa: BLE001
            self.finished_ok.emit(False, str(e))


class Panel(QWidget):
    def __init__(self):
        super().__init__()
        self.setObjectName("root")
        self.setWindowTitle("VibePad 语音服务")
        if ICON_FILE.exists():
            self.setWindowIcon(QIcon(str(ICON_FILE)))
        self.setFixedWidth(520)

        self.ctl = ServerController()
        self._running = False
        self._worker: DownloadWorker | None = None
        self._cmd_worker: CommandWorker | None = None
        self._tray_hint_shown = False

        root = QVBoxLayout(self)
        root.setContentsMargins(24, 24, 24, 24)
        root.setSpacing(16)

        # ── 页头 ──────────────────────────────────────────────
        head = QHBoxLayout()
        head.setSpacing(10)
        head.addWidget(WaveMark(22))
        head.addWidget(lbl("VibePad 语音服务", sf(20, QFont.Weight.DemiBold)))
        head.addStretch(1)
        root.addLayout(head)

        # ── 状态卡 ────────────────────────────────────────────
        c1 = QFrame()
        c1.setObjectName("card")
        v1 = QVBoxLayout(c1)
        v1.setContentsMargins(20, 20, 20, 20)
        v1.setSpacing(12)

        row = QHBoxLayout()
        row.setSpacing(8)
        self.dot = Dot(TXT3)
        row.addWidget(self.dot)
        self.status_lbl = lbl("未启动", sf(22, QFont.Weight.DemiBold))
        row.addWidget(self.status_lbl)
        row.addStretch(1)
        row.addWidget(lbl("端口 8765", mf(12), TXT3))
        v1.addLayout(row)

        arow = QHBoxLayout()
        arow.setSpacing(8)
        self.addr_lbl = lbl(f"{primary_ip()}:{PORT}", mf(21, QFont.Weight.Medium))
        arow.addWidget(self.addr_lbl)
        self.alt_lbl = lbl("", mf(12), TXT2)
        arow.addStretch(1)
        self.copy_btn = QPushButton("复制")
        self.copy_btn.setObjectName("mini")
        self.copy_btn.setFixedHeight(28)
        self.copy_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        arow.addWidget(self.copy_btn)
        v1.addLayout(arow)
        v1.addWidget(self.alt_lbl)

        self.addr_hint = lbl("手机与电脑处于同一局域网时，在 VibePad 里填同网段的那个地址", sf(12), TXT3)
        v1.addWidget(self.addr_hint)

        brow = QHBoxLayout()
        brow.setSpacing(8)
        self.start_btn = QPushButton("启动服务")
        self.start_btn.setObjectName("primary")
        self.start_btn.setFixedHeight(40)
        self.start_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.stop_btn = QPushButton("停止服务")
        self.stop_btn.setObjectName("ghost")
        self.stop_btn.setFixedHeight(40)
        self.stop_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        brow.addWidget(self.start_btn, 1)
        brow.addWidget(self.stop_btn, 1)
        v1.addLayout(brow)
        root.addWidget(c1)

        # ── 引擎卡 ────────────────────────────────────────────
        c2 = QFrame()
        c2.setObjectName("card")
        v2 = QVBoxLayout(c2)
        v2.setContentsMargins(20, 20, 20, 20)
        v2.setSpacing(12)

        erow = QHBoxLayout()
        erow.setSpacing(8)
        erow.addWidget(lbl("语音识别引擎", sf(15, QFont.Weight.Medium)))
        erow.addStretch(1)
        self.badge = lbl("未下载", sf(12, QFont.Weight.Medium), WARN)
        self.badge.setStyleSheet(
            f"color: {WARN}; background: rgba(229,181,103,0.12); border-radius: 6px; padding: 2px 8px;"
        )
        erow.addWidget(self.badge)
        v2.addLayout(erow)

        srow = QHBoxLayout()
        srow.setSpacing(8)
        srow.addWidget(lbl("当前引擎", sf(12), TXT2))
        srow.addStretch(1)
        self.engine_combo = QComboBox()
        self.engine_combo.addItem("SenseVoice (CPU)", "sensevoice")
        self.engine_combo.addItem("Whisper v3-Turbo (GPU)", "whisper_gpu")
        self.engine_combo.setFixedHeight(30)
        srow.addWidget(self.engine_combo)
        v2.addLayout(srow)

        v2.addWidget(lbl("SenseVoice int8 · 约 228 MB · 离线识别，数据不出本机", sf(12), TXT3))

        self.bar = QProgressBar()
        self.bar.setRange(0, 1000)
        self.bar.setValue(0)
        self.bar.setTextVisible(False)
        self.bar.setFixedHeight(6)
        v2.addWidget(self.bar)

        prow = QHBoxLayout()
        prow.setSpacing(8)
        self.pct_lbl = lbl("0%", mf(12), TXT3)
        self.size_lbl = lbl(f"0.0 / {MODEL_MB} MB", mf(12), TXT3)
        prow.addWidget(self.pct_lbl)
        prow.addStretch(1)
        prow.addWidget(self.size_lbl)
        v2.addLayout(prow)

        ebrow = QHBoxLayout()
        ebrow.setSpacing(8)
        self.dl_btn = QPushButton("下载模型")
        self.dl_btn.setObjectName("ghost")
        self.dl_btn.setFixedHeight(40)
        self.dl_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.dir_btn = QPushButton("打开目录")
        self.dir_btn.setObjectName("ghost")
        self.dir_btn.setFixedHeight(40)
        self.dir_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        ebrow.addWidget(self.dl_btn, 1)
        ebrow.addWidget(self.dir_btn, 1)
        v2.addLayout(ebrow)

        v2.addWidget(lbl("镜像 hf-mirror.com，失败自动换源，支持断点续传", sf(12), TXT3))

        # ── Whisper v3-Turbo GPU（第二个引擎）──
        divider = QFrame()
        divider.setFixedHeight(1)
        divider.setStyleSheet("background: #2A2A30; border: none;")
        v2.addWidget(divider)

        wrow = QHBoxLayout()
        wrow.setSpacing(8)
        wrow.addWidget(lbl("Whisper v3-Turbo GPU", sf(15, QFont.Weight.Medium)))
        wrow.addStretch(1)
        self.w_badge = lbl("未安装", sf(12, QFont.Weight.Medium), WARN)
        self.w_badge.setStyleSheet(
            f"color: {WARN}; background: rgba(229,181,103,0.12); border-radius: 6px; padding: 2px 8px;"
        )
        wrow.addWidget(self.w_badge)
        v2.addLayout(wrow)

        v2.addWidget(lbl("Faster-Whisper · 约 1.5 GB · CUDA 12 / cuDNN 9 · 需 NVIDIA 显卡", sf(12), TXT3))

        wbrow = QHBoxLayout()
        wbrow.setSpacing(8)
        self.w_deps_btn = QPushButton("安装依赖")
        self.w_deps_btn.setObjectName("ghost")
        self.w_deps_btn.setFixedHeight(40)
        self.w_deps_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        self.w_model_btn = QPushButton("下载模型")
        self.w_model_btn.setObjectName("ghost")
        self.w_model_btn.setFixedHeight(40)
        self.w_model_btn.setCursor(Qt.CursorShape.PointingHandCursor)
        wbrow.addWidget(self.w_deps_btn, 1)
        wbrow.addWidget(self.w_model_btn, 1)
        v2.addLayout(wbrow)

        root.addWidget(c2)

        # ── 日志卡 ────────────────────────────────────────────
        c3 = QFrame()
        c3.setObjectName("card")
        v3 = QVBoxLayout(c3)
        v3.setContentsMargins(20, 20, 20, 20)
        v3.setSpacing(12)
        lh = QHBoxLayout()
        lh.addWidget(lbl("服务日志", sf(15, QFont.Weight.Medium)))
        lh.addStretch(1)
        v3.addLayout(lh)
        self.log = QPlainTextEdit()
        self.log.setReadOnly(True)
        self.log.setFont(mf(12))
        self.log.setFixedHeight(150)
        self.log.setPlaceholderText("服务启动后，日志会显示在这里")
        self.log.setMaximumBlockCount(500)
        v3.addWidget(self.log)
        root.addWidget(c3)


        # ── 绑定 ──────────────────────────────────────────────
        self.copy_btn.clicked.connect(self._copy_addr)
        self.start_btn.clicked.connect(self._on_start)
        self.stop_btn.clicked.connect(self._on_stop)
        self.dl_btn.clicked.connect(self._on_download)
        self.dir_btn.clicked.connect(self._open_dir)
        self.w_deps_btn.clicked.connect(self._on_whisper_deps)
        self.w_model_btn.clicked.connect(self._on_whisper_model)
        self.engine_combo.currentIndexChanged.connect(self._on_engine_picked)

        self._timer = QTimer(self)
        self._timer.timeout.connect(self._tick)
        self._timer.start(700)

        self._refresh_engine_ui()
        self._update_running_ui(port_open())
        self._tick()
        self._setup_tray()

    # ── 托盘 ──────────────────────────────────────────────────
    def _setup_tray(self):
        self.tray = QSystemTrayIcon(self)
        icon = QIcon(str(ICON_FILE)) if ICON_FILE.exists() else self.windowIcon()
        self.tray.setIcon(icon)
        self.tray.setToolTip("VibePad 语音服务")
        menu = QMenu()
        act_show = QAction("打开面板", menu)
        act_show.triggered.connect(self._show_panel)
        act_start = QAction("启动服务", menu)
        act_start.triggered.connect(self._on_start)
        act_stop = QAction("停止服务", menu)
        act_stop.triggered.connect(self._on_stop)
        act_quit = QAction("退出面板", menu)
        act_quit.triggered.connect(self._quit_app)
        menu.addAction(act_show)
        menu.addSeparator()
        menu.addAction(act_start)
        menu.addAction(act_stop)
        menu.addSeparator()
        menu.addAction(act_quit)
        self.tray.setContextMenu(menu)
        self.tray.activated.connect(self._on_tray_activated)
        self.tray.show()

    def _on_tray_activated(self, reason):
        if reason in (QSystemTrayIcon.ActivationReason.Trigger,
                      QSystemTrayIcon.ActivationReason.DoubleClick):
            self._show_panel()

    def _show_panel(self):
        self.showNormal()
        self.raise_()
        self.activateWindow()

    def _quit_app(self):
        self.tray.hide()
        QApplication.quit()

    def changeEvent(self, e):
        if e.type() == QEvent.Type.WindowStateChange and self.isMinimized():
            QTimer.singleShot(0, self.hide)
        super().changeEvent(e)

    def closeEvent(self, e):
        e.ignore()
        self.hide()
        if not self._tray_hint_shown:
            self._tray_hint_shown = True
            self.tray.showMessage("VibePad 语音服务", "已最小化到托盘，点托盘图标可重新打开",
                                  QSystemTrayIcon.MessageIcon.NoIcon, 2500)

    # ── 渲染/状态 ──────────────────────────────────────────────
    def showEvent(self, e):
        super().showEvent(e)
        if not getattr(self, "_height_locked", False):
            self._height_locked = True
            QTimer.singleShot(0, lambda: self.setFixedHeight(self.height()))
        try:
            hwnd = int(self.winId())
            v = ctypes.c_int(1)
            ctypes.windll.dwmapi.DwmSetWindowAttribute(hwnd, 20, ctypes.byref(v), 4)
        except Exception:
            pass

    def _append_log(self, text: str):
        text = text.rstrip("\n")
        if not text:
            return
        self.log.appendPlainText(text)
        sb = self.log.verticalScrollBar()
        sb.setValue(sb.maximum())

    def _addr(self) -> str:
        return self.addr_lbl.text()

    def _refresh_addr(self):
        ips = all_ips()
        self.addr_lbl.setText(f"{ips[0]}:{PORT}")
        rest = ips[1:]
        if rest:
            self.alt_lbl.setText("其他地址 " + "  ·  ".join(f"{ip}:{PORT}" for ip in rest))
            self.alt_lbl.setVisible(True)
        else:
            self.alt_lbl.setVisible(False)

    def _copy_addr(self):
        QApplication.clipboard().setText(self._addr())
        self.copy_btn.setText("已复制")
        QTimer.singleShot(1200, lambda: self.copy_btn.setText("复制"))

    def _on_start(self):
        if port_open():
            self._tick()
            return
        self._append_log("> 启动服务")
        ok, msg = self.ctl.start()
        if not ok and msg:
            self._append_log(msg)
        QTimer.singleShot(400, self._tick)

    def _on_stop(self):
        self._append_log("> 停止服务")
        ok, msg = self.ctl.stop()
        if not ok:
            self._append_log(msg)
        self._tick()

    def _tick(self):
        data = self.ctl.read_new_log()
        if data:
            self._append_log(data)
        running = port_open()
        if running != self._running:
            self._update_running_ui(running)
        self._refresh_addr()

    def _update_running_ui(self, running: bool):
        self._running = running
        self._refresh_addr()
        if running:
            self.dot.set_color(OK)
            self.status_lbl.setText("运行中")
            self.status_lbl.setStyleSheet(f"color: {TXT}; background: transparent;")
        else:
            self.dot.set_color(TXT3)
            self.status_lbl.setText("未启动")
            self.status_lbl.setStyleSheet(f"color: {TXT2}; background: transparent;")
        self.start_btn.setEnabled(not running)
        self.stop_btn.setEnabled(running)

    def _refresh_engine_ui(self):
        ready = model_ready()
        if ready:
            mb = MODEL_FILE.stat().st_size / 1024 / 1024 + TOKENS_FILE.stat().st_size / 1024 / 1024
            self.badge.setText("已就绪")
            self.badge.setStyleSheet(
                f"color: {OK}; background: rgba(52,211,153,0.12); border-radius: 6px; padding: 2px 8px;"
            )
            self.bar.setValue(1000)
            self.pct_lbl.setText("100%")
            self.size_lbl.setText(f"{mb:.1f} / {MODEL_MB} MB")
            self.dl_btn.setText("已下载")
        else:
            self.badge.setText("未下载")
            self.badge.setStyleSheet(
                f"color: {WARN}; background: rgba(229,181,103,0.12); border-radius: 6px; padding: 2px 8px;"
            )
        busy = self._worker is not None and self._worker.isRunning()
        self.dl_btn.setEnabled((not busy) and (not ready))
        self.dir_btn.setEnabled(True)

        # Whisper GPU 状态
        cmd_busy = self._cmd_worker is not None and self._cmd_worker.isRunning()
        deps = whisper_deps_ready()
        wready = whisper_model_ready()
        if not deps:
            wtxt, wcolor = "未安装", WARN
        elif not wready:
            wtxt, wcolor = "未下载模型", WARN
        else:
            wtxt, wcolor = "已就绪", OK
        self.w_badge.setText(wtxt)
        if wcolor == OK:
            self.w_badge.setStyleSheet(
                f"color: {OK}; background: rgba(52,211,153,0.12); border-radius: 6px; padding: 2px 8px;"
            )
        else:
            self.w_badge.setStyleSheet(
                f"color: {WARN}; background: rgba(229,181,103,0.12); border-radius: 6px; padding: 2px 8px;"
            )
        self.w_deps_btn.setText("已安装" if deps else "安装依赖")
        self.w_deps_btn.setEnabled((not deps) and not cmd_busy and not busy)
        self.w_model_btn.setText("已下载" if wready else "下载模型")
        self.w_model_btn.setEnabled(deps and (not wready) and not cmd_busy and not busy)

        eng = str(read_server_cfg().get("asr_engine", "sensevoice"))
        idx = 1 if eng == "whisper_gpu" else 0
        self.engine_combo.blockSignals(True)
        self.engine_combo.setCurrentIndex(idx)
        self.engine_combo.blockSignals(False)

    # ── 下载 ──────────────────────────────────────────────────
    def _on_download(self):
        if self._worker is not None and self._worker.isRunning():
            return
        MODEL_DIR.mkdir(parents=True, exist_ok=True)
        self._worker = DownloadWorker()
        self._worker.progress.connect(self._on_progress)
        self._worker.message.connect(lambda s: self._append_log(s))
        self._worker._file_changed.connect(lambda n: self._append_log(f"下载 {n}"))
        self._worker.finished_ok.connect(self._on_download_done)
        self.dl_btn.setEnabled(False)
        self.dl_btn.setText("下载中")
        self._append_log("开始下载语音识别引擎")
        self._worker.start()

    def _on_progress(self, done: int, total: int):
        if total > 0:
            pct = min(100.0, done * 100.0 / total)
            self.bar.setValue(int(pct * 10))
            self.pct_lbl.setText(f"{pct:.0f}%")
            self.size_lbl.setText(f"{done / 1048576:.1f} / {total / 1048576:.1f} MB")

    def _on_download_done(self, ok: bool, msg: str):
        if ok:
            self._append_log("引擎下载完成")
            if self._running:
                self._append_log("重启服务后生效")
        else:
            self._append_log(f"下载失败：{msg}")
        self.bar.setValue(1000 if ok else 0)
        self._worker = None
        self._refresh_engine_ui()
        if not ok:
            self.pct_lbl.setText("0%")
            self.size_lbl.setText(f"0.0 / {MODEL_MB} MB")

    # ── v1.6 双引擎 ────────────────────────────────────────────
    def _on_engine_picked(self, _idx: int = 0):
        engine = self.engine_combo.currentData()
        if engine not in ("sensevoice", "whisper_gpu"):
            return
        if not write_asr_engine(engine):
            self._append_log("写入 server_config.json 失败")
            return
        name = "Whisper v3-Turbo GPU" if engine == "whisper_gpu" else "SenseVoice CPU"
        self._append_log(f"已切换引擎：{name}")
        if port_open():
            self._append_log("重启服务使引擎生效…")
            self._on_stop()
            self._on_start()
        self._refresh_engine_ui()

    def _run_cmd(self, argv: list[str], env_extra: dict | None, done_text: str):
        if self._cmd_worker is not None and self._cmd_worker.isRunning():
            return
        self._cmd_worker = CommandWorker(argv, env_extra)
        self._cmd_worker.message.connect(self._append_log)
        self._cmd_worker.finished_ok.connect(
            lambda ok, msg: self._on_cmd_done(ok, msg, done_text))
        self._cmd_worker.start()
        self._refresh_engine_ui()

    def _on_cmd_done(self, ok: bool, msg: str, done_text: str):
        if ok:
            self._append_log(done_text)
        else:
            self._append_log(f"失败：{msg}")
        self._cmd_worker = None
        self._refresh_engine_ui()

    def _on_whisper_deps(self):
        if not GPU_REQS.exists():
            self._append_log("找不到 requirements-gpu.txt")
            return
        pip_exe = SERVER_DIR / ".venv" / "Scripts" / "pip.exe"
        if pip_exe.exists():
            argv = [str(pip_exe), "install", "-r", str(GPU_REQS)]
        else:
            uv = shutil.which("uv")
            if uv:
                argv = [uv, "pip", "install", "-r", str(GPU_REQS), "--python", str(VENV_PY)]
            else:
                argv = [str(VENV_PY), "-m", "pip", "install", "-r", str(GPU_REQS)]
        self._append_log("开始安装 Whisper GPU 依赖（faster-whisper + CUDA 12/cuDNN 9 wheels）…")
        self._run_cmd(argv, None, "Whisper GPU 依赖安装完成")

    def _on_whisper_model(self):
        repo = whisper_repo_id()
        code = "from huggingface_hub import snapshot_download; snapshot_download(%r)" % repo
        mirror = str((read_server_cfg().get("whisper_gpu") or {}).get("hf_mirror") or "https://hf-mirror.com")
        self._append_log(f"开始下载 Whisper 模型 {repo}（约 1.5 GB，hf-mirror）…")
        self._run_cmd([str(VENV_PY), "-c", code], {"HF_ENDPOINT": mirror}, "Whisper 模型下载完成")

    def _open_dir(self):
        target = MODEL_DIR if MODEL_DIR.exists() else SERVER_DIR
        try:
            subprocess.Popen(["explorer", str(target)])
        except OSError:
            pass


def make_icon():
    """生成 256 圆角波形图标 → assets/icon.ico（需要 Pillow）"""
    from PyQt6.QtCore import QPointF
    from PyQt6.QtGui import QImage
    assets = BASE / "assets"
    assets.mkdir(parents=True, exist_ok=True)
    img = QImage(256, 256, QImage.Format.Format_ARGB32)
    img.fill(Qt.GlobalColor.transparent)
    p = QPainter(img)
    p.setRenderHint(QPainter.RenderHint.Antialiasing)
    p.setPen(Qt.PenStyle.NoPen)
    p.setBrush(QColor("#141417"))
    p.drawRoundedRect(QRectF(8, 8, 240, 240), 56, 56)
    p.setBrush(QColor(ACCENT))
    heights = [0.34, 0.64, 1.0, 0.64, 0.34]
    n = 5
    bw = 256 * 0.085
    gap = (256 * 0.56 - n * bw) / (n - 1)
    x0 = 256 * 0.22
    for i, h in enumerate(heights):
        bh = 256 * 0.44 * h
        x = x0 + i * (bw + gap)
        y = (256 - bh) / 2
        p.drawRoundedRect(QRectF(x, y, bw, bh), bw / 2, bw / 2)
    p.end()
    png = assets / "icon.png"
    img.save(str(png))
    try:
        from PIL import Image
        im = Image.open(png)
        im.save(assets / "icon.ico", sizes=[(256, 256), (64, 64), (48, 48), (32, 32), (16, 16)])
    except Exception:
        pass


if __name__ == "__main__":
    args = sys.argv[1:]
    if "--make-icon" in args:
        make_icon()
        print("icon done")
        sys.exit(0)
    app = QApplication(sys.argv)
    app.setQuitOnLastWindowClosed(False)
    app.setStyleSheet(QSS)

    from PyQt6.QtNetwork import QLocalServer, QLocalSocket
    PANEL_SINGLETON = "VibePadPanelSingleton"
    if "--shot" not in args:
        # 已有面板在跑 → 通知它把窗口调出来，本次直接退出
        probe = QLocalSocket()
        probe.connectToServer(PANEL_SINGLETON)
        if probe.waitForConnected(200):
            probe.write(b"show")
            probe.flush()
            probe.waitForBytesWritten(200)
            sys.exit(0)

    w = Panel()
    if "--shot" in args:
        w.setAttribute(Qt.WidgetAttribute.WA_DontShowOnScreen, True)
    w.show()
    if "--shot" in args:
        path = args[args.index("--shot") + 1]
        QTimer.singleShot(500, lambda: (w.grab().save(path), app.quit()))
    elif "--no-autostart" not in args:
        QTimer.singleShot(150, w._on_start)

    if "--shot" not in args:
        _local = QLocalServer()
        QLocalServer.removeServer(PANEL_SINGLETON)
        _local.listen(PANEL_SINGLETON)

        def _on_panel_ping():
            c = _local.nextPendingConnection()
            if c is not None:
                c.readAll()
                c.disconnectFromServer()
            w._show_panel()

        _local.newConnection.connect(_on_panel_ping)

    sys.exit(app.exec())
