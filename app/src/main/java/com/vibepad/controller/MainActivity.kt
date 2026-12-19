package com.vibepad.controller

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.vibepad.controller.model.PttGestureBranch
import com.vibepad.controller.model.VibeAction
import com.vibepad.controller.service.VibeLinkService
import com.vibepad.controller.ui.HistoryBottomSheet
import com.vibepad.controller.ui.ImageTransferBottomSheet
import com.vibepad.controller.ui.SettingsBottomSheet
import com.vibepad.controller.ui.VibePadScreen
import com.vibepad.controller.util.CrashLogger
import java.io.File

class MainActivity : ComponentActivity() {

    private var pendingCameraUri: Uri? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        if (hasBluetoothPermission()) {
            VibeLinkService.instance?.initBluetooth()
        }
    }

    private val discoverableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        VibeLinkService.instance?.refreshBondedHosts()
    }

    private val takePictureLauncher = registerForActivityResult(
        ActivityResultContracts.TakePicture()
    ) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        if (success && uri != null) {
            VibeLinkService.instance?.sendImageFromUri(uri)
        }
    }

    private val pickImageLauncher = registerForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            VibeLinkService.instance?.sendImageFromUri(uri)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLogger.install(this)
        VibeLinkService.ensureStarted(this)
        requestNeededPermissions()

        setContent {
            val state by VibeLinkService.uiState.collectAsState()
            var showSettings by remember { mutableStateOf(false) }
            var showHistory by remember { mutableStateOf(false) }
            var showImageSheet by remember { mutableStateOf(false) }

            LaunchedEffect(state.keepScreenOn) {
                applyKeepScreenOn(state.keepScreenOn)
            }

            VibePadScreen(
                state = state,
                onModeChange = { mode ->
                    VibeLinkService.ensureStarted(this)
                    VibeLinkService.instance?.switchMode(mode)
                },
                onActionTrigger = { action, isRepeat ->
                    VibeLinkService.instance?.triggerAction(action, isRepeat)
                },
                onPromptMacroTrigger = { macro ->
                    VibeLinkService.instance?.triggerPromptMacro(macro)
                },
                onTerminalActionTrigger = { action ->
                    VibeLinkService.instance?.triggerTerminalAction(action)
                },
                onPttDown = {
                    if (!hasMicPermission()) requestNeededPermissions()
                    VibeLinkService.instance?.handlePttDown(hasMicPermission())
                },
                onPttUp = { branch ->
                    VibeLinkService.instance?.handlePttUp(branch)
                },
                onPttBranchShift = {
                    VibeLinkService.instance?.hapticBranchShift()
                },
                onScrollStep = { delta ->
                    VibeLinkService.instance?.handleScrollStep(delta)
                },
                onCursorStep = { dir ->
                    VibeLinkService.instance?.handleCursorStep(dir)
                },
                onDismissAlert = {
                    VibeLinkService.instance?.dismissAlert()
                },
                onOpenImageTransfer = { showImageSheet = true },
                onOpenHistory = { showHistory = true },
                onOpenSettings = {
                    VibeLinkService.instance?.refreshBondedHosts()
                    VibeLinkService.instance?.refreshCrashLog()
                    showSettings = true
                }
            )

            if (showImageSheet) {
                ImageTransferBottomSheet(
                    state = state,
                    onDismiss = { showImageSheet = false },
                    onCapturePhoto = {
                        showImageSheet = false
                        launchCameraCapture()
                    },
                    onPickGallery = {
                        showImageSheet = false
                        runCatching { pickImageLauncher.launch("image/*") }
                    },
                    onImageAutoEnterChange = { enabled ->
                        VibeLinkService.instance?.setImageAutoEnter(enabled)
                    }
                )
            }

            if (showHistory) {
                HistoryBottomSheet(
                    items = state.voiceHistory,
                    onDismiss = { showHistory = false },
                    onResend = { item, autoEnter ->
                        VibeLinkService.instance?.resendHistoryItem(item, autoEnter)
                        showHistory = false
                    },
                    onClearAll = { VibeLinkService.instance?.clearVoiceHistory() }
                )
            }

            if (showSettings) {
                SettingsBottomSheet(
                    state = state,
                    onDismiss = { showSettings = false },
                    onRefreshBonded = { VibeLinkService.instance?.refreshBondedHosts() },
                    onRequestBtDiscoverable = { requestBluetoothDiscoverable() },
                    onConnectBtHost = { host -> VibeLinkService.instance?.connectBtHost(host.address) },
                    onDisconnectBt = { VibeLinkService.instance?.disconnectBt() },
                    onConnectLan = { host, port, token -> VibeLinkService.instance?.connectLan(host, port, token) },
                    onScanLanHosts = { VibeLinkService.instance?.scanLanHosts() },
                    onPcAsrEngineChange = { pcEngine -> VibeLinkService.instance?.setPcAsrEngine(pcEngine) },
                    onDisconnectLan = { VibeLinkService.instance?.disconnectLan() },
                    onVoiceEngineChange = { engine -> VibeLinkService.instance?.setVoiceEngine(engine) },
                    onHotkeyTargetChange = { target -> VibeLinkService.instance?.setHotkeyTarget(target) },
                    onHidGbkChange = { enabled -> VibeLinkService.instance?.setHidExperimentalGbk(enabled) },
                    onModelMirrorChange = { mirror -> VibeLinkService.instance?.setModelMirror(mirror) },
                    onDownloadModel = { VibeLinkService.instance?.startModelDownload() },
                    onCancelDownload = { VibeLinkService.instance?.cancelModelDownload() },
                    onDeleteModel = { VibeLinkService.instance?.deleteLocalModel() },
                    onIdePresetChange = { preset -> VibeLinkService.instance?.setIdePreset(preset) },
                    onDeckLayoutSizeChange = { size -> VibeLinkService.instance?.setDeckLayoutSize(size) },
                    onShowPromptPageChange = { enabled -> VibeLinkService.instance?.setShowPromptPage(enabled) },
                    onShowTerminalPageChange = { enabled -> VibeLinkService.instance?.setShowTerminalPage(enabled) },
                    onWindowAwareChange = { enabled -> VibeLinkService.instance?.setWindowAwareEnabled(enabled) },
                    onAgentAlertChange = { enabled -> VibeLinkService.instance?.setAgentAlertEnabled(enabled) },
                    onCustomSlotChange = { idx, act -> VibeLinkService.instance?.updateCustomSlot(idx, act) },
                    onResetCustomSlots = { VibeLinkService.instance?.resetCustomSlots() },
                    onPromptMacroChange = { idx, macro -> VibeLinkService.instance?.updatePromptMacro(idx, macro) },
                    onResetPromptMacros = { VibeLinkService.instance?.resetPromptMacros() },
                    onVolumeHijackChange = { enabled -> VibeLinkService.instance?.setVolumeHijack(enabled) },
                    onAutoEnterChange = { enabled -> VibeLinkService.instance?.setAutoEnter(enabled) },
                    onKeepScreenOnChange = { enabled -> VibeLinkService.instance?.setKeepScreenOn(enabled) },
                    onClearCrashLog = { VibeLinkService.instance?.clearCrashLog() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasBluetoothPermission()) {
            VibeLinkService.instance?.initBluetooth()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val state = VibeLinkService.uiState.value
        if (!state.volumeKeyHijack) {
            return super.dispatchKeyEvent(event)
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (!hasMicPermission()) requestNeededPermissions()
                    VibeLinkService.instance?.handlePttDown(hasMicPermission())
                } else if (event.action == KeyEvent.ACTION_UP) {
                    VibeLinkService.instance?.handlePttUp(PttGestureBranch.NORMAL)
                }
                return true
            }
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    VibeLinkService.instance?.triggerAction(VibeAction.ENTER, false)
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun launchCameraCapture() {
        runCatching {
            val dir = File(cacheDir, "captures").apply { mkdirs() }
            val photoFile = File(dir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", photoFile)
            pendingCameraUri = uri
            takePictureLauncher.launch(uri)
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestBluetoothDiscoverable() {
        if (!hasBluetoothPermission()) {
            requestNeededPermissions()
            return
        }
        VibeLinkService.instance?.initBluetooth()
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
        }
        runCatching { discoverableLauncher.launch(intent) }
    }

    private fun requestNeededPermissions() {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            perms += Manifest.permission.BLUETOOTH_CONNECT
            perms += Manifest.permission.BLUETOOTH_SCAN
            perms += Manifest.permission.BLUETOOTH_ADVERTISE
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms += Manifest.permission.POST_NOTIFICATIONS
        }
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        } else if (hasBluetoothPermission()) {
            VibeLinkService.instance?.initBluetooth()
        }
    }

    private fun hasBluetoothPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun hasMicPermission(): Boolean {
        return ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
    }

    private fun applyKeepScreenOn(enabled: Boolean) {
        if (enabled) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
}
