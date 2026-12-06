package com.imzyy.kosmikturbox

import android.view.KeyEvent

/** Peta nama tombol PC -> keycode Android. Dipakai PC KEYS (Shizuku) dan jembatan keyboard fisik. */
object KeyMap {
    private val names: Map<String, Int> = HashMap<String, Int>().apply {
        fun reg(code: Int, vararg n: String) { n.forEach { this[it] = code } }
        reg(KeyEvent.KEYCODE_SPACE, "SPACE", "SPC")
        reg(KeyEvent.KEYCODE_ENTER, "ENTER", "RETURN")
        reg(KeyEvent.KEYCODE_ESCAPE, "ESC", "ESCAPE")
        reg(KeyEvent.KEYCODE_TAB, "TAB")
        reg(KeyEvent.KEYCODE_SHIFT_LEFT, "SHIFT", "LSHIFT", "SHIFT_L")
        reg(KeyEvent.KEYCODE_SHIFT_RIGHT, "RSHIFT", "SHIFT_R")
        reg(KeyEvent.KEYCODE_CTRL_LEFT, "CTRL", "CONTROL", "LCTRL", "CTRL_L")
        reg(KeyEvent.KEYCODE_CTRL_RIGHT, "RCTRL", "CTRL_R")
        reg(KeyEvent.KEYCODE_ALT_LEFT, "ALT", "LALT", "ALT_L")
        reg(KeyEvent.KEYCODE_ALT_RIGHT, "RALT", "ALT_R")
        reg(KeyEvent.KEYCODE_CAPS_LOCK, "CAPS", "CAPSLOCK")
        reg(KeyEvent.KEYCODE_META_LEFT, "WIN", "META", "LWIN")
        reg(KeyEvent.KEYCODE_META_RIGHT, "RWIN")
        reg(KeyEvent.KEYCODE_MENU, "MENU")
        reg(KeyEvent.KEYCODE_BACK, "BACK")
        reg(KeyEvent.KEYCODE_HOME, "ANDROID_HOME")
        reg(KeyEvent.KEYCODE_DPAD_UP, "UP", "ARROWUP")
        reg(KeyEvent.KEYCODE_DPAD_DOWN, "DOWN", "ARROWDOWN")
        reg(KeyEvent.KEYCODE_DPAD_LEFT, "LEFT", "ARROWLEFT")
        reg(KeyEvent.KEYCODE_DPAD_RIGHT, "RIGHT", "ARROWRIGHT")
        reg(KeyEvent.KEYCODE_DEL, "BACKSPACE")
        reg(KeyEvent.KEYCODE_FORWARD_DEL, "DELETE", "DEL")
        reg(KeyEvent.KEYCODE_MOVE_HOME, "HOME")
        reg(KeyEvent.KEYCODE_MOVE_END, "END")
        reg(KeyEvent.KEYCODE_INSERT, "INSERT", "INS")
        reg(KeyEvent.KEYCODE_PAGE_UP, "PAGEUP", "PGUP")
        reg(KeyEvent.KEYCODE_PAGE_DOWN, "PAGEDOWN", "PGDN")
        for (i in 1..12) reg(KeyEvent.KEYCODE_F1 + i - 1, "F$i")
        // Tanda baca (nama atau karakter langsung)
        reg(KeyEvent.KEYCODE_COMMA, "COMMA", ",")
        reg(KeyEvent.KEYCODE_PERIOD, "PERIOD", "DOT", ".")
        reg(KeyEvent.KEYCODE_SLASH, "SLASH", "/")
        reg(KeyEvent.KEYCODE_BACKSLASH, "BACKSLASH", "\\")
        reg(KeyEvent.KEYCODE_SEMICOLON, "SEMICOLON", ";")
        reg(KeyEvent.KEYCODE_APOSTROPHE, "APOSTROPHE", "'")
        reg(KeyEvent.KEYCODE_LEFT_BRACKET, "LBRACKET", "[")
        reg(KeyEvent.KEYCODE_RIGHT_BRACKET, "RBRACKET", "]")
        reg(KeyEvent.KEYCODE_GRAVE, "GRAVE", "TILDE", "`")
        reg(KeyEvent.KEYCODE_MINUS, "MINUS", "-")
        reg(KeyEvent.KEYCODE_EQUALS, "EQUALS", "=")
        reg(KeyEvent.KEYCODE_PLUS, "PLUS")
        // Numpad
        for (i in 0..9) reg(KeyEvent.KEYCODE_NUMPAD_0 + i, "NUM$i", "NUMPAD$i")
        reg(KeyEvent.KEYCODE_NUM_LOCK, "NUMLOCK")
        reg(KeyEvent.KEYCODE_NUMPAD_DIVIDE, "NUMDIV")
        reg(KeyEvent.KEYCODE_NUMPAD_MULTIPLY, "NUMMUL")
        reg(KeyEvent.KEYCODE_NUMPAD_SUBTRACT, "NUMSUB")
        reg(KeyEvent.KEYCODE_NUMPAD_ADD, "NUMADD")
        reg(KeyEvent.KEYCODE_NUMPAD_DOT, "NUMDOT")
        reg(KeyEvent.KEYCODE_NUMPAD_ENTER, "NUMENTER")
        // Gamepad
        reg(KeyEvent.KEYCODE_BUTTON_A, "GAMEPAD_A")
        reg(KeyEvent.KEYCODE_BUTTON_B, "GAMEPAD_B")
        reg(KeyEvent.KEYCODE_BUTTON_X, "GAMEPAD_X")
        reg(KeyEvent.KEYCODE_BUTTON_Y, "GAMEPAD_Y")
        reg(KeyEvent.KEYCODE_BUTTON_L1, "GAMEPAD_L1")
        reg(KeyEvent.KEYCODE_BUTTON_R1, "GAMEPAD_R1")
        reg(KeyEvent.KEYCODE_BUTTON_L2, "GAMEPAD_L2")
        reg(KeyEvent.KEYCODE_BUTTON_R2, "GAMEPAD_R2")
        reg(KeyEvent.KEYCODE_BUTTON_START, "GAMEPAD_START")
        reg(KeyEvent.KEYCODE_BUTTON_SELECT, "GAMEPAD_SELECT")
    }

    fun code(token: String): Int? {
        val t = token.trim().uppercase()
        names[t]?.let { return it }
        if (t.length == 1 && t[0] in 'A'..'Z') return KeyEvent.KEYCODE_A + (t[0] - 'A')
        if (t.length == 1 && t[0] in '0'..'9') return KeyEvent.KEYCODE_0 + (t[0] - '0')
        return null
    }

    /** Keycode fisik yang boleh dianggap sama (mis. Shift kiri/kanan, Enter utama/numpad). */
    fun matches(specCode: Int, physical: Int): Boolean {
        if (specCode == physical) return true
        return when (specCode) {
            KeyEvent.KEYCODE_SHIFT_LEFT -> physical == KeyEvent.KEYCODE_SHIFT_RIGHT
            KeyEvent.KEYCODE_CTRL_LEFT -> physical == KeyEvent.KEYCODE_CTRL_RIGHT
            KeyEvent.KEYCODE_ALT_LEFT -> physical == KeyEvent.KEYCODE_ALT_RIGHT
            KeyEvent.KEYCODE_ENTER -> physical == KeyEvent.KEYCODE_NUMPAD_ENTER
            else -> false
        }
    }
}
