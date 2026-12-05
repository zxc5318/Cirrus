package netease

import (
	"os"
	"path/filepath"
	"runtime"
	"sync"
	"testing"
)

func TestAndroidStorage(t *testing.T) {
	SetAndroidDataDir("")
	t.Cleanup(func() { SetAndroidDataDir("") })
	if dir, err := getAndroidDataDir(); err != nil || dir != os.TempDir() {
		t.Fatalf("fallback %q %v", dir, err)
	}
	dir := filepath.Join(t.TempDir(), "private")
	SetAndroidDataDir(dir)
	if err := writeSession([]byte("MUSIC_U=first")); err != nil {
		t.Fatal(err)
	}
	// Updating an existing file must also keep its permissions private.
	if err := os.Chmod(filepath.Join(dir, "session"), 0644); err != nil {
		t.Fatal(err)
	}
	if err := writeSession([]byte("MUSIC_U=second")); err != nil {
		t.Fatal(err)
	}
	b, err := readSession()
	if err != nil || string(b) != "MUSIC_U=second" {
		t.Fatalf("session: %q %v", b, err)
	}
	if runtime.GOOS != "windows" {
		st, err := os.Stat(filepath.Join(dir, "session"))
		if err != nil || st.Mode().Perm() != 0600 {
			t.Fatal("session must have mode 0600")
		}
	}
	matches, err := filepath.Glob(filepath.Join(dir, ".session-*"))
	if err != nil || len(matches) != 0 {
		t.Fatal("temporary session files remain")
	}
	deleteSession()
	if _, err := readSession(); !os.IsNotExist(err) {
		t.Fatalf("session not deleted: %v", err)
	}
}
func TestAndroidDataDirConcurrentAccess(t *testing.T) {
	dir := t.TempDir()
	t.Cleanup(func() { SetAndroidDataDir("") })
	var group sync.WaitGroup
	for range 20 {
		group.Add(1)
		go func() {
			defer group.Done()
			for range 20 {
				SetAndroidDataDir(dir)
				if _, err := getAndroidDataDir(); err != nil {
					t.Error(err)
				}
			}
		}()
	}
	group.Wait()
}
