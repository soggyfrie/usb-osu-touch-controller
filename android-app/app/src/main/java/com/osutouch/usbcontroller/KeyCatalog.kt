package com.osutouch.usbcontroller

/**
 * Keys offered in the settings pickers, each carrying its Windows virtual-key
 * (VK) code. The companion injects the key by scan code derived from the VK
 * code (see windows-companion/KeyInjector.cs), which is what DirectInput /
 * raw-input rhythm games such as osu! observe.
 *
 * Keep this list in sync with windows-companion/src/KeyMap.cs.
 */
object KeyCatalog {

    data class KeyOption(val label: String, val vkCode: Int)

    val VK_D = 0x44
    val VK_F = 0x46
    val VK_Z = 0x5A
    val VK_X = 0x58

    val OPTIONS: List<KeyOption> = buildList {
        for (c in 'A'..'Z') add(KeyOption(c.toString(), c.code))
        for (c in '0'..'9') add(KeyOption(c.toString(), c.code))
        add(KeyOption("Space", 0x20))
        add(KeyOption("Enter", 0x0D))
        add(KeyOption("Tab", 0x09))
        add(KeyOption("Escape", 0x1B))
        add(KeyOption("Left Shift", 0xA0))
        add(KeyOption("Right Shift", 0xA1))
        add(KeyOption("Left Ctrl", 0xA2))
        add(KeyOption("Right Ctrl", 0xA3))
        add(KeyOption("Left Alt", 0xA4))
        add(KeyOption("Right Alt", 0xA5))
        add(KeyOption("Left", 0x25))
        add(KeyOption("Up", 0x26))
        add(KeyOption("Right", 0x27))
        add(KeyOption("Down", 0x28))
        add(KeyOption("-", 0xBD))
        add(KeyOption("=", 0xBB))
        add(KeyOption("[", 0xDB))
        add(KeyOption("]", 0xDD))
        add(KeyOption(";", 0xBA))
        add(KeyOption("'", 0xDE))
        add(KeyOption("\\", 0xDC))
        add(KeyOption(",", 0xBC))
        add(KeyOption(".", 0xBE))
        add(KeyOption("/", 0xBF))
    }

    fun labelForVk(vkCode: Int): String =
        OPTIONS.firstOrNull { it.vkCode == vkCode }?.label ?: "VK_${vkCode.toString(16).uppercase()}"

    fun indexForVk(vkCode: Int): Int {
        val idx = OPTIONS.indexOfFirst { it.vkCode == vkCode }
        return if (idx >= 0) idx else OPTIONS.indexOfFirst { it.vkCode == VK_D }
    }
}
