// Finds adb.exe and drives `adb reverse`, the piece that makes the phone's
// loopback port reachable over the physical USB cable:
//
//     adb reverse tcp:27183 tcp:27183
//
// After this, the phone connecting to 127.0.0.1:27183 (itself) is forwarded by
// adbd through USB to this companion listening on the PC's 127.0.0.1:27183.
// No Wi-Fi, Bluetooth or LAN traffic is involved at any point.

using System;
using System.Diagnostics;
using System.IO;

namespace UsbOsuTouchController
{
    public static class AdbHelper
    {
        /// <summary>Best-effort search for adb.exe. Falls back to plain "adb.exe" (PATH).</summary>
        public static string FindAdb()
        {
            string[] candidates = new string[]
            {
                Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "adb.exe"),
                CombinedEnv("ANDROID_HOME", "platform-tools", "adb.exe"),
                CombinedEnv("ANDROID_SDK_ROOT", "platform-tools", "adb.exe"),
                Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),
                    "Android", "Sdk", "platform-tools", "adb.exe"),
                Path.Combine(
                    Environment.GetFolderPath(Environment.SpecialFolder.UserProfile),
                    "AppData", "Local", "Android", "Sdk", "platform-tools", "adb.exe"),
            };

            foreach (string candidate in candidates)
            {
                if (!string.IsNullOrEmpty(candidate) && File.Exists(candidate))
                {
                    return candidate;
                }
            }
            return "adb.exe";
        }

        private static string CombinedEnv(string envName, string a, string b)
        {
            string root = Environment.GetEnvironmentVariable(envName);
            if (string.IsNullOrEmpty(root)) return null;
            return Path.Combine(root, a, b);
        }

        public sealed class AdbResult
        {
            public int ExitCode;
            public string Output;
        }

        public static AdbResult Run(string arguments)
        {
            AdbResult result = new AdbResult();
            try
            {
                ProcessStartInfo psi = new ProcessStartInfo();
                psi.FileName = FindAdb();
                psi.Arguments = arguments;
                psi.UseShellExecute = false;
                psi.RedirectStandardOutput = true;
                psi.RedirectStandardError = true;
                psi.CreateNoWindow = true;

                using (Process process = Process.Start(psi))
                {
                    // adb's output here (devices list, reverse ack) is a few
                    // hundred bytes, far below the pipe buffer, so reading to
                    // EOF before WaitForExit cannot deadlock in practice.
                    string stdout = process.StandardOutput.ReadToEnd();
                    string stderr = process.StandardError.ReadToEnd();
                    if (!process.WaitForExit(15000))
                    {
                        try { process.Kill(); } catch (Exception) { }
                        result.ExitCode = -1;
                        result.Output = "adb timed out after 15s";
                        return result;
                    }
                    result.ExitCode = process.ExitCode;
                    result.Output = (stdout + stderr).Trim();
                    return result;
                }
            }
            catch (Exception ex)
            {
                result.ExitCode = -1;
                result.Output = "Failed to run adb (" + FindAdb() + "): " + ex.Message
                    + ". Install Android platform-tools and enable USB debugging on the phone.";
                return result;
            }
        }

        public static AdbResult SetupReverse(int port)
        {
            return Run("reverse tcp:" + port + " tcp:" + port);
        }

        public static AdbResult RemoveReverse(int port)
        {
            return Run("reverse --remove tcp:" + port);
        }

        public static AdbResult ListDevices()
        {
            return Run("devices -l");
        }
    }
}
