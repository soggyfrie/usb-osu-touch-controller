// Test-only tool (not part of the shipped companion): installs a low-level
// keyboard hook and appends every key transition it observes to
// keyhook-checker.log next to the exe. Used to prove, from a separate process,
// that the companion's SendInput injection really reaches other Windows apps
// as physical-position (scan-code) key events.
//
// Build:  csc /target:winexe tools\KeyHookChecker.cs   (or see tools\run-companion-tests.ps1)
// Run it, focus any app, run the phone simulator, then inspect the log.
// Stop with Ctrl+C in its console window -- run it from a console so it has one:
// build as exe (not winexe) for console use, or just kill the process.

using System;
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Windows.Forms;

namespace KeyHookChecker
{
    internal static class Program
    {
        private static IntPtr hookId = IntPtr.Zero;
        private static LowLevelKeyboardProc proc;
        private static string logPath;

        private delegate IntPtr LowLevelKeyboardProc(int nCode, IntPtr wParam, IntPtr lParam);

        private const int WH_KEYBOARD_LL = 13;
        private const int WM_KEYDOWN = 0x0100;
        private const int WM_KEYUP = 0x0101;
        private const int WM_SYSKEYDOWN = 0x0104;
        private const int WM_SYSKEYUP = 0x0105;

        [STAThread]
        private static void Main()
        {
            logPath = Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "keyhook-checker.log");
            proc = HookCallback;
            hookId = SetHook(proc);
            File.AppendAllText(logPath,
                DateTime.Now.ToString("HH:mm:ss.fff") + "  hook installed, pid=" + Process.GetCurrentProcess().Id + Environment.NewLine);

            Application.Run(new Form()); // message pump for the hook; window is minimal/offscreen-ish
        }

        private static IntPtr SetHook(LowLevelKeyboardProc callback)
        {
            using (Process curProcess = Process.GetCurrentProcess())
            using (ProcessModule curModule = curProcess.MainModule)
            {
                return SetWindowsHookEx(WH_KEYBOARD_LL, callback,
                    GetModuleHandle(curModule.ModuleName), 0);
            }
        }

        private static IntPtr HookCallback(int nCode, IntPtr wParam, IntPtr lParam)
        {
            if (nCode >= 0)
            {
                int vk = Marshal.ReadInt32(lParam);
                int scan = Marshal.ReadInt32(lParam, 4);
                int flags = Marshal.ReadInt32(lParam, 8);
                bool isUp = wParam == (IntPtr)WM_KEYUP || wParam == (IntPtr)WM_SYSKEYUP;
                bool isDown = wParam == (IntPtr)WM_KEYDOWN || wParam == (IntPtr)WM_SYSKEYDOWN;
                if (isDown || isUp)
                {
                    string line = DateTime.Now.ToString("HH:mm:ss.fff")
                        + "  " + (isUp ? "UP  " : "DOWN")
                        + " vk=0x" + vk.ToString("X2")
                        + " char=" + VkToChar(vk)
                        + " scan=0x" + scan.ToString("X2")
                        + " flags=0x" + flags.ToString("X")
                        + " injected=" + ((flags & 0x10) != 0)
                        + Environment.NewLine;
                    try { File.AppendAllText(logPath, line); } catch (Exception) { }
                }
            }
            return CallNextHookEx(hookId, nCode, wParam, lParam);
        }

        private static string VkToChar(int vk)
        {
            if (vk >= 'A' && vk <= 'Z') return ((char)vk).ToString();
            if (vk >= '0' && vk <= '9') return ((char)vk).ToString();
            if (vk == 0x20) return "SPACE";
            return "?";
        }

        [DllImport("user32.dll", SetLastError = true)]
        private static extern IntPtr SetWindowsHookEx(int idHook, LowLevelKeyboardProc lpfn, IntPtr hMod, uint dwThreadId);

        [DllImport("user32.dll", SetLastError = true)]
        [return: MarshalAs(UnmanagedType.Bool)]
        private static extern bool UnhookWindowsHookEx(IntPtr hhk);

        [DllImport("user32.dll", SetLastError = true)]
        private static extern IntPtr CallNextHookEx(IntPtr hhk, int nCode, IntPtr wParam, IntPtr lParam);

        [DllImport("kernel32.dll", CharSet = CharSet.Auto, SetLastError = true)]
        private static extern IntPtr GetModuleHandle(string lpModuleName);
    }
}
