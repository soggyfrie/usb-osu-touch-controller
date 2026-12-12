//go:build linux

package main

import (
	"encoding/binary"
	"fmt"
	"os"
	"syscall"
	"time"
	"unsafe"
)

// --- stub backend (logs only; for testing without /dev/uinput) ---

type stubRaw struct{ logf Logf }

func (s stubRaw) Name() string { return "stub" }
func (s stubRaw) Close() error { return nil }
func (s stubRaw) PressKey(code int) error {
	s.logf(fmt.Sprintf("STUB inject press linux-code=%d", code))
	return nil
}
func (s stubRaw) ReleaseKey(code int) error {
	s.logf(fmt.Sprintf("STUB inject release linux-code=%d", code))
	return nil
}

// --- uinput backend: a real virtual evdev keyboard ---
//
// Games reading evdev (SDL2/3, most Linux rhythm games) see this device
// exactly like hardware. Needs write access to /dev/uinput: run with
// permission (user in group `input` + udev rule, or sudo). See README.

const (
	evSyn     = 0x00
	evKey     = 0x01
	synReport = 0x00

	ioctlSetEvbit   = 0x40045564 // _IOW('U', 100, int)
	ioctlSetKeybit  = 0x40045565 // _IOW('U', 101, int)
	ioctlDevSetup   = 0x405C5503 // _IOW('U', 3, struct uinput_setup) 92 bytes
	ioctlDevCreate  = 0x5501     // _IO('U', 1)
	ioctlDevDestroy = 0x5502     // _IO('U', 2)
	busUSB          = 0x03
)

type uinputRaw struct {
	f *os.File
}

func ioctl(fd uintptr, req uintptr, arg unsafe.Pointer) error {
	_, _, errno := syscall.Syscall(syscall.SYS_IOCTL, fd, req, uintptr(arg))
	if errno != 0 {
		return errno
	}
	return nil
}

func newUinput(logf Logf) (*uinputRaw, error) {
	f, err := os.OpenFile("/dev/uinput", os.O_WRONLY, 0)
	if err != nil {
		return nil, fmt.Errorf("open /dev/uinput: %w (hint: join the `input` group / add a udev rule, or run with sudo; or use --backend stub)", err)
	}
	fail := func(err error) (*uinputRaw, error) {
		_ = f.Close()
		return nil, err
	}
	var ev int = evKey
	if err := ioctl(f.Fd(), ioctlSetEvbit, unsafe.Pointer(&ev)); err != nil {
		return fail(fmt.Errorf("UI_SET_EVBIT: %w", err))
	}
	for _, code := range AllLinuxKeycodes() {
		c := code
		if err := ioctl(f.Fd(), ioctlSetKeybit, unsafe.Pointer(&c)); err != nil {
			return fail(fmt.Errorf("UI_SET_KEYBIT(%d): %w", code, err))
		}
	}
	// struct uinput_setup { char name[80]; struct input_id id; __u32 ff_effects_max; }
	var setup [92]byte
	copy(setup[0:80], "UsbOsuTouchController")
	binary.LittleEndian.PutUint16(setup[80:82], busUSB)
	binary.LittleEndian.PutUint16(setup[82:84], 0x1234) // vendor
	binary.LittleEndian.PutUint16(setup[84:86], 0x0001) // product
	binary.LittleEndian.PutUint16(setup[86:88], 0x0001) // version
	if err := ioctl(f.Fd(), ioctlDevSetup, unsafe.Pointer(&setup[0])); err != nil {
		return fail(fmt.Errorf("UI_DEV_SETUP: %w", err))
	}
	if err := ioctl(f.Fd(), ioctlDevCreate, nil); err != nil {
		return fail(fmt.Errorf("UI_DEV_CREATE: %w", err))
	}
	logf("virtual keyboard created via /dev/uinput (UsbOsuTouchController)")
	return &uinputRaw{f: f}, nil
}

func (u *uinputRaw) Name() string { return "uinput" }

func (u *uinputRaw) writeEvent(typ, code uint16, value int32) error {
	var buf [24]byte
	now := time.Now()
	sec := now.Unix()
	usec := int64(now.Nanosecond() / 1000)
	binary.LittleEndian.PutUint64(buf[0:8], uint64(sec))
	binary.LittleEndian.PutUint64(buf[8:16], uint64(usec))
	binary.LittleEndian.PutUint16(buf[16:18], typ)
	binary.LittleEndian.PutUint16(buf[18:20], code)
	binary.LittleEndian.PutUint32(buf[20:24], uint32(value))
	_, err := u.f.Write(buf[:])
	return err
}

func (u *uinputRaw) PressKey(code int) error {
	if err := u.writeEvent(evKey, uint16(code), 1); err != nil {
		return err
	}
	return u.writeEvent(evSyn, synReport, 0)
}

func (u *uinputRaw) ReleaseKey(code int) error {
	if err := u.writeEvent(evKey, uint16(code), 0); err != nil {
		return err
	}
	return u.writeEvent(evSyn, synReport, 0)
}

func (u *uinputRaw) Close() error {
	_ = ioctl(u.f.Fd(), ioctlDevDestroy, nil)
	return u.f.Close()
}

// newRawInjector is implemented per-OS (see injector_windows.go for the
// stub-only development build). backend: "auto" | "uinput" | "stub".
func newRawInjector(backend string, logf Logf) (RawInjector, error) {
	switch backend {
	case "stub":
		return stubRaw{logf}, nil
	case "uinput":
		return newUinput(logf)
	default: // auto
		if raw, err := newUinput(logf); err == nil {
			return raw, nil
		} else {
			logf("uinput unavailable (" + err.Error() + ") - falling back to stub backend (keys will only be logged)")
			return stubRaw{logf}, nil
		}
	}
}
