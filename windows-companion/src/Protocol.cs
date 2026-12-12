// Wire protocol shared with the Android app. See ../docs/PROTOCOL.md.
//
// Every frame is exactly 16 bytes, little-endian:
//   offset 0: u8  magic (0x4F, 'O')
//   offset 1: u8  type
//   offset 2: u8  pointerId (Android pointer id for DOWN/UP; VK0 for HELLO)
//   offset 3: u8  slot      (0/1 for DOWN/UP; VK1 for HELLO; 255 = n/a)
//   offset 4: u32 sequence number
//   offset 8: i64 sender timestamp (phone: System.nanoTime(); PONG echoes PING's)
//
// Written in C# 5 compatible syntax so the project also builds with the
// .NET Framework csc.exe that ships with Windows (see build.bat).

using System;
using System.Collections.Generic;

namespace UsbOsuTouchController
{
    public sealed class ProtocolFrame
    {
        public byte Type;
        public int PointerId;   // 0..255
        public int Slot;        // 0..255 (255 = n/a, except HELLO where it is VK1)
        public uint Seq;
        public long TimestampNs;

        public string TypeName
        {
            get
            {
                switch (Type)
                {
                    case Protocol.TypeDown: return "DOWN";
                    case Protocol.TypeUp: return "UP";
                    case Protocol.TypeHello: return "HELLO";
                    case Protocol.TypePing: return "PING";
                    case Protocol.TypePong: return "PONG";
                    case Protocol.TypeReleaseAll: return "RELEASE_ALL";
                    case Protocol.TypeBye: return "BYE";
                    default: return "UNKNOWN(" + Type + ")";
                }
            }
        }
    }

    public static class Protocol
    {
        public const byte Magic = 0x4F;
        public const int FrameSize = 16;
        public const int DefaultPort = 27183;
        public const int Version = 1;

        public const byte TypeDown = 1;
        public const byte TypeUp = 2;
        public const byte TypeHello = 3;
        public const byte TypePing = 4;
        public const byte TypePong = 5;
        public const byte TypeReleaseAll = 6;
        public const byte TypeBye = 7;

        public const int SlotNone = 255;
        public const int PointerNone = 255;

        public static byte[] Encode(byte type, int pointerId, int slot, uint seq, long timestampNs)
        {
            byte[] buf = new byte[FrameSize];
            Encode(type, pointerId, slot, seq, timestampNs, buf, 0);
            return buf;
        }

        public static void Encode(byte type, int pointerId, int slot, uint seq, long timestampNs, byte[] outBuf, int offset)
        {
            outBuf[offset] = Magic;
            outBuf[offset + 1] = type;
            outBuf[offset + 2] = unchecked((byte)pointerId);
            outBuf[offset + 3] = unchecked((byte)slot);
            outBuf[offset + 4] = unchecked((byte)seq);
            outBuf[offset + 5] = unchecked((byte)(seq >> 8));
            outBuf[offset + 6] = unchecked((byte)(seq >> 16));
            outBuf[offset + 7] = unchecked((byte)(seq >> 24));
            long v = timestampNs;
            for (int i = 0; i < 8; i++)
            {
                outBuf[offset + 8 + i] = unchecked((byte)v);
                v = v >> 8;
            }
        }

        public static bool TryDecode(byte[] data, int offset, out ProtocolFrame frame)
        {
            frame = null;
            if (data == null || data.Length - offset < FrameSize) return false;
            if (data[offset] != Magic) return false;

            ProtocolFrame f = new ProtocolFrame();
            f.Type = data[offset + 1];
            f.PointerId = data[offset + 2];
            f.Slot = data[offset + 3];
            f.Seq = (uint)(data[offset + 4]
                | (data[offset + 5] << 8)
                | (data[offset + 6] << 16)
                | (data[offset + 7] << 24));
            long ts = 0;
            for (int i = 7; i >= 0; i--)
            {
                ts = (ts << 8) | data[offset + 8 + i];
            }
            f.TimestampNs = ts;
            frame = f;
            return true;
        }
    }

    /// <summary>
    /// Incremental frame parser for a TCP stream: tolerates partial reads and
    /// resynchronises by scanning for the magic byte if the stream ever gets
    /// misaligned (e.g. a stale client reconnecting mid-frame).
    /// </summary>
    public sealed class FrameParser
    {
        private readonly List<byte> buffer = new List<byte>();

        public List<ProtocolFrame> Feed(byte[] data, int offset, int count)
        {
            for (int i = offset; i < offset + count; i++)
            {
                buffer.Add(data[i]);
            }

            List<ProtocolFrame> frames = new List<ProtocolFrame>();
            while (buffer.Count >= Protocol.FrameSize)
            {
                if (buffer[0] != Protocol.Magic)
                {
                    buffer.RemoveAt(0); // resync: drop garbage byte
                    continue;
                }
                byte[] raw = buffer.GetRange(0, Protocol.FrameSize).ToArray();
                buffer.RemoveRange(0, Protocol.FrameSize);
                ProtocolFrame frame;
                if (Protocol.TryDecode(raw, 0, out frame))
                {
                    frames.Add(frame);
                }
            }
            return frames;
        }
    }
}
