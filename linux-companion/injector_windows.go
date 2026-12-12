//go:build windows

package main

import "fmt"

// Development stub for building/testing the shared logic on Windows.
// The real Windows companion is the C# application in ../windows-companion.

type stubRaw struct{ logf Logf }

func (s stubRaw) Name() string { return "stub" }
func (s stubRaw) Close() error { return nil }
func (s stubRaw) PressKey(code int) error {
	s.logf(fmt.Sprintf("STUB(windows-dev) inject press linux-code=%d", code))
	return nil
}
func (s stubRaw) ReleaseKey(code int) error {
	s.logf(fmt.Sprintf("STUB(windows-dev) inject release linux-code=%d", code))
	return nil
}

func newRawInjector(backend string, logf Logf) (RawInjector, error) {
	if backend == "uinput" {
		return nil, fmt.Errorf("uinput backend is Linux-only")
	}
	return stubRaw{logf}, nil
}
