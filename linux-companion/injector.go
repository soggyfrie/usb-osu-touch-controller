package main

import "sync"

// Logf is the printf-style logger used throughout (see logger.Log in main.go).
type Logf func(format string, args ...any)

// RawInjector emits one physical-position key transition by Linux keycode.
type RawInjector interface {
	PressKey(linuxCode int) error
	ReleaseKey(linuxCode int) error
	Close() error
	Name() string
}

// InjectorCore owns slot->VK bindings and per-VK reference counting
// (same key on both slots presses once, releases on last lift), mirroring
// the Windows companion's KeyInjector. Platform backends live in
// injector_linux.go (uinput) and injector_windows.go (stub, dev only).
type InjectorCore struct {
	mu        sync.Mutex
	raw       RawInjector
	slotVk    [2]int
	slotDown  [2]bool
	vkRef     map[int]int
	logf      Logf
}

func NewInjectorCore(raw RawInjector, vk0, vk1 int, logf Logf) *InjectorCore {
	return &InjectorCore{
		raw:     raw,
		slotVk:  [2]int{vk0, vk1},
		vkRef:   map[int]int{},
		logf:    logf,
	}
}

func (c *InjectorCore) VkForSlot(slot int) int {
	c.mu.Lock()
	defer c.mu.Unlock()
	if slot < 0 || slot > 1 {
		return 0
	}
	return c.slotVk[slot]
}

func (c *InjectorCore) SetBindings(vk0, vk1 int) {
	c.mu.Lock()
	defer c.mu.Unlock()
	newVk := [2]int{vk0, vk1}
	for slot := 0; slot < 2; slot++ {
		if c.slotDown[slot] && c.slotVk[slot] != newVk[slot] {
			c.releaseVkLocked(c.slotVk[slot])
			c.slotVk[slot] = newVk[slot]
			c.pressVkLocked(c.slotVk[slot])
		} else {
			c.slotVk[slot] = newVk[slot]
		}
	}
}

func (c *InjectorCore) PressSlot(slot int) bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	if slot < 0 || slot > 1 || c.slotDown[slot] {
		return false
	}
	c.slotDown[slot] = true
	return c.pressVkLocked(c.slotVk[slot])
}

func (c *InjectorCore) ReleaseSlot(slot int) bool {
	c.mu.Lock()
	defer c.mu.Unlock()
	if slot < 0 || slot > 1 || !c.slotDown[slot] {
		return false
	}
	c.slotDown[slot] = false
	return c.releaseVkLocked(c.slotVk[slot])
}

func (c *InjectorCore) ReleaseAll() {
	c.mu.Lock()
	defer c.mu.Unlock()
	for slot := 0; slot < 2; slot++ {
		if c.slotDown[slot] {
			c.slotDown[slot] = false
			c.releaseVkLocked(c.slotVk[slot])
		}
	}
	// Belt and braces against refcount drift.
	for vk := range c.vkRef {
		c.rawReleaseVk(vk)
	}
	c.vkRef = map[int]int{}
}

func (c *InjectorCore) Close() {
	c.ReleaseAll()
	_ = c.raw.Close()
}

func (c *InjectorCore) pressVkLocked(vk int) bool {
	c.vkRef[vk]++
	if c.vkRef[vk] > 1 {
		return false
	}
	return c.rawPressVk(vk)
}

func (c *InjectorCore) releaseVkLocked(vk int) bool {
	n := c.vkRef[vk]
	if n <= 0 {
		delete(c.vkRef, vk)
		return false
	}
	if n > 1 {
		c.vkRef[vk] = n - 1
		return false
	}
	delete(c.vkRef, vk)
	return c.rawReleaseVk(vk)
}

func (c *InjectorCore) rawPressVk(vk int) bool {
	code := LinuxKeycodeForVk(vk)
	if code == 0 {
		c.logf("no Linux keycode for VK 0x" + hex2(vk) + " - key skipped")
		return false
	}
	if err := c.raw.PressKey(code); err != nil {
		c.logf("inject press failed for " + LabelForVk(vk) + ": " + err.Error())
		return false
	}
	return true
}

func (c *InjectorCore) rawReleaseVk(vk int) bool {
	code := LinuxKeycodeForVk(vk)
	if code == 0 {
		return false
	}
	if err := c.raw.ReleaseKey(code); err != nil {
		c.logf("inject release failed for " + LabelForVk(vk) + ": " + err.Error())
		return false
	}
	return true
}

func hex2(v int) string {
	const digits = "0123456789ABCDEF"
	if v < 0 || v > 255 {
		return "??"
	}
	return string([]byte{digits[v>>4], digits[v&0xF]})
}
