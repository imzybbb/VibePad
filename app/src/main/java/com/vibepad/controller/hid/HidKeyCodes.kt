package com.vibepad.controller.hid

import com.vibepad.controller.model.IdePreset
import com.vibepad.controller.model.TerminalAction
import com.vibepad.controller.model.VibeAction

object HidKeyCodes {
    const val MOD_NONE: Byte = 0x00
    const val MOD_LEFT_CTRL: Byte = 0x01
    const val MOD_LEFT_SHIFT: Byte = 0x02
    const val MOD_LEFT_ALT: Byte = 0x04
    const val MOD_LEFT_GUI: Byte = 0x08
    val MOD_CTRL_SHIFT: Byte = (MOD_LEFT_CTRL.toInt() or MOD_LEFT_SHIFT.toInt()).toByte()

    // Standard USB HID Usage IDs (Page 0x07)
    const val KEY_NONE: Byte = 0x00
    const val KEY_A: Byte = 0x04
    const val KEY_C: Byte = 0x06
    const val KEY_D: Byte = 0x07
    const val KEY_H: Byte = 0x0B
    const val KEY_K: Byte = 0x0E
    const val KEY_L: Byte = 0x0F
    const val KEY_M: Byte = 0x10
    const val KEY_N: Byte = 0x11
    const val KEY_O: Byte = 0x12
    const val KEY_X: Byte = 0x1B
    const val KEY_ENTER: Byte = 0x28
    const val KEY_ESC: Byte = 0x29
    const val KEY_BACKSPACE: Byte = 0x2A
    const val KEY_TAB: Byte = 0x2B
    const val KEY_SPACE: Byte = 0x2C
    const val KEY_BACKSLASH: Byte = 0x31
    const val KEY_RIGHT_ARROW: Byte = 0x4F
    const val KEY_LEFT_ARROW: Byte = 0x50
    const val KEY_UP_ARROW: Byte = 0x52
    const val KEY_F13: Byte = 0x68

    private val NUMPAD_DIGITS = byteArrayOf(
        0x62.toByte(), // KP 0
        0x59.toByte(), // KP 1
        0x5A.toByte(), // KP 2
        0x5B.toByte(), // KP 3
        0x5C.toByte(), // KP 4
        0x5D.toByte(), // KP 5
        0x5E.toByte(), // KP 6
        0x5F.toByte(), // KP 7
        0x60.toByte(), // KP 8
        0x61.toByte()  // KP 9
    )

    val COMPOSITE_REPORT_DESCRIPTOR = byteArrayOf(
        // Report ID 1: Keyboard
        0x05.toByte(), 0x01.toByte(),
        0x09.toByte(), 0x06.toByte(),
        0xA1.toByte(), 0x01.toByte(),
        0x85.toByte(), 0x01.toByte(),
        0x05.toByte(), 0x07.toByte(),
        0x19.toByte(), 0xE0.toByte(),
        0x29.toByte(), 0xE7.toByte(),
        0x15.toByte(), 0x00.toByte(),
        0x25.toByte(), 0x01.toByte(),
        0x75.toByte(), 0x01.toByte(),
        0x95.toByte(), 0x08.toByte(),
        0x81.toByte(), 0x02.toByte(),
        0x95.toByte(), 0x01.toByte(),
        0x75.toByte(), 0x08.toByte(),
        0x81.toByte(), 0x01.toByte(),
        0x95.toByte(), 0x06.toByte(),
        0x75.toByte(), 0x08.toByte(),
        0x15.toByte(), 0x00.toByte(),
        0x25.toByte(), 0x73.toByte(),
        0x05.toByte(), 0x07.toByte(),
        0x19.toByte(), 0x00.toByte(),
        0x29.toByte(), 0x73.toByte(),
        0x81.toByte(), 0x00.toByte(),
        0xC0.toByte(),

        // Report ID 2: Mouse with Vertical Wheel
        0x05.toByte(), 0x01.toByte(),
        0x09.toByte(), 0x02.toByte(),
        0xA1.toByte(), 0x01.toByte(),
        0x85.toByte(), 0x02.toByte(),
        0x09.toByte(), 0x01.toByte(),
        0xA1.toByte(), 0x00.toByte(),
        0x05.toByte(), 0x09.toByte(),
        0x19.toByte(), 0x01.toByte(),
        0x29.toByte(), 0x03.toByte(),
        0x15.toByte(), 0x00.toByte(),
        0x25.toByte(), 0x01.toByte(),
        0x95.toByte(), 0x03.toByte(),
        0x75.toByte(), 0x01.toByte(),
        0x81.toByte(), 0x02.toByte(),
        0x95.toByte(), 0x01.toByte(),
        0x75.toByte(), 0x05.toByte(),
        0x81.toByte(), 0x01.toByte(),
        0x05.toByte(), 0x01.toByte(),
        0x09.toByte(), 0x30.toByte(),
        0x09.toByte(), 0x31.toByte(),
        0x09.toByte(), 0x38.toByte(),
        0x15.toByte(), 0x81.toByte(),
        0x25.toByte(), 0x7F.toByte(),
        0x75.toByte(), 0x08.toByte(),
        0x95.toByte(), 0x03.toByte(),
        0x81.toByte(), 0x06.toByte(),
        0xC0.toByte(),
        0xC0.toByte()
    )

    fun mapActionSequence(action: VibeAction, preset: IdePreset): List<Pair<Byte, Byte>> {
        return when (action) {
            VibeAction.BACKSPACE -> listOf(MOD_NONE to KEY_BACKSPACE)
            VibeAction.SPACE -> listOf(MOD_NONE to KEY_SPACE)
            // Standalone Left Shift tap toggles Microsoft Pinyin CN/EN mode
            VibeAction.TOGGLE_CN_EN -> listOf(MOD_LEFT_SHIFT to KEY_NONE)
            VibeAction.ENTER -> listOf(MOD_NONE to KEY_ENTER)
            VibeAction.NEW_LINE -> listOf(MOD_LEFT_SHIFT to KEY_ENTER)
            VibeAction.ACCEPT -> when (preset) {
                IdePreset.VSCODE -> listOf(MOD_NONE to KEY_TAB)
                else -> listOf(MOD_LEFT_CTRL to KEY_ENTER)
            }
            VibeAction.REJECT -> listOf(MOD_NONE to KEY_ESC)
            VibeAction.FOCUS -> when (preset) {
                IdePreset.CHAT_APP -> listOf(MOD_LEFT_SHIFT to KEY_ESC)
                else -> listOf(MOD_LEFT_CTRL to KEY_L)
            }
            VibeAction.NEW_CHAT -> when (preset) {
                IdePreset.CHAT_APP -> listOf(MOD_CTRL_SHIFT to KEY_O)
                IdePreset.ANTIGRAVITY -> listOf(MOD_CTRL_SHIFT to KEY_L)
                IdePreset.CURSOR, IdePreset.VSCODE -> listOf(MOD_LEFT_CTRL to KEY_N)
            }
            VibeAction.SWITCH_MODEL -> listOf(MOD_CTRL_SHIFT to KEY_M)
            VibeAction.OPEN_AGENT -> listOf(MOD_CTRL_SHIFT to KEY_X)
            VibeAction.TOGGLE_SIDEBAR -> listOf(MOD_LEFT_CTRL to KEY_BACKSLASH)
            VibeAction.VOICE_TOGGLE -> listOf(MOD_CTRL_SHIFT to KEY_D)
            VibeAction.CLEAR_INPUT -> listOf(MOD_LEFT_CTRL to KEY_A, MOD_NONE to KEY_BACKSPACE)
        }
    }


    fun mapTerminalSequence(action: TerminalAction): List<Pair<Byte, Byte>> {
        return when (action) {
            TerminalAction.CTRL_C -> listOf(MOD_LEFT_CTRL to KEY_C)
            TerminalAction.RERUN_LAST -> listOf(MOD_NONE to KEY_UP_ARROW, MOD_NONE to KEY_ENTER)
            TerminalAction.CLEAR -> listOf(MOD_LEFT_CTRL to KEY_L)
            TerminalAction.TAB_COMPLETE -> listOf(MOD_NONE to KEY_TAB)
            TerminalAction.GIT_STATUS, TerminalAction.GIT_DIFF -> emptyList()
        }
    }

    fun numpadKeyForDigit(digit: Int): Byte? {
        return if (digit in 0..9) NUMPAD_DIGITS[digit] else null
    }

    fun mapAsciiChar(ch: Char): Pair<Byte, Byte>? {
        return when (ch) {
            in 'a'..'z' -> MOD_NONE to (0x04 + (ch - 'a')).toByte()
            in 'A'..'Z' -> MOD_LEFT_SHIFT to (0x04 + (ch - 'A')).toByte()
            in '1'..'9' -> MOD_NONE to (0x1E + (ch - '1')).toByte()
            '0' -> MOD_NONE to 0x27.toByte()
            ' ' -> MOD_NONE to KEY_SPACE
            '\n' -> MOD_NONE to KEY_ENTER
            '\t' -> MOD_NONE to KEY_TAB
            '-' -> MOD_NONE to 0x2D.toByte()
            '_' -> MOD_LEFT_SHIFT to 0x2D.toByte()
            '=' -> MOD_NONE to 0x2E.toByte()
            '+' -> MOD_LEFT_SHIFT to 0x2E.toByte()
            '[' -> MOD_NONE to 0x2F.toByte()
            '{' -> MOD_LEFT_SHIFT to 0x2F.toByte()
            ']' -> MOD_NONE to 0x30.toByte()
            '}' -> MOD_LEFT_SHIFT to 0x30.toByte()
            '\\' -> MOD_NONE to 0x31.toByte()
            '|' -> MOD_LEFT_SHIFT to 0x31.toByte()
            ';' -> MOD_NONE to 0x33.toByte()
            ':' -> MOD_LEFT_SHIFT to 0x33.toByte()
            '\'' -> MOD_NONE to 0x34.toByte()
            '"' -> MOD_LEFT_SHIFT to 0x34.toByte()
            '`' -> MOD_NONE to 0x35.toByte()
            '~' -> MOD_LEFT_SHIFT to 0x35.toByte()
            ',' -> MOD_NONE to 0x36.toByte()
            '<' -> MOD_LEFT_SHIFT to 0x36.toByte()
            '.' -> MOD_NONE to 0x37.toByte()
            '>' -> MOD_LEFT_SHIFT to 0x37.toByte()
            '/' -> MOD_NONE to 0x38.toByte()
            '?' -> MOD_LEFT_SHIFT to 0x38.toByte()
            '!' -> MOD_LEFT_SHIFT to 0x1E.toByte()
            '@' -> MOD_LEFT_SHIFT to 0x1F.toByte()
            '#' -> MOD_LEFT_SHIFT to 0x20.toByte()
            '$' -> MOD_LEFT_SHIFT to 0x21.toByte()
            '%' -> MOD_LEFT_SHIFT to 0x22.toByte()
            '^' -> MOD_LEFT_SHIFT to 0x23.toByte()
            '&' -> MOD_LEFT_SHIFT to 0x24.toByte()
            '*' -> MOD_LEFT_SHIFT to 0x25.toByte()
            '(' -> MOD_LEFT_SHIFT to 0x26.toByte()
            ')' -> MOD_LEFT_SHIFT to 0x27.toByte()
            else -> null
        }
    }
}
