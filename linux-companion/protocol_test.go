package main

import "testing"

func TestFrameRoundTrip(t *testing.T) {
	b := EncodeFrame(TypeDown, 7, 1, 123456, 9876543210)
	if len(b) != FrameSize || b[0] != Magic {
		t.Fatalf("bad frame header: %v", b[:4])
	}
	f, ok := DecodeFrame(b)
	if !ok {
		t.Fatal("decode failed")
	}
	if f.Type != TypeDown || f.PointerID != 7 || f.Slot != 1 || f.Seq != 123456 || f.TsNs != 9876543210 {
		t.Fatalf("round trip mismatch: %+v", f)
	}
}

func TestHelloCarriesVkCodes(t *testing.T) {
	b := EncodeFrame(TypeHello, 0x44, 0x46, ProtocolVer, 42)
	f, _ := DecodeFrame(b)
	if f.PointerID != 0x44 || f.Slot != 0x46 || f.Seq != ProtocolVer {
		t.Fatalf("HELLO fields wrong: %+v", f)
	}
}

func TestParserSplitFeedsAndResync(t *testing.T) {
	var p FrameParser
	a := EncodeFrame(TypeDown, 10, 0, 1, 100)
	b := EncodeFrame(TypeUp, 10, 0, 2, 200)
	// garbage byte, then frame A split across feeds, then frame B whole
	got := p.Feed([]byte{0x00})
	got = append(got, p.Feed(a[:7])...)
	if len(got) != 0 {
		t.Fatalf("premature frames: %v", got)
	}
	got = append(got, p.Feed(a[7:])...)
	got = append(got, p.Feed(b)...)
	if len(got) != 2 || got[0].Type != TypeDown || got[1].Type != TypeUp {
		t.Fatalf("parser mismatch: %+v", got)
	}
}

func TestNegativeTimestampRoundTrip(t *testing.T) {
	b := EncodeFrame(TypePong, 255, 255, 77, -12345)
	f, _ := DecodeFrame(b)
	if f.TsNs != -12345 {
		t.Fatalf("ts mismatch: %d", f.TsNs)
	}
}
