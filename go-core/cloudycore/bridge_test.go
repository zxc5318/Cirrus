package cloudycore

import (
	"encoding/json"
	"fmt"
	"go/ast"
	"go/parser"
	"go/token"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"reflect"
	"regexp"
	"runtime"
	"sort"
	"strings"
	"testing"
)

type fixtureTransport func(*http.Request) (*http.Response, error)

func (f fixtureTransport) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }
func mockHTTP(t *testing.T, reply func(*http.Request) string) {
	t.Helper()
	previous := http.DefaultTransport
	http.DefaultTransport = fixtureTransport(func(r *http.Request) (*http.Response, error) {
		return &http.Response{StatusCode: 200, Header: make(http.Header), Body: io.NopCloser(strings.NewReader(reply(r))), Request: r}, nil
	})
	t.Cleanup(func() { http.DefaultTransport = previous })
}
func decodeJSON(t *testing.T, raw string, err error, target any) {
	t.Helper()
	if err != nil {
		t.Fatal(err)
	}
	if err := json.Unmarshal([]byte(raw), target); err != nil {
		t.Fatal(err)
	}
}
func TestInitAndSession(t *testing.T) {
	dir := t.TempDir()
	if err := os.WriteFile(filepath.Join(dir, "session"), []byte("MUSIC_U=saved; __csrf=token"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := Init(dir); err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(GetCookieHeader(), "MUSIC_U=saved") {
		t.Fatal("session not restored")
	}
	client := engine.client
	if err := Init(dir); err != nil || engine.client != client {
		t.Fatal("Init is not idempotent")
	}
	invalid := filepath.Join(dir, "file")
	if err := os.WriteFile(invalid, []byte("x"), 0600); err != nil {
		t.Fatal(err)
	}
	if err := Init(filepath.Join(invalid, "child")); err == nil {
		t.Fatal("expected invalid directory error")
	}
	if err := Init(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	if GetCookieHeader() != "" {
		t.Fatal("cookies leaked across data directories")
	}
}
func TestLoginPersistenceAndProfile(t *testing.T) {
	dir := t.TempDir()
	if err := Init(dir); err != nil {
		t.Fatal(err)
	}
	mockHTTP(t, func(r *http.Request) string {
		switch r.URL.Path {
		case "/api/nuser/account/get":
			return `{"code":200,"profile":{"userId":42,"nickname":"云","avatarUrl":"avatar"}}`
		case "/api/v1/user/detail/42":
			return `{"code":200,"level":7,"listenSongs":123,"profile":{"backgroundUrl":"background","signature":"hello","vipType":11}}`
		default:
			t.Errorf("unexpected request %s", r.URL)
			return `{"code":500}`
		}
	})
	raw, err := LoginWithCookieJSON("MUSIC_U=new-session; __csrf=new-token")
	var p dtoUserProfile
	decodeJSON(t, raw, err, &p)
	if p.UserId != 42 || !p.IsLoggedIn || p.Level != 7 || p.ListenSongs != 123 || p.BackgroundUrl != "background" || p.VipType != 11 {
		t.Fatalf("profile: %+v", p)
	}
	b, err := os.ReadFile(filepath.Join(dir, "session"))
	if err != nil || !strings.Contains(string(b), "MUSIC_U=new-session") {
		t.Fatalf("session: %q %v", b, err)
	}
	if runtime.GOOS != "windows" {
		st, err := os.Stat(filepath.Join(dir, "session"))
		if err != nil || st.Mode().Perm() != 0600 {
			t.Fatal("session permissions must be 0600")
		}
	}
}
func TestParseLyricsRawJSON(t *testing.T) {
	cases := []struct {
		name, lrc, yrc, translation, roman, ttml string
		timed, trans, rom, instrumental          bool
		count                                    int
	}{
		{name: "empty", count: 0},
		{name: "LRC", lrc: "[00:01.00]你好\n[00:03.00]世界", translation: "[00:01.00]Hello", roman: "[00:01.00]ni hao", trans: true, rom: true, count: 2},
		{name: "YRC", lrc: "[00:01.00]你好", yrc: "[1000,1000](1000,400,0)你(1400,600,0)好", translation: "[00:01.00]Hello", roman: "[00:01.00]ni hao", timed: true, trans: true, rom: true, count: 1},
		{name: "TTML", lrc: "[00:01.00]Hello world", roman: "[00:01.00]hello", ttml: `<tt xmlns:ttm="http://www.w3.org/ns/ttml#metadata"><body><div><p begin="1s" end="3s"><span begin="1s" end="2s">Hello </span><span begin="2s" end="3s">world</span><span ttm:role="x-translation">你好</span></p></div></body></tt>`, timed: true, trans: true, rom: true, count: 1},
		{name: "invalid TTML falls back", lrc: "[00:01]hello", ttml: "not xml", count: 1},
		{name: "instrumental", lrc: "[00:00]纯音乐，请欣赏", instrumental: true, count: 1},
	}
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			raw, err := ParseLyricsRawJSON(42, tc.lrc, tc.yrc, tc.translation, tc.roman, tc.ttml)
			var data dtoLyricsData
			decodeJSON(t, raw, err, &data)
			if data.SongId != 42 || len(data.Lines) != tc.count || data.HasWordTiming != tc.timed || data.HasTranslation != tc.trans || data.HasRomanization != tc.rom || data.IsInstrumental != tc.instrumental {
				t.Fatalf("unexpected lyrics: %s", raw)
			}
			if data.Lines == nil {
				t.Fatal("lines must be []")
			}
			if tc.name == "YRC" {
				l := data.Lines[0]
				if l.StartMs != 1000 || l.DurationMs != 1000 || l.Words[0].StartMs != 1000 || l.Words[0].DurationMs != 400 || l.Words[1].DurationMs != 600 {
					t.Fatalf("timing units incorrect: %s", raw)
				}
			}
		})
	}
}
func TestModelSchemas(t *testing.T) {
	// Kotlin constructor fields, excluding computed properties such as artistText.
	cases := []struct {
		name   string
		value  any
		fields string
	}{
		{"Artist", dtoArtist{}, "id name coverUrl"},
		{"Album", dtoAlbum{}, "id name coverUrl artistName publishTime size"},
		{"Track", trackDTOFixture(), "id title artists album durationMs coverUrl fee isLocal localUri isCloud cloudFileName cloudFileSize qualityTag reason"},
		{"Playlist", dtoPlaylist{Tracks: []dtoTrack{}}, "id name coverUrl description creatorName creatorId trackCount playCount subscribed tracks"},
		{"UserProfile", dtoUserProfile{}, "userId nickname avatarUrl backgroundUrl signature vipType level listenSongs isLoggedIn"},
		{"SongUrlResult", dtoSongUrlResult{Type: "mp3"}, "id url bitrate size type level isTrial"},
		{"LyricWord", dtoLyricWord{}, "startMs durationMs text"},
		{"LyricLine", dtoLyricLine{Words: []dtoLyricWord{}}, "startMs durationMs text translation romanization words"},
		{"LyricsData", lyricsDTO(0, nil), "songId lines isInstrumental hasWordTiming hasTranslation hasRomanization"},
		{"CommentItem", dtoCommentItem{}, "commentId userId nickname avatarUrl content timeStr likedCount liked"},
		{"SearchResult", dtoSearchResult{Songs: []dtoTrack{}, Playlists: []dtoPlaylist{}, Albums: []dtoAlbum{}, Artists: []dtoArtist{}}, "songs playlists albums artists"},
		{"QrLoginKey", dtoQrLoginKey{}, "unikey qrUrl"},
		{"QrPollResult", dtoQrPollResult{Status: "ERROR"}, "status message nickname avatarUrl"},
		{"CloudDriveState", dtoCloudDriveState{Tracks: []dtoTrack{}}, "usedSizeBytes maxSizeBytes count tracks"},
		{"WeeklyReportItem", dtoWeeklyReportItem{Track: trackDTOFixture()}, "track playCount score"},
	}
	reference, refErr := os.ReadFile(filepath.Join("..", "..", "cloudy-android-go", "app", "src", "main", "java", "com", "cloudy", "android", "model", "Models.kt"))
	for _, tc := range cases {
		t.Run(tc.name, func(t *testing.T) {
			raw, err := marshal(tc.value)
			var object map[string]any
			decodeJSON(t, raw, err, &object)
			got := make([]string, 0, len(object))
			for k, v := range object {
				got = append(got, k)
				if v == nil {
					t.Errorf("%s is null", k)
				}
			}
			want := strings.Fields(tc.fields)
			sort.Strings(got)
			sort.Strings(want)
			if !reflect.DeepEqual(got, want) {
				t.Fatalf("fields %v, want %v", got, want)
			}
			if refErr == nil {
				re := regexp.MustCompile(`(?s)data class ` + tc.name + `\((.*?)\n\)`)
				match := re.FindStringSubmatch(string(reference))
				if len(match) != 2 {
					t.Fatalf("Kotlin class %s missing", tc.name)
				}
				names := regexp.MustCompile(`val\s+(\w+)\s*:`).FindAllStringSubmatch(match[1], -1)
				fields := make([]string, 0, len(names))
				for _, n := range names {
					fields = append(fields, n[1])
				}
				sort.Strings(fields)
				if !reflect.DeepEqual(got, fields) {
					t.Fatalf("Models.kt fields %v differ from JSON %v", fields, got)
				}
			}
		})
	}
	if refErr != nil {
		t.Log("Models.kt unavailable; checked pinned constructor schemas")
	}
}
func trackDTOFixture() dtoTrack { return dtoTrack{Artists: []dtoArtist{}} }
func TestCoreVersion(t *testing.T) {
	if CoreVersion() != "Cloudy Go Core (nya-owo/cloudy)" {
		t.Fatal(CoreVersion())
	}
}
func TestMobileSignatures(t *testing.T) {
	f, err := parser.ParseFile(token.NewFileSet(), "bridge.go", nil, 0)
	if err != nil {
		t.Fatal(err)
	}
	allowed := map[string]bool{"string": true, "int": true, "int64": true, "bool": true, "float64": true, "error": true}
	count := 0
	for _, d := range f.Decls {
		switch d := d.(type) {
		case *ast.GenDecl:
			for _, spec := range d.Specs {
				if typ, ok := spec.(*ast.TypeSpec); ok && typ.Name.IsExported() {
					t.Errorf("exported DTO %s", typ.Name)
				}
			}
		case *ast.FuncDecl:
			if !d.Name.IsExported() {
				continue
			}
			count++
			for _, list := range []*ast.FieldList{d.Type.Params, d.Type.Results} {
				if list == nil {
					continue
				}
				for _, field := range list.List {
					id, ok := field.Type.(*ast.Ident)
					if !ok || !allowed[id.Name] {
						t.Errorf("%s has unsupported signature", d.Name)
					}
				}
			}
		}
	}
	if count != 34 {
		t.Errorf("exported functions: %d, want 34", count)
	}
}
func TestWeeklyReportUsesWeekData(t *testing.T) {
	if err := Init(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	mockHTTP(t, func(r *http.Request) string {
		if r.URL.Path != "/api/v1/play/record" {
			t.Errorf("unexpected %s", r.URL)
		}
		if err := r.ParseForm(); err != nil {
			t.Fatal(err)
		}
		if r.Form.Get("type") != "1" || r.Form.Get("uid") != "42" {
			t.Errorf("wrong period: %v", r.Form)
		}
		return `{"code":200,"weekData":[{"song":{"id":7,"name":"Weekly","ar":[],"al":{}},"playCount":8,"score":99}],"allData":[]}`
	})
	raw, err := GetWeeklyReportJSON(42)
	var rows []dtoWeeklyReportItem
	decodeJSON(t, raw, err, &rows)
	if len(rows) != 1 || rows[0].Track.Id != 7 || rows[0].PlayCount != 8 {
		t.Fatal(raw)
	}
}
func TestSongURLFallbackAndMetadata(t *testing.T) {
	if err := Init(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	calls := 0
	mockHTTP(t, func(r *http.Request) string {
		if r.URL.Path != "/eapi/song/enhance/player/url/v1" {
			t.Errorf("unexpected %s", r.URL)
		}
		calls++
		if calls == 1 {
			return `{"code":200,"data":[{"id":7,"code":200,"url":"https://example.test/audio","type":"opus"}]}`
		}
		return `{"code":200,"data":[{"id":7,"code":200,"url":"https://example.test/audio.mp3","br":192000,"size":12345,"type":"mp3","level":"higher","freeTrialInfo":null}]}`
	})
	raw, err := GetSongUrlJSON(7, "exhigh")
	var stream dtoSongUrlResult
	decodeJSON(t, raw, err, &stream)
	if calls != 2 || stream.Id != 7 || stream.Bitrate != 192000 || stream.Size != 12345 || stream.Level != "higher" || stream.IsTrial {
		t.Fatalf("calls=%d %s", calls, raw)
	}
	if _, err := GetSongUrlJSON(7, "invalid"); err == nil {
		t.Fatal("invalid quality accepted")
	}
}
func TestTrialRemainsUnavailable(t *testing.T) {
	if err := Init(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	calls := 0
	mockHTTP(t, func(r *http.Request) string {
		calls++
		return `{"code":200,"data":[{"id":7,"code":200,"url":"https://example.test/trial.mp3","freeTrialInfo":{"start":0,"end":30}}]}`
	})
	if _, err := GetSongUrlJSON(7, "exhigh"); err == nil {
		t.Fatal("trial URL escaped upstream protection")
	}
	if calls != 1 {
		t.Fatalf("trial retried %d times", calls)
	}
}
func TestGetLyricsUsesNativeParser(t *testing.T) {
	if err := Init(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	mockHTTP(t, func(r *http.Request) string {
		switch r.URL.Path {
		case "/api/song/lyric":
			return `{"code":200,"lrc":{"lyric":"[00:01]你好"}}`
		case "/eapi/song/lyric/v1":
			return `{"code":200,"yrc":{"lyric":"[1000,1000](1000,400,0)你(1400,600,0)好"},"ytlrc":{"lyric":"[00:01]Hello"},"yromlrc":{"lyric":"[00:01]ni hao"}}`
		default:
			t.Errorf("unexpected %s", r.URL)
			return `{"code":500}`
		}
	})
	raw, err := GetLyricsJSON(7)
	var data dtoLyricsData
	decodeJSON(t, raw, err, &data)
	if !data.HasWordTiming || !data.HasTranslation || !data.HasRomanization || data.Lines[0].Words[1].DurationMs != 600 {
		t.Fatal(raw)
	}
}
func TestQrStatusMapping(t *testing.T) {
	if err := Init(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	code := 800
	mockHTTP(t, func(r *http.Request) string {
		if r.URL.Path != "/eapi/login/qrcode/client/login" {
			t.Errorf("unexpected %s", r.URL)
		}
		return strings.ReplaceAll(`{"code":CODE,"message":"scan","nickname":"云","avatarUrl":"avatar"}`, "CODE", fmt.Sprint(code))
	})
	for c, status := range map[int]string{800: "EXPIRED", 801: "WAITING_SCAN", 802: "WAITING_CONFIRM", 999: "ERROR"} {
		code = c
		raw, err := PollQrLoginJSON("key")
		var result dtoQrPollResult
		decodeJSON(t, raw, err, &result)
		if result.Status != status || result.Nickname != "云" {
			t.Fatal(raw)
		}
	}
	// A confirmed login must persist the cookie, and report storage failure.
	code = 803
	if _, err := PollQrLoginJSON("key"); err == nil {
		t.Fatal("confirmed login without session cookie accepted")
	}
}
func TestCloudDriveMappingAndPartialDeletion(t *testing.T) {
	if err := Init(t.TempDir()); err != nil {
		t.Fatal(err)
	}
	partial := false
	mockHTTP(t, func(r *http.Request) string {
		switch r.URL.Path {
		case "/api/v1/cloud/get":
			return `{"code":200,"size":"1024","maxSize":"4096","hasMore":false,"data":[{"songId":100,"fileName":"original.flac","fileSize":1024,"simpleSong":{"id":7,"name":"Cloud","ar":[],"al":{}}}]}`
		case "/eapi/cloud/del":
			if partial {
				return `{"code":200,"succIds":[],"failIds":[100]}`
			}
			return `{"code":200,"succIds":[100]}`
		default:
			t.Errorf("unexpected %s", r.URL)
			return `{"code":500}`
		}
	})
	raw, err := GetCloudDriveSongsJSON(10, 0)
	var drive dtoCloudDriveState
	decodeJSON(t, raw, err, &drive)
	if drive.Count != 1 || drive.UsedSizeBytes != 1024 || drive.MaxSizeBytes != 4096 || !drive.Tracks[0].IsCloud || drive.Tracks[0].CloudFileName != "original.flac" || drive.Tracks[0].CloudFileSize != 1024 {
		t.Fatal(raw)
	}
	partial = true
	if ok, err := DeleteCloudSongs("7"); err == nil || ok {
		t.Fatal("partial deletion succeeded")
	}
	partial = false
	if ok, err := DeleteCloudSongs("7"); err != nil || !ok {
		t.Fatalf("file ID mapping: %v %v", ok, err)
	}
	if len(engine.cloudFiles) != 0 {
		t.Fatal("deleted file mapping retained")
	}
}
func TestCSVValidation(t *testing.T) {
	for _, raw := range []string{"", ",", "-1", "0", "abc", "9223372036854775808"} {
		if _, err := idsCSV(raw); err == nil {
			t.Errorf("accepted %q", raw)
		}
	}
	ids, err := idsCSV(" 7,8, ")
	if err != nil || !reflect.DeepEqual(ids, []int64{7, 8}) {
		t.Fatalf("%v %v", ids, err)
	}
}
