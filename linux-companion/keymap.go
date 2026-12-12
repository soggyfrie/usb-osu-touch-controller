package main

import "fmt"

// Windows virtual-key code -> Linux input event code (KEY_* from
// linux/input-event-codes.h). Keep the VK side in sync with
// windows-companion/src/KeyMap.cs and android KeyCatalog.kt.
var vkToLinux = map[int]int{}

func init() {
	// Letters: KEY_A..KEY_Z are not contiguous in the Linux table.
	letters := map[byte]int{
		'A': 30, 'B': 48, 'C': 46, 'D': 32, 'E': 18, 'F': 33, 'G': 34,
		'H': 35, 'I': 23, 'J': 36, 'K': 37, 'L': 38, 'M': 50, 'N': 49,
		'O': 24, 'P': 25, 'Q': 16, 'R': 19, 'S': 31, 'T': 20, 'U': 22,
		'V': 47, 'W': 17, 'X': 45, 'Y': 21, 'Z': 44,
	}
	for c, code := range letters {
		vkToLinux[int(c)] = code
	}
	// Digits '1'..'9' -> KEY_1..KEY_9 (2..10), '0' -> KEY_0 (11)
	for d := byte('1'); d <= '9'; d++ {
		vkToLinux[int(d)] = int(d-'1') + 2
	}
	vkToLinux['0'] = 11

	vkToLinux[0x20] = 57  // Space        KEY_SPACE
	vkToLinux[0x0D] = 28  // Enter        KEY_ENTER
	vkToLinux[0x09] = 15  // Tab          KEY_TAB
	vkToLinux[0x1B] = 1   // Escape       KEY_ESC
	vkToLinux[0xA0] = 42  // Left Shift   KEY_LEFTSHIFT
	vkToLinux[0xA1] = 54  // Right Shift  KEY_RIGHTSHIFT
	vkToLinux[0xA2] = 29  // Left Ctrl    KEY_LEFTCTRL
	vkToLinux[0xA3] = 97  // Right Ctrl   KEY_RIGHTCTRL
	vkToLinux[0xA4] = 56  // Left Alt     KEY_LEFTALT
	vkToLinux[0xA5] = 100 // Right Alt    KEY_RIGHTALT
	vkToLinux[0x25] = 105 // Left         KEY_LEFT
	vkToLinux[0x26] = 103 // Up           KEY_UP
	vkToLinux[0x27] = 106 // Right        KEY_RIGHT
	vkToLinux[0x28] = 108 // Down         KEY_DOWN
	vkToLinux[0xBD] = 12  // -            KEY_MINUS
	vkToLinux[0xBB] = 13  // =            KEY_EQUAL
	vkToLinux[0xDB] = 26  // [            KEY_LEFTBRACE
	vkToLinux[0xDD] = 27  // ]            KEY_RIGHTBRACE
	vkToLinux[0xBA] = 39  // ;            KEY_SEMICOLON
	vkToLinux[0xDE] = 40  // '            KEY_APOSTROPHE
	vkToLinux[0xDC] = 43  // \            KEY_BACKSLASH
	vkToLinux[0xBC] = 51  // ,            KEY_COMMA
	vkToLinux[0xBE] = 52  // .            KEY_DOT
	vkToLinux[0xBF] = 53  // /            KEY_SLASH
}

func LinuxKeycodeForVk(vk int) int {
	if code, ok := vkToLinux[vk]; ok {
		return code
	}
	return 0
}

func AllLinuxKeycodes() []int {
	seen := map[int]bool{}
	var out []int
	for _, code := range vkToLinux {
		if !seen[code] {
			seen[code] = true
			out = append(out, code)
		}
	}
	return out
}

func LabelForVk(vk int) string {
	if vk >= 'A' && vk <= 'Z' || vk >= '0' && vk <= '9' {
		return string(rune(vk))
	}
	switch vk {
	case 0x20:
		return "Space"
	case 0x0D:
		return "Enter"
	case 0x09:
		return "Tab"
	case 0x1B:
		return "Escape"
	case 0xA0:
		return "Left Shift"
	case 0xA1:
		return "Right Shift"
	case 0xA2:
		return "Left Ctrl"
	case 0xA3:
		return "Right Ctrl"
	case 0xA4:
		return "Left Alt"
	case 0xA5:
		return "Right Alt"
	case 0x25:
		return "Left"
	case 0x26:
		return "Up"
	case 0x27:
		return "Right"
	case 0x28:
		return "Down"
	default:
		return fmt.Sprintf("VK_%02X", vk)
	}
}
