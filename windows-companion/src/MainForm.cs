// Main window: connection status, key bindings, adb-reverse controls,
// injection test buttons, live event log, and latency/throughput figures.
//
// Binding precedence: the phone is the source of truth while connected. Its
// HELLO frame carries the primary/secondary VK codes configured in the
// Android app and they take effect here immediately (and are reflected in the
// dropdowns). The dropdowns double as the local defaults used for PC-side
// testing before any phone connects; changing one mid-session changes the
// effective binding until the phone next sends HELLO (reconnect or a settings
// change on the phone).

using System;
using System.Drawing;
using System.IO;
using System.Windows.Forms;

namespace UsbOsuTouchController
{
    public sealed class MainForm : Form
    {
        private readonly KeyInjector injector = new KeyInjector();
        private readonly ConnectionServer server = new ConnectionServer();

        private Label statusLabel;
        private Label bindingsLabel;
        private Label statsLabel;
        private ComboBox key1Combo;
        private ComboBox key2Combo;
        private CheckBox scanCodeCheck;
        private CheckBox autoAdbCheck;
        private ListBox logList;
        private Button testKey1Button;
        private Button testKey2Button;

        private bool connected;
        private DateTime connectedAt;
        private readonly string settingsPath;
        private readonly string logFilePath;
        private readonly System.Windows.Forms.Timer statsTimer;
        private bool updatingCombos;

        public MainForm()
        {
            Text = "USB osu! Touch Controller - Windows companion";
            Width = 760;
            Height = 620;
            MinimumSize = new Size(640, 520);
            StartPosition = FormStartPosition.CenterScreen;

            string exeDir = AppDomain.CurrentDomain.BaseDirectory;
            settingsPath = Path.Combine(exeDir, "companion-settings.ini");
            logFilePath = Path.Combine(exeDir, "companion.log");

            BuildUi();
            LoadSettings();

            server.Log += delegate(string msg) { Log(msg); };
            server.ClientConnected += OnClientConnected;
            server.ClientDisconnected += OnClientDisconnected;
            server.FrameReceived += OnFrameReceived;

            statsTimer = new System.Windows.Forms.Timer();
            statsTimer.Interval = 500;
            statsTimer.Tick += delegate { UpdateStats(); };
            statsTimer.Start();

            server.Start(Protocol.DefaultPort);
            Log("Companion started. Settings file: " + settingsPath);
            Log("Log file: " + logFilePath);

            if (autoAdbCheck.Checked)
            {
                RunAdbReverseSetup();
            }
        }

        // ---------------------------------------------------------------- UI

        private void BuildUi()
        {
            Font titleFont = new Font("Segoe UI", 13f, FontStyle.Bold);
            Font normalFont = new Font("Segoe UI", 9.5f);

            Panel top = new Panel();
            top.Dock = DockStyle.Top;
            top.Height = 150;
            top.Padding = new Padding(12);
            Controls.Add(top);

            Label title = new Label();
            title.Text = "USB osu! Touch Controller";
            title.Font = titleFont;
            title.AutoSize = true;
            title.Location = new Point(12, 10);
            top.Controls.Add(title);

            statusLabel = new Label();
            statusLabel.Text = "Status: listening - waiting for phone…";
            statusLabel.Font = normalFont;
            statusLabel.ForeColor = Color.DarkOrange;
            statusLabel.AutoSize = true;
            statusLabel.Location = new Point(12, 42);
            top.Controls.Add(statusLabel);

            bindingsLabel = new Label();
            bindingsLabel.Text = "Bindings: -";
            bindingsLabel.Font = normalFont;
            bindingsLabel.AutoSize = true;
            bindingsLabel.Location = new Point(12, 64);
            top.Controls.Add(bindingsLabel);

            statsLabel = new Label();
            statsLabel.Text = "Events: 0";
            statsLabel.Font = normalFont;
            statsLabel.ForeColor = Color.DimGray;
            statsLabel.AutoSize = true;
            statsLabel.Location = new Point(12, 86);
            top.Controls.Add(statsLabel);

            Label key1Label = MakeLabel(top, "Key 1 (first finger):", 12, 112);
            key1Label.Font = normalFont;
            key1Combo = MakeKeyCombo(top, 150, 108);
            key1Combo.SelectedIndexChanged += delegate { OnLocalBindingChanged(); };

            Label key2Label = MakeLabel(top, "Key 2 (second finger):", 300, 112);
            key2Label.Font = normalFont;
            key2Combo = MakeKeyCombo(top, 452, 108);
            key2Combo.SelectedIndexChanged += delegate { OnLocalBindingChanged(); };

            // Middle control strip.
            Panel mid = new Panel();
            mid.Dock = DockStyle.Top;
            mid.Height = 92;
            mid.Padding = new Padding(12);
            Controls.Add(mid);

            scanCodeCheck = new CheckBox();
            scanCodeCheck.Text = "Scan-code injection (game mode - recommended for osu!)";
            scanCodeCheck.Checked = true;
            scanCodeCheck.AutoSize = true;
            scanCodeCheck.Font = normalFont;
            scanCodeCheck.Location = new Point(12, 4);
            scanCodeCheck.CheckedChanged += delegate
            {
                injector.UseScanCode = scanCodeCheck.Checked;
                SaveSettings();
                Log("Injection mode: " + (scanCodeCheck.Checked ? "scan code" : "virtual key"));
            };
            mid.Controls.Add(scanCodeCheck);

            autoAdbCheck = new CheckBox();
            autoAdbCheck.Text = "Run `adb reverse` automatically on start";
            autoAdbCheck.Checked = true;
            autoAdbCheck.AutoSize = true;
            autoAdbCheck.Font = normalFont;
            autoAdbCheck.Location = new Point(12, 28);
            autoAdbCheck.CheckedChanged += delegate { SaveSettings(); };
            mid.Controls.Add(autoAdbCheck);

            Button adbSetupButton = MakeButton(mid, "Setup adb reverse (USB)", 12, 56, 190);
            adbSetupButton.Click += delegate { RunAdbReverseSetup(); };

            Button adbDevicesButton = MakeButton(mid, "Check adb devices", 210, 56, 160);
            adbDevicesButton.Click += delegate
            {
                Log("adb.exe: " + AdbHelper.FindAdb());
                AdbHelper.AdbResult r = AdbHelper.ListDevices();
                Log("adb devices -> exit " + r.ExitCode + (r.Output.Length > 0 ? ": " + r.Output : " (no devices - enable USB debugging, accept the prompt on the phone)"));
            };

            Button adbRemoveButton = MakeButton(mid, "Remove reverse", 378, 56, 140);
            adbRemoveButton.Click += delegate
            {
                AdbHelper.AdbResult r = AdbHelper.RemoveReverse(Protocol.DefaultPort);
                Log("adb reverse --remove tcp:" + Protocol.DefaultPort + " -> exit " + r.ExitCode + " " + r.Output);
            };

            testKey1Button = MakeButton(mid, "Hold-test key 1", 540, 56, 140);
            WireHoldTest(testKey1Button, 0);
            testKey2Button = MakeButton(mid, "Hold-test key 2", 540, 4, 140);
            testKey2Button.Text = "Hold-test key 2";
            WireHoldTest(testKey2Button, 1);

            // Log list fills the rest.
            logList = new ListBox();
            logList.Dock = DockStyle.Fill;
            logList.Font = new Font("Consolas", 9f);
            Controls.Add(logList);
            logList.BringToFront();
        }

        private static Label MakeLabel(Control parent, string text, int x, int y)
        {
            Label label = new Label();
            label.Text = text;
            label.AutoSize = true;
            label.Location = new Point(x, y);
            parent.Controls.Add(label);
            return label;
        }

        private static Button MakeButton(Control parent, string text, int x, int y, int width)
        {
            Button button = new Button();
            button.Text = text;
            button.Location = new Point(x, y);
            button.Width = width;
            button.Height = 28;
            parent.Controls.Add(button);
            return button;
        }

        private ComboBox MakeKeyCombo(Control parent, int x, int y)
        {
            ComboBox combo = new ComboBox();
            combo.DropDownStyle = ComboBoxStyle.DropDownList;
            combo.Location = new Point(x, y);
            combo.Width = 110;
            foreach (KeyOption opt in KeyMap.Options)
            {
                combo.Items.Add(opt);
            }
            combo.SelectedIndex = KeyMap.IndexForVk(KeyMap.VkD);
            parent.Controls.Add(combo);
            return combo;
        }

        private void WireHoldTest(Button button, int slot)
        {
            // Press-and-hold test: key goes down while the mouse button is held
            // on this button and up on release. Lets you verify injection into
            // any focused app (try Notepad, or osu!'s key overlay).
            button.MouseDown += delegate
            {
                bool sent = injector.PressSlot(slot);
                Log("TEST hold slot " + slot + " key " + KeyMap.LabelForVk(injector.GetVkForSlot(slot))
                    + " (VK 0x" + injector.GetVkForSlot(slot).ToString("X2") + ") injected=" + sent);
            };
            button.MouseUp += delegate
            {
                bool sent = injector.ReleaseSlot(slot);
                Log("TEST release slot " + slot + " injected=" + sent);
            };
        }

        // ------------------------------------------------------------- events

        private void OnClientConnected(string remote)
        {
            connected = true;
            connectedAt = DateTime.Now;
            InvokeIfNeeded(delegate
            {
                statusLabel.Text = "Status: connected - " + remote + " (via adb reverse / USB since " + connectedAt.ToString("HH:mm:ss") + ")";
                statusLabel.ForeColor = Color.DarkGreen;
            });
            Log("Phone connected from " + remote);
        }

        private void OnClientDisconnected()
        {
            bool wasConnected = connected;
            connected = false;
            // The single most important safety rule: never leave a key held.
            injector.ReleaseAll();
            InvokeIfNeeded(delegate
            {
                statusLabel.Text = "Status: listening - waiting for phone…";
                statusLabel.ForeColor = Color.DarkOrange;
            });
            if (wasConnected)
            {
                Log("Phone disconnected - all keys released.");
            }
        }

        private void OnFrameReceived(ProtocolFrame frame)
        {
            switch (frame.Type)
            {
                case Protocol.TypeHello:
                    {
                        int vk0 = frame.PointerId;
                        int vk1 = frame.Slot;
                        injector.SetBindings(vk0, vk1);
                        InvokeIfNeeded(delegate
                        {
                            updatingCombos = true;
                            key1Combo.SelectedIndex = KeyMap.IndexForVk(vk0);
                            key2Combo.SelectedIndex = KeyMap.IndexForVk(vk1);
                            updatingCombos = false;
                            RefreshBindingsLabel();
                            SaveSettings();
                        });
                        Log("HELLO from phone: bindings Key1=" + KeyMap.LabelForVk(vk0)
                            + " (VK 0x" + vk0.ToString("X2") + ", scan 0x" + KeyInjector.ScanCodeForVk(vk0).ToString("X2") + ")"
                            + ", Key2=" + KeyMap.LabelForVk(vk1)
                            + " (VK 0x" + vk1.ToString("X2") + ", scan 0x" + KeyInjector.ScanCodeForVk(vk1).ToString("X2") + ")"
                            + ", protocol v" + frame.Seq);
                        break;
                    }
                case Protocol.TypeDown:
                    {
                        if (frame.Slot > 1) break;
                        bool sent = injector.PressSlot(frame.Slot);
                        int vk = injector.GetVkForSlot(frame.Slot);
                        Log("DOWN seq=" + frame.Seq + " pointer=" + frame.PointerId + " slot=" + frame.Slot
                            + " -> key " + KeyMap.LabelForVk(vk) + " injected=" + sent);
                        break;
                    }
                case Protocol.TypeUp:
                    {
                        if (frame.Slot > 1) break;
                        bool sent = injector.ReleaseSlot(frame.Slot);
                        int vk = injector.GetVkForSlot(frame.Slot);
                        Log("UP seq=" + frame.Seq + " pointer=" + frame.PointerId + " slot=" + frame.Slot
                            + " -> release " + KeyMap.LabelForVk(vk) + " injected=" + sent);
                        break;
                    }
                case Protocol.TypeReleaseAll:
                    injector.ReleaseAll();
                    Log("RELEASE_ALL seq=" + frame.Seq + " - all keys released");
                    break;
                case Protocol.TypeBye:
                    injector.ReleaseAll();
                    Log("BYE seq=" + frame.Seq + " - phone closing, all keys released");
                    break;
                default:
                    Log("Frame " + frame.TypeName + " seq=" + frame.Seq + " pointer=" + frame.PointerId + " slot=" + frame.Slot);
                    break;
            }
        }

        private void OnLocalBindingChanged()
        {
            if (updatingCombos) return;
            if (key1Combo.SelectedItem == null || key2Combo.SelectedItem == null) return;
            int vk0 = ((KeyOption)key1Combo.SelectedItem).VkCode;
            int vk1 = ((KeyOption)key2Combo.SelectedItem).VkCode;
            injector.SetBindings(vk0, vk1);
            RefreshBindingsLabel();
            SaveSettings();
        }

        // -------------------------------------------------------------- adb

        private void RunAdbReverseSetup()
        {
            string adb = AdbHelper.FindAdb();
            Log("Running: " + adb + " reverse tcp:" + Protocol.DefaultPort + " tcp:" + Protocol.DefaultPort);
            AdbHelper.AdbResult r = AdbHelper.SetupReverse(Protocol.DefaultPort);
            if (r.ExitCode == 0)
            {
                Log("adb reverse OK. Now connect the phone by USB (USB debugging on) and press START in the app.");
            }
            else
            {
                Log("adb reverse failed (exit " + r.ExitCode + "): " + r.Output);
            }
        }

        // -------------------------------------------------------------- misc

        private void RefreshBindingsLabel()
        {
            int vk0 = injector.GetVkForSlot(0);
            int vk1 = injector.GetVkForSlot(1);
            bindingsLabel.Text = "Bindings: Key1=" + KeyMap.LabelForVk(vk0) + " (VK 0x" + vk0.ToString("X2") + ")"
                + "   Key2=" + KeyMap.LabelForVk(vk1) + " (VK 0x" + vk1.ToString("X2") + ")"
                + "   mode=" + (injector.UseScanCode ? "scan code" : "virtual key");
        }

        private void UpdateStats()
        {
            int sinceLast = server.MsSinceLastFrame;
            string last = sinceLast == int.MaxValue ? "-" : (sinceLast < 1000 ? sinceLast + " ms ago" : (sinceLast / 1000) + " s ago");
            string uptime = connected ? "connected " + (DateTime.Now - connectedAt).ToString(@"hh\:mm\:ss") : "not connected";
            statsLabel.Text = "Events received: " + server.TotalFrames + "   last event: " + last + "   " + uptime;
            server.SampleAndResetPerSecondCounter();
        }

        private void Log(string message)
        {
            string line = DateTime.Now.ToString("HH:mm:ss.fff") + "  " + message;
            try
            {
                File.AppendAllText(logFilePath, line + Environment.NewLine);
            }
            catch (Exception)
            {
                // Logging to file is best-effort; the on-screen log still works.
            }
            InvokeIfNeeded(delegate
            {
                logList.Items.Add(line);
                while (logList.Items.Count > 400)
                {
                    logList.Items.RemoveAt(0);
                }
                int lastIndex = logList.Items.Count - 1;
                if (lastIndex >= 0) logList.TopIndex = lastIndex;
            });
        }

        private void InvokeIfNeeded(MethodInvoker action)
        {
            if (InvokeRequired)
            {
                BeginInvoke(action);
            }
            else
            {
                action();
            }
        }

        protected override void OnFormClosing(FormClosingEventArgs e)
        {
            injector.ReleaseAll();
            server.Stop();
            SaveSettings();
            base.OnFormClosing(e);
        }

        // ----------------------------------------------------------- settings

        private void LoadSettings()
        {
            try
            {
                if (!File.Exists(settingsPath)) return;
                foreach (string raw in File.ReadAllLines(settingsPath))
                {
                    string line = raw.Trim();
                    int eq = line.IndexOf('=');
                    if (eq <= 0) continue;
                    string key = line.Substring(0, eq).Trim();
                    string value = line.Substring(eq + 1).Trim();
                    if (key == "vk0")
                    {
                        int vk;
                        if (int.TryParse(value, out vk)) key1Combo.SelectedIndex = KeyMap.IndexForVk(vk);
                    }
                    else if (key == "vk1")
                    {
                        int vk;
                        if (int.TryParse(value, out vk)) key2Combo.SelectedIndex = KeyMap.IndexForVk(vk);
                    }
                    else if (key == "useScanCode")
                    {
                        scanCodeCheck.Checked = value == "1";
                    }
                    else if (key == "autoAdbReverse")
                    {
                        autoAdbCheck.Checked = value == "1";
                    }
                }
            }
            catch (Exception)
            {
                // Corrupt settings: fall back to defaults (D/F, scan code on).
            }
            // Apply whatever ended up selected.
            injector.UseScanCode = scanCodeCheck.Checked;
            OnLocalBindingChanged();
        }

        private void SaveSettings()
        {
            try
            {
                int vk0 = key1Combo.SelectedItem is KeyOption ? ((KeyOption)key1Combo.SelectedItem).VkCode : KeyMap.VkD;
                int vk1 = key2Combo.SelectedItem is KeyOption ? ((KeyOption)key2Combo.SelectedItem).VkCode : KeyMap.VkF;
                File.WriteAllLines(settingsPath, new string[]
                {
                    "vk0=" + vk0,
                    "vk1=" + vk1,
                    "useScanCode=" + (scanCodeCheck.Checked ? "1" : "0"),
                    "autoAdbReverse=" + (autoAdbCheck.Checked ? "1" : "0"),
                });
            }
            catch (Exception)
            {
                // Settings persistence is best-effort.
            }
        }
    }
}
