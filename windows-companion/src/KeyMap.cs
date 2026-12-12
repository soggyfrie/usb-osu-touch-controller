// Keys offered in the companion's dropdowns and the phone's pickers, each
// carrying its Windows virtual-key (VK) code. Keep in sync with
// android-app/.../KeyCatalog.kt.

using System;
using System.Collections.Generic;

namespace UsbOsuTouchController
{
    public sealed class KeyOption
    {
        public readonly string Label;
        public readonly int VkCode;

        public KeyOption(string label, int vkCode)
        {
            Label = label;
            VkCode = vkCode;
        }

        public override string ToString()
        {
            return Label;
        }
    }

    public static class KeyMap
    {
        public const int VkD = 0x44;
        public const int VkF = 0x46;
        public const int VkZ = 0x5A;
        public const int VkX = 0x58;

        public static readonly List<KeyOption> Options = BuildOptions();

        private static List<KeyOption> BuildOptions()
        {
            List<KeyOption> list = new List<KeyOption>();
            for (char c = 'A'; c <= 'Z'; c++) list.Add(new KeyOption(c.ToString(), c));
            for (char c = '0'; c <= '9'; c++) list.Add(new KeyOption(c.ToString(), c));
            list.Add(new KeyOption("Space", 0x20));
            list.Add(new KeyOption("Enter", 0x0D));
            list.Add(new KeyOption("Tab", 0x09));
            list.Add(new KeyOption("Escape", 0x1B));
            list.Add(new KeyOption("Left Shift", 0xA0));
            list.Add(new KeyOption("Right Shift", 0xA1));
            list.Add(new KeyOption("Left Ctrl", 0xA2));
            list.Add(new KeyOption("Right Ctrl", 0xA3));
            list.Add(new KeyOption("Left Alt", 0xA4));
            list.Add(new KeyOption("Right Alt", 0xA5));
            list.Add(new KeyOption("Left", 0x25));
            list.Add(new KeyOption("Up", 0x26));
            list.Add(new KeyOption("Right", 0x27));
            list.Add(new KeyOption("Down", 0x28));
            list.Add(new KeyOption("-", 0xBD));
            list.Add(new KeyOption("=", 0xBB));
            list.Add(new KeyOption("[", 0xDB));
            list.Add(new KeyOption("]", 0xDD));
            list.Add(new KeyOption(";", 0xBA));
            list.Add(new KeyOption("'", 0xDE));
            list.Add(new KeyOption("\\", 0xDC));
            list.Add(new KeyOption(",", 0xBC));
            list.Add(new KeyOption(".", 0xBE));
            list.Add(new KeyOption("/", 0xBF));
            return list;
        }

        public static string LabelForVk(int vkCode)
        {
            foreach (KeyOption opt in Options)
            {
                if (opt.VkCode == vkCode) return opt.Label;
            }
            return "VK_" + vkCode.ToString("X2");
        }

        public static int IndexForVk(int vkCode)
        {
            for (int i = 0; i < Options.Count; i++)
            {
                if (Options[i].VkCode == vkCode) return i;
            }
            return IndexForVk(VkD);
        }

        public static int VkForLabel(string label)
        {
            foreach (KeyOption opt in Options)
            {
                if (opt.Label == label) return opt.VkCode;
            }
            return VkD;
        }
    }
}
