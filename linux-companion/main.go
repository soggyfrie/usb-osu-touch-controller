// USB osu! Touch Controller — Linux companion.
//
// Listens on 127.0.0.1:27183 (reached by the phone via `adb reverse` over
// USB), receives pointer DOWN/UP frames, and injects them as a virtual
// evdev keyboard via /dev/uinput (default) so games see a real keyboard
// device. Mirrors the Windows companion's semantics: phone bindings win
// via HELLO, all keys released on disconnect/shutdown.
package main

import (
	"context"
	"flag"
	"fmt"
	"net"
	"os"
	"os/exec"
	"os/signal"
	"path/filepath"
	"sync"
	"syscall"
	"time"
)

// ---------- logging ----------

type logger struct {
	mu sync.Mutex
	f  *os.File
}

func (l *logger) Log(format string, args ...any) {
	line := fmt.Sprintf("%s  %s", time.Now().Format("15:04:05.000"), fmt.Sprintf(format, args...))
	l.mu.Lock()
	defer l.mu.Unlock()
	fmt.Println(line)
	if l.f != nil {
		fmt.Fprintln(l.f, line)
	}
}

func defaultLogPath() string {
	if x := os.Getenv("XDG_STATE_HOME"); x != "" {
		return filepath.Join(x, "usb-osu-touch-companion", "companion-linux.log")
	}
	home, err := os.UserHomeDir()
	if err != nil {
		return "companion-linux.log"
	}
	return filepath.Join(home, ".local", "state", "usb-osu-touch-companion", "companion-linux.log")
}

func openLogger(explicit string) *logger {
	path := explicit
	if path == "" {
		path = defaultLogPath()
	}
	lg := &logger{}
	if dir := filepath.Dir(path); dir != "." && dir != "" {
		_ = os.MkdirAll(dir, 0o755)
	}
	if f, err := os.OpenFile(path, os.O_CREATE|os.O_APPEND|os.O_WRONLY, 0o644); err == nil {
		lg.f = f
	}
	return lg
}

// ---------- adb reverse ----------

func setupAdbReverse(port int, logf Logf) {
	adb, err := exec.LookPath("adb")
	if err != nil {
		logf("adb not found on PATH - skipping `adb reverse` setup. Install platform-tools and enable USB debugging on the phone, then run: adb reverse tcp:%d tcp:%d", port, port)
		return
	}
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	out, err := exec.CommandContext(ctx, adb, "reverse",
		fmt.Sprintf("tcp:%d", port), fmt.Sprintf("tcp:%d", port)).CombinedOutput()
	if err != nil {
		logf("adb reverse failed: %v (%s)", err, string(out))
		return
	}
	logf("adb reverse tcp:%d OK (phone can reach this companion over USB)", port)
}

// ---------- server ----------

type server struct {
	core     *InjectorCore
	logf     Logf
	listener net.Listener

	mu     sync.Mutex
	active net.Conn
	closed bool
}

func (s *server) setActive(c net.Conn) {
	s.mu.Lock()
	s.active = c
	s.mu.Unlock()
}

func (s *server) clearActive(c net.Conn) {
	s.mu.Lock()
	if s.active == c {
		s.active = nil
	}
	s.mu.Unlock()
}

func (s *server) Shutdown() {
	s.mu.Lock()
	s.closed = true
	active := s.active
	s.mu.Unlock()
	s.core.ReleaseAll()
	if active != nil {
		_ = active.Close()
	}
	if s.listener != nil {
		_ = s.listener.Close()
	}
}

func (s *server) isClosed() bool {
	s.mu.Lock()
	defer s.mu.Unlock()
	return s.closed
}

func (s *server) serveConn(conn net.Conn) {
	defer func() {
		s.core.ReleaseAll()
		_ = conn.Close()
		s.clearActive(conn)
	}()
	s.setActive(conn)
	s.logf("phone connected from %s", conn.RemoteAddr().String())

	parser := &FrameParser{}
	buf := make([]byte, 4096)
	for {
		n, err := conn.Read(buf)
		if err != nil {
			s.logf("phone disconnected - all keys released")
			return
		}
		if n <= 0 {
			continue
		}
		for _, fr := range parser.Feed(buf[:n]) {
			if !s.handleFrame(conn, fr) {
				return
			}
		}
	}
}

// handleFrame returns false when the connection should be dropped.
func (s *server) handleFrame(conn net.Conn, fr Frame) bool {
	switch fr.Type {
	case TypePing:
		pong := EncodeFrame(TypePong, fr.PointerID, fr.Slot, fr.Seq, fr.TsNs)
		if _, err := conn.Write(pong); err != nil {
			return false
		}
	case TypeHello:
		vk0, vk1 := fr.PointerID, fr.Slot
		s.core.SetBindings(vk0, vk1)
		s.logf("HELLO from phone: bindings Key1=%s (VK 0x%s) Key2=%s (VK 0x%s), protocol v%d",
			LabelForVk(vk0), hex2(vk0), LabelForVk(vk1), hex2(vk1), fr.Seq)
	case TypeDown:
		if fr.Slot > 1 {
			return true
		}
		sent := s.core.PressSlot(fr.Slot)
		s.logf("DOWN seq=%d pointer=%d slot=%d -> key %s injected=%v",
			fr.Seq, fr.PointerID, fr.Slot, LabelForVk(s.core.VkForSlot(fr.Slot)), sent)
	case TypeUp:
		if fr.Slot > 1 {
			return true
		}
		sent := s.core.ReleaseSlot(fr.Slot)
		s.logf("UP seq=%d pointer=%d slot=%d -> release %s injected=%v",
			fr.Seq, fr.PointerID, fr.Slot, LabelForVk(s.core.VkForSlot(fr.Slot)), sent)
	case TypeReleaseAll:
		s.core.ReleaseAll()
		s.logf("RELEASE_ALL seq=%d - all keys released", fr.Seq)
	case TypeBye:
		s.core.ReleaseAll()
		s.logf("BYE seq=%d - phone closing, all keys released", fr.Seq)
	default:
		s.logf("frame %s seq=%d pointer=%d slot=%d", fr.TypeName(), fr.Seq, fr.PointerID, fr.Slot)
	}
	return true
}

func (s *server) run() error {
	for {
		conn, err := s.listener.Accept()
		if err != nil {
			if s.isClosed() {
				return nil
			}
			return err
		}
		if tcp, ok := conn.(*net.TCPConn); ok {
			_ = tcp.SetNoDelay(true)
			_ = tcp.SetKeepAlive(true)
		}
		s.serveConn(conn) // one phone at a time, like the Windows companion
		if s.isClosed() {
			return nil
		}
	}
}

// ---------- main ----------

func main() {
	port := flag.Int("port", DefaultPort, "loopback TCP port (must match adb reverse)")
	backend := flag.String("backend", "auto", "key injection backend: auto|uinput|stub")
	noAdb := flag.Bool("no-adb", false, "do not run `adb reverse` on startup")
	logPath := flag.String("log", "", "log file path (default: ~/.local/state/usb-osu-touch-companion/companion-linux.log)")
	flag.Parse()

	lg := openLogger(*logPath)
	logf := lg.Log

	raw, err := newRawInjector(*backend, logf)
	if err != nil {
		logf("fatal: %v", err)
		os.Exit(1)
	}
	defer raw.Close()

	core := NewInjectorCore(raw, 0x44, 0x46, logf) // defaults D/F until phone HELLO

	listener, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", *port))
	if err != nil {
		logf("fatal: listen: %v", err)
		os.Exit(1)
	}

	srv := &server{core: core, logf: logf, listener: listener}

	sigCh := make(chan os.Signal, 2)
	signal.Notify(sigCh, os.Interrupt, syscall.SIGTERM)
	go func() {
		sig := <-sigCh
		logf("received %s - releasing all keys and shutting down", sig)
		srv.Shutdown()
	}()

	logf("USB osu! Touch Controller (Linux companion) starting")
	logf("injection backend: %s", raw.Name())
	logf("listening on 127.0.0.1:%d (reached by phone via adb reverse over USB)", *port)
	if !*noAdb {
		setupAdbReverse(*port, logf)
	}

	if err := srv.run(); err != nil {
		logf("server error: %v", err)
		os.Exit(1)
	}
	core.ReleaseAll()
	logf("stopped - all keys released")
}
