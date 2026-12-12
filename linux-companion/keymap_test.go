package main

import "testing"

func TestLinuxKeycodeForVk(t *testing.T) {
	cases := map[int]int{
		'D': 32, 'F': 33, 'Z': 44, 'X': 45, 'A': 30, 'S': 31,
		'1': 2, '9': 10, '0': 11,
		0x20: 57, 0x0D: 28, 0x09: 15, 0x1B: 1,
		0xA0: 42, 0xA1: 54, 0xA2: 29, 0xA4: 56,
		0x26: 103, 0x28: 108,
	}
	for vk, want := range cases {
		if got := LinuxKeycodeForVk(vk); got != want {
			t.Errorf("VK 0x%X: got linux code %d want %d", vk, got, want)
		}
	}
	if got := LinuxKeycodeForVk(0xFF); got != 0 {
		t.Errorf("unknown VK should map to 0, got %d", got)
	}
}

type recordingRaw struct {
	presses   []int
	releases  []int
}

func (r *recordingRaw) PressKey(code int) error   { r.presses = append(r.presses, code); return nil }
func (r *recordingRaw) ReleaseKey(code int) error { r.releases = append(r.releases, code); return nil }
func (r *recordingRaw) Close() error              { return nil }
func (r *recordingRaw) Name() string              { return "test" }

func TestInjectorRefcountSameKeyBothSlots(t *testing.T) {
	raw := &recordingRaw{}
	core := NewInjectorCore(raw, 'D', 'D', func(string, ...any) {})
	core.PressSlot(0)
	core.PressSlot(1)
	if len(raw.presses) != 1 || raw.presses[0] != 32 {
		t.Fatalf("expected one press of KEY_D(32), got %v", raw.presses)
	}
	core.ReleaseSlot(0)
	if len(raw.releases) != 0 {
		t.Fatalf("release after first lift should be suppressed, got %v", raw.releases)
	}
	core.ReleaseSlot(1)
	if len(raw.releases) != 1 {
		t.Fatalf("expected release on last lift, got %v", raw.releases)
	}
}

func TestInjectorReleaseAllAfterDisconnect(t *testing.T) {
	raw := &recordingRaw{}
	core := NewInjectorCore(raw, 'D', 'F', func(string, ...any) {})
	core.PressSlot(0)
	core.PressSlot(1)
	core.ReleaseAll()
	if len(raw.presses) != 2 || len(raw.releases) != 2 {
		t.Fatalf("presses=%v releases=%v", raw.presses, raw.releases)
	}
	// Idempotent: a second ReleaseAll sends nothing new.
	core.ReleaseAll()
	if len(raw.releases) != 2 {
		t.Fatalf("second ReleaseAll sent extra releases: %v", raw.releases)
	}
}
