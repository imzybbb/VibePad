package com.vibepad.controller.hid

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import com.vibepad.controller.model.BondedHost
import com.vibepad.controller.model.LinkStatus
import java.nio.charset.Charset
import java.util.concurrent.Executors

data class HidTypingResult(
    val typedCount: Int,
    val skippedNonAscii: Int
)

class BluetoothHidController(
    private val context: Context,
    private val onStateChanged: (
        registered: Boolean,
        status: LinkStatus,
        deviceName: String?,
        diagnostic: String,
        notice: String
    ) -> Unit
) {
    private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = btManager?.adapter
    private val mainHandler = Handler(Looper.getMainLooper())
    private val callbackExecutor = Executors.newSingleThreadExecutor()
    private val typingExecutor = Executors.newSingleThreadExecutor()

    private var hidDevice: BluetoothHidDevice? = null
    private var connectedDevice: BluetoothDevice? = null
    private var isRegistered = false

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            isRegistered = registered
            val status = if (connectedDevice != null) LinkStatus.CONNECTED else LinkStatus.DISCONNECTED
            val name = safeDeviceName(connectedDevice)
            val diag = if (registered) {
                "HID 已注册 · 如电脑拒连请双端删除旧配对后重连"
            } else {
                "HID 注册被系统拒绝，当前 ROM 可能限制第三方蓝牙键盘"
            }
            val notice = if (registered) "蓝牙 HID 服务已就绪" else "蓝牙 HID 服务未注册"
            dispatchState(registered, status, name, diag, notice)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            val linkStatus = when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectedDevice = device
                    LinkStatus.CONNECTED
                }
                BluetoothProfile.STATE_CONNECTING -> LinkStatus.CONNECTING
                else -> {
                    if (connectedDevice?.address == device?.address) {
                        connectedDevice = null
                    }
                    LinkStatus.DISCONNECTED
                }
            }
            val name = safeDeviceName(connectedDevice ?: device)
            val diag = when (linkStatus) {
                LinkStatus.CONNECTED -> "蓝牙 HID 链路正常（${name ?: "主机"}）"
                LinkStatus.CONNECTING -> "正在握手 HID 协议"
                LinkStatus.DISCONNECTED -> "已断开 · 若无法重连请在设置页开启可发现并由电脑重配"
            }
            val notice = when (linkStatus) {
                LinkStatus.CONNECTED -> "已连接至 ${name ?: "蓝牙主机"}"
                LinkStatus.CONNECTING -> "正在连接 ${name ?: "蓝牙主机"}"
                LinkStatus.DISCONNECTED -> "蓝牙连接已断开"
            }
            dispatchState(isRegistered, linkStatus, if (linkStatus == LinkStatus.CONNECTED) name else null, diag, notice)
        }

        @SuppressLint("MissingPermission")
        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            val dev = device ?: return
            val empty = if (id.toInt() == 2) ByteArray(4) else ByteArray(8)
            runCatching { hidDevice?.replyReport(dev, type, id, empty) }
        }

        @SuppressLint("MissingPermission")
        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            val dev = device ?: return
            runCatching { hidDevice?.reportError(dev, BluetoothHidDevice.ERROR_RSP_SUCCESS) }
        }

        @SuppressLint("MissingPermission")
        override fun onSetProtocol(device: BluetoothDevice?, protocol: Byte) {}
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = proxy as BluetoothHidDevice
                registerApp()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                hidDevice = null
                connectedDevice = null
                isRegistered = false
                dispatchState(false, LinkStatus.DISCONNECTED, null, "系统 HID 代理断开", "蓝牙 HID 代理已断开")
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        val bt = adapter
        if (bt == null || !bt.isEnabled) {
            dispatchState(false, LinkStatus.DISCONNECTED, null, "系统蓝牙未开启", "请先开启系统蓝牙")
            return
        }
        if (hidDevice != null) {
            if (!isRegistered) registerApp()
            return
        }
        val ok = runCatching {
            bt.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
        }.getOrDefault(false)
        if (!ok) {
            dispatchState(
                false,
                LinkStatus.DISCONNECTED,
                null,
                "系统未开放 BluetoothHidDevice 代理",
                "当前机型系统不支持蓝牙 HID 设备模式"
            )
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerApp() {
        val device = hidDevice ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "VibePad Deck",
            "VibeCoding Keyboard and Scroll Deck",
            "VibePad",
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidKeyCodes.COMPOSITE_REPORT_DESCRIPTOR
        )
        val outQos = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_BEST_EFFORT,
            800,
            9,
            0,
            11250,
            BluetoothHidDeviceAppQosSettings.MAX
        )
        val submitted = runCatching {
            device.registerApp(sdp, null, outQos, callbackExecutor, hidCallback)
        }.getOrDefault(false)
        if (!submitted) {
            dispatchState(
                false,
                LinkStatus.DISCONNECTED,
                null,
                "registerApp 返回 false，可能被 ROM 屏蔽或被其他 HID 应用占用",
                "注册蓝牙 HID 失败"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun getBondedHosts(): List<BondedHost> {
        val bt = adapter ?: return emptyList()
        return runCatching {
            bt.bondedDevices.orEmpty().map {
                BondedHost(name = it.name ?: it.address, address = it.address)
            }.sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
    }

    @SuppressLint("MissingPermission")
    fun connectHost(address: String) {
        val bt = adapter ?: return
        val proxy = hidDevice
        if (proxy == null || !isRegistered) {
            start()
            dispatchState(isRegistered, LinkStatus.DISCONNECTED, null, "HID 正在初始化", "请等待 HID 就绪后重试")
            return
        }
        val target = runCatching { bt.getRemoteDevice(address) }.getOrNull() ?: return
        val targetName = safeDeviceName(target) ?: address
        dispatchState(isRegistered, LinkStatus.CONNECTING, targetName, "正在连接 $targetName", "正在连接 $targetName")
        val ok = runCatching { proxy.connect(target) }.getOrDefault(false)
        if (!ok) {
            dispatchState(
                isRegistered,
                LinkStatus.DISCONNECTED,
                null,
                "连接请求被拒绝：请双方删除旧配对后开启可发现并由电脑重配",
                "蓝牙连接请求未建立"
            )
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnectHost() {
        val dev = connectedDevice ?: return
        runCatching { hidDevice?.disconnect(dev) }
    }

    @SuppressLint("MissingPermission")
    fun sendKeyTap(modifier: Byte, keyCode: Byte): Boolean {
        val dev = connectedDevice ?: return false
        val proxy = hidDevice ?: return false
        val downReport = byteArrayOf(modifier, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00)
        val upReport = ByteArray(8)
        val ok = runCatching { proxy.sendReport(dev, 1, downReport) }.getOrDefault(false)
        if (ok) {
            mainHandler.postDelayed({
                runCatching { proxy.sendReport(dev, 1, upReport) }
            }, 38L)
        }
        return ok
    }

    @SuppressLint("MissingPermission")
    fun sendKeySequence(steps: List<Pair<Byte, Byte>>): Boolean {
        if (steps.isEmpty()) return false
        if (steps.size == 1) {
            return sendKeyTap(steps[0].first, steps[0].second)
        }
        val dev = connectedDevice ?: return false
        val proxy = hidDevice ?: return false
        typingExecutor.execute {
            for ((mod, key) in steps) {
                sendSyncKey(proxy, dev, mod, key, 28L, 34L)
            }
        }
        return true
    }

    @SuppressLint("MissingPermission")
    fun sendKeyDown(modifier: Byte, keyCode: Byte): Boolean {
        val dev = connectedDevice ?: return false
        val proxy = hidDevice ?: return false
        val downReport = byteArrayOf(modifier, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00)
        return runCatching { proxy.sendReport(dev, 1, downReport) }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun sendKeyRelease(): Boolean {
        val dev = connectedDevice ?: return false
        val proxy = hidDevice ?: return false
        return runCatching { proxy.sendReport(dev, 1, ByteArray(8)) }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun sendScroll(delta: Int): Boolean {
        val dev = connectedDevice ?: return false
        val proxy = hidDevice ?: return false
        val clamped = delta.coerceIn(-127, 127).toByte()
        val report = byteArrayOf(0x00, 0x00, 0x00, clamped)
        return runCatching { proxy.sendReport(dev, 2, report) }.getOrDefault(false)
    }

    @SuppressLint("MissingPermission")
    fun sendCursorStep(direction: Int): Boolean {
        val key = if (direction >= 0) HidKeyCodes.KEY_RIGHT_ARROW else HidKeyCodes.KEY_LEFT_ARROW
        return sendKeyTap(HidKeyCodes.MOD_NONE, key)
    }

    @SuppressLint("MissingPermission")
    fun typeTextAsync(
        text: String,
        autoEnter: Boolean,
        experimentalGbk: Boolean,
        onComplete: (HidTypingResult) -> Unit
    ) {
        val dev = connectedDevice
        val proxy = hidDevice
        if (dev == null || proxy == null) {
            mainHandler.post { onComplete(HidTypingResult(0, text.length)) }
            return
        }

        typingExecutor.execute {
            var typed = 0
            var skipped = 0
            val gbkCharset = runCatching { Charset.forName("GBK") }.getOrNull()

            for (ch in text) {
                val ascii = HidKeyCodes.mapAsciiChar(ch)
                if (ascii != null) {
                    sendSyncKey(proxy, dev, ascii.first, ascii.second, 12L, 12L)
                    typed++
                } else if (experimentalGbk && gbkCharset != null) {
                    val bytes = ch.toString().toByteArray(gbkCharset)
                    if (bytes.size == 2) {
                        val code = ((bytes[0].toInt() and 0xFF) shl 8) or (bytes[1].toInt() and 0xFF)
                        sendAltNumpadCode(proxy, dev, code.toString())
                        typed++
                    } else {
                        skipped++
                    }
                } else {
                    skipped++
                }
            }

            if (autoEnter && typed > 0) {
                sendSyncKey(proxy, dev, HidKeyCodes.MOD_NONE, HidKeyCodes.KEY_ENTER, 18L, 16L)
            }
            mainHandler.post { onComplete(HidTypingResult(typed, skipped)) }
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendSyncKey(
        proxy: BluetoothHidDevice,
        dev: BluetoothDevice,
        modifier: Byte,
        keyCode: Byte,
        holdMs: Long,
        gapMs: Long
    ) {
        runCatching {
            proxy.sendReport(dev, 1, byteArrayOf(modifier, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00))
            Thread.sleep(holdMs)
            proxy.sendReport(dev, 1, ByteArray(8))
            Thread.sleep(gapMs)
        }
    }

    @SuppressLint("MissingPermission")
    private fun sendAltNumpadCode(
        proxy: BluetoothHidDevice,
        dev: BluetoothDevice,
        decimalCode: String
    ) {
        runCatching {
            proxy.sendReport(dev, 1, byteArrayOf(HidKeyCodes.MOD_LEFT_ALT, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
            Thread.sleep(10L)
            for (d in decimalCode) {
                val kp = HidKeyCodes.numpadKeyForDigit(d - '0') ?: continue
                proxy.sendReport(dev, 1, byteArrayOf(HidKeyCodes.MOD_LEFT_ALT, 0x00, kp, 0x00, 0x00, 0x00, 0x00, 0x00))
                Thread.sleep(10L)
                proxy.sendReport(dev, 1, byteArrayOf(HidKeyCodes.MOD_LEFT_ALT, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
                Thread.sleep(10L)
            }
            proxy.sendReport(dev, 1, ByteArray(8))
            Thread.sleep(18L)
        }
    }

    @SuppressLint("MissingPermission")
    fun release() {
        runCatching {
            hidDevice?.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDevice)
        }
        hidDevice = null
        connectedDevice = null
        isRegistered = false
        callbackExecutor.shutdownNow()
        typingExecutor.shutdownNow()
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice?): String? {
        return runCatching { device?.name ?: device?.address }.getOrNull()
    }

    private fun dispatchState(
        registered: Boolean,
        status: LinkStatus,
        name: String?,
        diagnostic: String,
        notice: String
    ) {
        mainHandler.post {
            onStateChanged(registered, status, name, diagnostic, notice)
        }
    }
}
