// checkmodes: reads a squashfs image back with the pure-Go reader and
// prints every entry's Unix mode. Verifies exec bits survived packing
// (critical for AppRun and the companion binary inside an AppImage).
package main

import (
	"fmt"
	"io/fs"
	"os"

	"github.com/KarpelesLab/squashfs"
)

func main() {
	if len(os.Args) != 2 {
		fmt.Fprintf(os.Stderr, "usage: %s <image.squashfs>\n", os.Args[0])
		os.Exit(2)
	}
	sb, err := squashfs.Open(os.Args[1])
	if err != nil {
		fmt.Fprintln(os.Stderr, "open:", err)
		os.Exit(1)
	}
	err = fs.WalkDir(sb, ".", func(path string, d fs.DirEntry, err error) error {
		if err != nil {
			return err
		}
		info, err := d.Info()
		if err != nil {
			return err
		}
		fmt.Printf("%04o  %s\n", info.Mode().Perm(), path)
		return nil
	})
	if err != nil {
		fmt.Fprintln(os.Stderr, "walk:", err)
		os.Exit(1)
	}
}
