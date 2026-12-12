// Converts slot DOWN/UP events into real Windows keyboard events.
//
// Injection uses SendInput with a hardware scan code derived from the VK code
// via MapVirtualKeyEx (en-US layout). Scan-code injection is what games using
// DirectInput or raw input (osu! included) reliably observe, regardless of the
// active keyboard layout: a "D" binding always means the physical D position.
// A virtual-key mode is available as a fallback for ordinary desktop apps.
//
// No administrator rights are needed as long as the target game runs at the
// same integrity level. If osu! is launched elevated, Windows UIPI will block
// injection from this (non-elevated) companion; run osu! non-elevated.

using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;

namespace UsbOsuTouchController
{
    public sealed class KeyInjector
    {
        private const uint INPUT_KEYBOARD = 1;
        private const uint KEYEVENTF_EXTENDEDKEY = 0x0001;
        private const uint KEYEVENTF_KEYUP = 0x0002;
        private const uint KEYEVENTF_SCANCODE = 0x0008;
        private const uint MAPVK_VK_TO_VSC_EX = 4;

        // en-US keyboard layout id (LANGID 0x409). Position-based mapping:
        // VK_D -> scan code 0x20 on every layout.
        private static readonly IntPtr EnUsLayout = new IntPtr(0x4090409);

        private readonly object gate = new object();
        private readonly int[] slotVk = new int[] { KeyMap.VkD, KeyMap.VkF };
        private readonly bool[] slotDown = new bool[] { false, false };

        // Reference count per VK code, so binding both slots to the same key
        // (e.g. D/D custom) presses once and releases only after both fingers lift.
        private readonly Dictionary<int, int> vkRefCount = new Dictionary<int, int>();

        /// <summary>True: inject scan codes (game mode). False: inject VK codes.</summary>
        public bool UseScanCode { get; set; }

        public KeyInjector()
        {
            UseScanCode = true;
        }

        public int GetVkForSlot(int slot)
        {
            lock (gate) { return slotVk[slot]; }
        }

        /// <summary>
        /// Changes bindings. If a slot is currently held, its old key is
        /// released and the new key pressed, so bindings can never stick.
        /// </summary>
        public void SetBindings(int vk0, int vk1)
        {
            lock (gate)
            {
                int[] newVk = new int[] { vk0, vk1 };
                for (int slot = 0; slot < 2; slot++)
                {
                    if (slotDown[slot] && slotVk[slot] != newVk[slot])
                    {
                        ReleaseVkLocked(slotVk[slot]);
                        slotVk[slot] = newVk[slot];
                        PressVkLocked(slotVk[slot]);
                    }
                    else
                    {
                        slotVk[slot] = newVk[slot];
                    }
                }
            }
        }

        /// <returns>true if a key event was actually sent to Windows.</returns>
        public bool PressSlot(int slot)
        {
            lock (gate)
            {
                if (slot < 0 || slot > 1 || slotDown[slot]) return false;
                slotDown[slot] = true;
                return PressVkLocked(slotVk[slot]);
            }
        }

        /// <returns>true if a key event was actually sent to Windows.</returns>
        public bool ReleaseSlot(int slot)
        {
            lock (gate)
            {
                if (slot < 0 || slot > 1 || !slotDown[slot]) return false;
                slotDown[slot] = false;
                return ReleaseVkLocked(slotVk[slot]);
            }
        }

        /// <summary>Releases every held key. Safe to call on any thread, any time.</summary>
        public void ReleaseAll()
        {
            lock (gate)
            {
                for (int slot = 0; slot < 2; slot++)
                {
                    if (slotDown[slot])
                    {
                        slotDown[slot] = false;
                        ReleaseVkLocked(slotVk[slot]);
                    }
                }
                // Belt and braces: clear any refcount drift.
                List<int> stuck = new List<int>(vkRefCount.Keys);
                foreach (int vk in stuck)
                {
                    SendKey(vk, true);
                }
                vkRefCount.Clear();
            }
        }

        public bool IsSlotDown(int slot)
        {
            lock (gate) { return slot > -1 && slot < 2 && slotDown[slot]; }
        }

        // ---- internals (call with gate held) ----

        private bool PressVkLocked(int vk)
        {
            int count;
            vkRefCount.TryGetValue(vk, out count);
            vkRefCount[vk] = count + 1;
            if (count > 0) return false; // already down via the other slot
            return SendKey(vk, false);
        }

        private bool ReleaseVkLocked(int vk)
        {
            int count;
            if (!vkRefCount.TryGetValue(vk, out count) || count <= 0)
            {
                vkRefCount.Remove(vk);
                return false;
            }
            if (count > 1)
            {
                vkRefCount[vk] = count - 1;
                return false; // other slot still holds it
            }
            vkRefCount.Remove(vk);
            return SendKey(vk, true);
        }

        private bool SendKey(int vk, bool keyUp)
        {
            INPUT input = new INPUT();
            input.type = INPUT_KEYBOARD;
            input.u.ki.wVk = 0;
            input.u.ki.wScan = 0;
            input.u.ki.time = 0;
            input.u.ki.dwExtraInfo = UIntPtr.Zero;

            uint flags = 0;
            if (UseScanCode)
            {
                uint scan = MapVirtualKeyEx((uint)vk, MAPVK_VK_TO_VSC_EX, EnUsLayout);
                if (scan == 0)
                {
                    // No scan code for this VK: fall back to the VK itself.
                    input.u.ki.wVk = (ushort)vk;
                }
                else
                {
                    input.u.ki.wScan = (ushort)(scan & 0xFF);
                    if (scan > 0xFF) flags |= KEYEVENTF_EXTENDEDKEY; // e.g. arrows
                    flags |= KEYEVENTF_SCANCODE;
                }
            }
            else
            {
                input.u.ki.wVk = (ushort)vk;
            }

            if (keyUp) flags |= KEYEVENTF_KEYUP;
            input.u.ki.dwFlags = flags;

            uint sent = SendInput(1, new INPUT[] { input }, Marshal.SizeOf(typeof(INPUT)));
            return sent == 1;
        }

        /// <summary>Scan code for a VK (used in log messages and diagnostics).</summary>
        public static int ScanCodeForVk(int vk)
        {
            return (int)MapVirtualKeyEx((uint)vk, MAPVK_VK_TO_VSC_EX, EnUsLayout);
        }

        // ---- Win32 ----

        [DllImport("user32.dll", SetLastError = true)]
        private static extern uint SendInput(uint nInputs, INPUT[] pInputs, int cbSize);

        [DllImport("user32.dll")]
        private static extern uint MapVirtualKeyEx(uint uCode, uint uMapType, IntPtr hkl);

        [StructLayout(LayoutKind.Sequential)]
        private struct INPUT
        {
            public uint type;
            public InputUnion u;
        }

        [StructLayout(LayoutKind.Explicit)]
        private struct InputUnion
        {
            [FieldOffset(0)]
            public MOUSEINPUT mi;

            [FieldOffset(0)]
            public KEYBDINPUT ki;

            [FieldOffset(0)]
            public HARDWAREINPUT hi;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct MOUSEINPUT
        {
            public int dx;
            public int dy;
            public uint mouseData;
            public uint dwFlags;
            public uint time;
            public UIntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct KEYBDINPUT
        {
            public ushort wVk;
            public ushort wScan;
            public uint dwFlags;
            public uint time;
            public UIntPtr dwExtraInfo;
        }

        [StructLayout(LayoutKind.Sequential)]
        private struct HARDWAREINPUT
        {
            public uint uMsg;
            public ushort wParamL;
            public ushort wParamH;
        }
    }
}
