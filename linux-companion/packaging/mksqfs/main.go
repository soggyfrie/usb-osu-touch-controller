// mksqfs: minimal pure-Go squashfs packer for building the AppImage on
// Windows (where no mksquashfs binary is readily available).
//
// Usage: mksqfs <source-dir> <output.squashfs>
//
// Modes are assigned by path because Windows filesystems do not carry the
// Unix exec bit: AppRun and anything under usr/bin/ get 0755, everything
// else 0644, directories 0755. Everything is owned by root (uid/gid 0),
// matching `mksquashfs -all-root`.
package main

import (
	"fmt"
	"io/fs"
	"os"
	"path/filepath"
	"strings"

	"github.com/KarpelesLab/squashfs"
)

func main() {
	if len(os.Args) != 3 {
		fmt.Fprintf(os.Stderr, "usage: %s <source-dir> <output.squashfs>\n", os.Args[0])
		os.Exit(2)
	}
	src, outPath := os.Args[1], os.Args[2]

	out, err := os.Create(outPath)
	if err != nil {
		fatal(err)
	}
	defer out.Close()

	w, err := squashfs.NewWriter(out)
	if err != nil {
		fatal(err)
	}

	err = filepath.WalkDir(src, func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		rel, err := filepath.Rel(src, path)
		if err != nil {
			return err
		}
		if rel == "." {
			return nil
		}
		relSlash := filepath.ToSlash(rel)
		if d.IsDir() {
			return w.AddDirectory(relSlash, 0o755)
		}
		data, err := os.ReadFile(path)
		if err != nil {
			return err
		}
		mode := fs.FileMode(0o644)
		if filepath.Base(path) == "AppRun" || strings.HasPrefix(relSlash, "usr/bin/") {
			mode = 0o755
		}
		return w.AddFile(relSlash, data, mode)
	})
	if err != nil {
		fatal(err)
	}
	if err := w.Finalize(); err != nil {
		fatal(err)
	}
	if err := out.Close(); err != nil {
		fatal(err)
	}
	info, _ := os.Stat(outPath)
	fmt.Printf("wrote %s (%d bytes)\n", outPath, info.Size())
}

func fatal(err error) {
	fmt.Fprintln(os.Stderr, "mksqfs:", err)
	os.Exit(1)
}
