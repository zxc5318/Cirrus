package netease

import (
	"net/http/cookiejar"
	"os"
	"sync"
)

var androidStorage struct {
	sync.RWMutex
	dir string
}

// SetAndroidDataDir selects the application's private filesDir. Call before requests.
func SetAndroidDataDir(dir string) {
	androidStorage.Lock()
	androidStorage.dir = dir
	androidStorage.Unlock()
}

func getAndroidDataDir() (string, error) {
	androidStorage.RLock()
	dir := androidStorage.dir
	androidStorage.RUnlock()
	if dir == "" {
		dir = os.TempDir()
	}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return "", err
	}
	return dir, nil
}

// Client is the mobile entry point to the original package-level core.
// The HTTP cookie jar and request engine remain shared by the process.
type Client struct{}

// NewAndroidClient switches private storage and restores its saved session.
func NewAndroidClient(dir string) (*Client, error) {
	storageDir := dir
	if storageDir == "" {
		storageDir = os.TempDir()
	}
	if err := os.MkdirAll(storageDir, 0o700); err != nil {
		return nil, err
	}
	jar, err := cookiejar.New(nil)
	if err != nil {
		return nil, err
	}
	SetAndroidDataDir(dir)
	deviceOnce = sync.Once{}
	deviceID = ""
	httpClient.Jar = jar
	RestoreSession()
	return &Client{}, nil
}

// CookieHeader returns the site's cookies without logging their values.
func (c *Client) CookieHeader() string {
	out := ""
	for _, cookie := range httpClient.Jar.Cookies(siteURL) {
		if out != "" {
			out += "; "
		}
		out += cookie.Name + "=" + cookie.Value
	}
	return out
}
