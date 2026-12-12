// Entry point. Single-instance: a second launch just exits (injecting from
// two companions at once would be chaos). No admin rights are required.

using System;
using System.Threading;
using System.Windows.Forms;

namespace UsbOsuTouchController
{
    internal static class Program
    {
        [STAThread]
        private static void Main()
        {
            bool createdNew;
            using (Mutex mutex = new Mutex(true, "UsbOsuTouchController.Companion", out createdNew))
            {
                if (!createdNew)
                {
                    MessageBox.Show(
                        "The USB osu! Touch Controller companion is already running.\nCheck the taskbar / system tray area for the existing window.",
                        "USB osu! Touch Controller",
                        MessageBoxButtons.OK,
                        MessageBoxIcon.Information);
                    return;
                }

                Application.EnableVisualStyles();
                Application.SetCompatibleTextRenderingDefault(false);
                Application.Run(new MainForm());
            }
        }
    }
}
