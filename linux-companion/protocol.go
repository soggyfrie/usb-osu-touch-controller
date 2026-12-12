package main

import "encoding/binary"

// Wire protocol shared with the Android app and Windows companion.
// See ../docs/PROTOCOL.md. Every frame is exactly 16 bytes, little-endian:
//   0: u8 magic 0x4F | 1: u8 type | 2: u8 pointerId | 3: u8 slot
//   4: u32 seq | 8: i64 timestampNs
// HELLO carries VK codes in bytes 2/3 instead of pointerId/slot.

const (
	Magic         = 0x4F
	FrameSize     = 16
	DefaultPort   = 27183
	ProtocolVer   = 1
	TypeDown      = 1
	TypeUp        = 2
	TypeHello     = 3
	TypePing      = 4
	TypePong      = 5
	TypeReleaseAll = 6
	TypeBye       = 7

	SlotNone    = 255
	PointerNone = 255
)

type Frame struct {
	Type      byte
	PointerID int
	Slot      int
	Seq       uint32
	TsNs      int64
}

func (f Frame) TypeName() string {
	switch f.Type {
	case TypeDown:
		return "DOWN"
	case TypeUp:
		return "UP"
	case TypeHello:
		return "HELLO"
	case TypePing:
		return "PING"
	case TypePong:
		return "PONG"
	case TypeReleaseAll:
		return "RELEASE_ALL"
	case TypeBye:
		return "BYE"
	default:
		return "UNKNOWN"
	}
}

func EncodeFrame(typ byte, pointerID, slot int, seq uint32, tsNs int64) []byte {
	b := make([]byte, FrameSize)
	b[0] = Magic
	b[1] = typ
	b[2] = byte(pointerID)
	b[3] = byte(slot)
	binary.LittleEndian.PutUint32(b[4:8], seq)
	binary.LittleEndian.PutUint64(b[8:16], uint64(tsNs))
	return b
}

func DecodeFrame(b []byte) (Frame, bool) {
	if len(b) < FrameSize || b[0] != Magic {
		return Frame{}, false
	}
	return Frame{
		Type:      b[1],
		PointerID: int(b[2]),
		Slot:      int(b[3]),
		Seq:       binary.LittleEndian.Uint32(b[4:8]),
		TsNs:      int64(binary.LittleEndian.Uint64(b[8:16])),
	}, true
}

// FrameParser incrementally extracts frames from a stream, tolerating
// partial reads and resynchronising on the magic byte.
type FrameParser struct {
	buf []byte
}

func (p *FrameParser) Feed(data []byte) []Frame {
	p.buf = append(p.buf, data...)
	var frames []Frame
	for len(p.buf) >= FrameSize {
		if p.buf[0] != Magic {
			p.buf = p.buf[1:]
			continue
		}
		if f, ok := DecodeFrame(p.buf[:FrameSize]); ok {
			frames = append(frames, f)
		}
		p.buf = p.buf[FrameSize:]
	}
	return frames
}
