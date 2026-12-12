// TCP listener on 127.0.0.1:27183.
//
// Binding to loopback only is deliberate: the phone reaches this port through
// `adb reverse`, i.e. the bytes travel through the physical USB cable inside
// adbd's tunnel. Nothing is exposed on the LAN/Wi-Fi, and no firewall prompt
// for a public profile appears.
//
// One phone client at a time. PING frames are answered inline (same reader
// thread) with a PONG echoing seq+timestamp, so latency replies are never
// queued behind UI work.

using System;
using System.IO;
using System.Net;
using System.Net.Sockets;
using System.Text;
using System.Threading;

namespace UsbOsuTouchController
{
    public sealed class ConnectionServer
    {
        public event Action<string> Log;
        public event Action<string> ClientConnected;
        public event Action ClientDisconnected;
        public event Action<ProtocolFrame> FrameReceived;

        private TcpListener listener;
        private Thread acceptThread;
        private volatile bool running;
        private int totalFrames; // mutated via Interlocked only
        private volatile int lastFrameTick; // Environment.TickCount of last frame
        private int framesSinceUiTick; // mutated via Interlocked only

        public bool IsRunning
        {
            get { return running; }
        }

        public int Port { get; private set; }

        public int TotalFrames
        {
            get { return totalFrames; }
        }

        public int FramesPerSecondSample
        {
            get { return framesSinceUiTick; }
        }

        /// Milliseconds since the most recent frame (int.MaxValue if none yet).
        public int MsSinceLastFrame
        {
            get
            {
                int last = lastFrameTick;
                if (last == 0) return int.MaxValue;
                return Environment.TickCount - last;
            }
        }

        public void SampleAndResetPerSecondCounter()
        {
            framesSinceUiTick = 0;
        }

        public void Start(int port)
        {
            if (running) return;
            Port = port;
            listener = new TcpListener(IPAddress.Loopback, port);
            listener.Start();
            running = true;
            acceptThread = new Thread(AcceptLoop);
            acceptThread.IsBackground = true;
            acceptThread.Name = "companion-accept";
            acceptThread.Start();
            RaiseLog("Listening on 127.0.0.1:" + port + " (reached by the phone via adb reverse over USB)");
        }

        public void Stop()
        {
            running = false;
            try
            {
                if (listener != null) listener.Stop();
            }
            catch (Exception)
            {
                // teardown only
            }
        }

        private void AcceptLoop()
        {
            while (running)
            {
                TcpClient client;
                try
                {
                    client = listener.AcceptTcpClient();
                }
                catch (Exception)
                {
                    if (!running) break;
                    continue;
                }

                string remote = SafeRemote(client);
                try
                {
                    client.NoDelay = true;
                    client.Client.SetSocketOption(SocketOptionLevel.Socket, SocketOptionName.KeepAlive, true);
                }
                catch (Exception)
                {
                    // Non-fatal: NoDelay failure only affects Nagle behaviour.
                }

                RaiseClientConnected(remote);
                try
                {
                    ServeClient(client);
                }
                catch (Exception ex)
                {
                    RaiseLog("Client error: " + ex.Message);
                }
                finally
                {
                    try { client.Close(); } catch (Exception) { }
                    RaiseClientDisconnected();
                }
            }
        }

        private void ServeClient(TcpClient client)
        {
            NetworkStream stream = client.GetStream();
            FrameParser parser = new FrameParser();
            byte[] buffer = new byte[4096];

            while (running)
            {
                int read;
                try
                {
                    read = stream.Read(buffer, 0, buffer.Length);
                }
                catch (IOException)
                {
                    break;
                }
                catch (ObjectDisposedException)
                {
                    break;
                }
                if (read <= 0) break; // EOF: phone went away -> keys released by handler

                foreach (ProtocolFrame frame in parser.Feed(buffer, 0, read))
                {
                    Interlocked.Increment(ref totalFrames);
                    Interlocked.Increment(ref framesSinceUiTick);
                    lastFrameTick = Environment.TickCount;

                    if (frame.Type == Protocol.TypePing)
                    {
                        // Answer immediately, echoing seq + sender timestamp so
                        // the phone can compute the round trip on its own clock.
                        byte[] pong = Protocol.Encode(Protocol.TypePong, frame.PointerId, frame.Slot, frame.Seq, frame.TimestampNs);
                        try
                        {
                            stream.Write(pong, 0, pong.Length);
                            stream.Flush();
                        }
                        catch (IOException)
                        {
                            return;
                        }
                        continue;
                    }

                    RaiseFrame(frame);
                }
            }
        }

        private static string SafeRemote(TcpClient client)
        {
            try
            {
                return client.Client.RemoteEndPoint.ToString();
            }
            catch (Exception)
            {
                return "(unknown)";
            }
        }

        private void RaiseLog(string message)
        {
            Action<string> handler = Log;
            if (handler != null) handler(message);
        }

        private void RaiseClientConnected(string remote)
        {
            Action<string> handler = ClientConnected;
            if (handler != null) handler(remote);
        }

        private void RaiseClientDisconnected()
        {
            Action handler = ClientDisconnected;
            if (handler != null) handler();
        }

        private void RaiseFrame(ProtocolFrame frame)
        {
            Action<ProtocolFrame> handler = FrameReceived;
            if (handler != null) handler(frame);
        }
    }
}
