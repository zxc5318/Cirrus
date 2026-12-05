// Package cloudycore exposes the Cloudy Go engine as UTF-8 JSON for gomobile.
package cloudycore

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"path/filepath"
	"strconv"
	"strings"
	"sync"
	"time"

	"netease-music-mygo/internal/lyrics"
	"netease-music-mygo/internal/netease"
	"netease-music-mygo/internal/wordlyrics"
)

type dtoArtist struct {
	Id       int64  `json:"id"`
	Name     string `json:"name"`
	CoverUrl string `json:"coverUrl"`
}

type dtoAlbum struct {
	Id          int64  `json:"id"`
	Name        string `json:"name"`
	CoverUrl    string `json:"coverUrl"`
	ArtistName  string `json:"artistName"`
	PublishTime int64  `json:"publishTime"`
	Size        int    `json:"size"`
}

type dtoTrack struct {
	Id            int64       `json:"id"`
	Title         string      `json:"title"`
	Artists       []dtoArtist `json:"artists"`
	Album         dtoAlbum    `json:"album"`
	DurationMs    int64       `json:"durationMs"`
	CoverUrl      string      `json:"coverUrl"`
	Fee           int         `json:"fee"`
	IsLocal       bool        `json:"isLocal"`
	LocalUri      string      `json:"localUri"`
	IsCloud       bool        `json:"isCloud"`
	CloudFileName string      `json:"cloudFileName"`
	CloudFileSize int64       `json:"cloudFileSize"`
	QualityTag    string      `json:"qualityTag"`
	Reason        string      `json:"reason"`
}

type dtoPlaylist struct {
	Id          int64      `json:"id"`
	Name        string     `json:"name"`
	CoverUrl    string     `json:"coverUrl"`
	Description string     `json:"description"`
	CreatorName string     `json:"creatorName"`
	CreatorId   int64      `json:"creatorId"`
	TrackCount  int        `json:"trackCount"`
	PlayCount   int64      `json:"playCount"`
	Subscribed  bool       `json:"subscribed"`
	Tracks      []dtoTrack `json:"tracks"`
}

type dtoUserProfile struct {
	UserId        int64  `json:"userId"`
	Nickname      string `json:"nickname"`
	AvatarUrl     string `json:"avatarUrl"`
	BackgroundUrl string `json:"backgroundUrl"`
	Signature     string `json:"signature"`
	VipType       int    `json:"vipType"`
	Level         int    `json:"level"`
	ListenSongs   int    `json:"listenSongs"`
	IsLoggedIn    bool   `json:"isLoggedIn"`
}

type dtoSongUrlResult struct {
	Id      int64  `json:"id"`
	Url     string `json:"url"`
	Bitrate int    `json:"bitrate"`
	Size    int64  `json:"size"`
	Type    string `json:"type"`
	Level   string `json:"level"`
	IsTrial bool   `json:"isTrial"`
}

type dtoLyricWord struct {
	StartMs    int64  `json:"startMs"`
	DurationMs int64  `json:"durationMs"`
	Text       string `json:"text"`
}

type dtoLyricLine struct {
	StartMs      int64          `json:"startMs"`
	DurationMs   int64          `json:"durationMs"`
	Text         string         `json:"text"`
	Translation  string         `json:"translation"`
	Romanization string         `json:"romanization"`
	Words        []dtoLyricWord `json:"words"`
}

type dtoLyricsData struct {
	SongId          int64          `json:"songId"`
	Lines           []dtoLyricLine `json:"lines"`
	IsInstrumental  bool           `json:"isInstrumental"`
	HasWordTiming   bool           `json:"hasWordTiming"`
	HasTranslation  bool           `json:"hasTranslation"`
	HasRomanization bool           `json:"hasRomanization"`
}

type dtoCommentItem struct {
	CommentId  int64  `json:"commentId"`
	UserId     int64  `json:"userId"`
	Nickname   string `json:"nickname"`
	AvatarUrl  string `json:"avatarUrl"`
	Content    string `json:"content"`
	TimeStr    string `json:"timeStr"`
	LikedCount int    `json:"likedCount"`
	Liked      bool   `json:"liked"`
}

type dtoSearchResult struct {
	Songs     []dtoTrack    `json:"songs"`
	Playlists []dtoPlaylist `json:"playlists"`
	Albums    []dtoAlbum    `json:"albums"`
	Artists   []dtoArtist   `json:"artists"`
}

type dtoQrLoginKey struct {
	Unikey string `json:"unikey"`
	QrUrl  string `json:"qrUrl"`
}

type dtoQrPollResult struct {
	Status    string `json:"status"`
	Message   string `json:"message"`
	Nickname  string `json:"nickname"`
	AvatarUrl string `json:"avatarUrl"`
}

type dtoCloudDriveState struct {
	UsedSizeBytes int64      `json:"usedSizeBytes"`
	MaxSizeBytes  int64      `json:"maxSizeBytes"`
	Count         int        `json:"count"`
	Tracks        []dtoTrack `json:"tracks"`
}

type dtoWeeklyReportItem struct {
	Track     dtoTrack `json:"track"`
	PlayCount int      `json:"playCount"`
	Score     int      `json:"score"`
}

var engine struct {
	sync.Mutex
	client     *netease.Client
	dir        string
	cloudFiles map[int64]int64
}

// Init selects private app storage and restores cookies without network access.
// Calls are serialized because the upstream engine shares one cookie jar.
func Init(dataDir string) error {
	engine.Lock()
	defer engine.Unlock()
	if dataDir != "" {
		var err error
		dataDir, err = filepath.Abs(dataDir)
		if err != nil {
			return err
		}
	}
	if engine.client != nil && engine.dir == dataDir {
		return nil
	}
	c, err := netease.NewAndroidClient(dataDir)
	if err != nil {
		return err
	}
	engine.client, engine.dir = c, dataDir
	engine.cloudFiles = make(map[int64]int64)
	return nil
}

func withClient(f func(*netease.Client) (any, error)) (string, error) {
	engine.Lock()
	defer engine.Unlock()
	if engine.client == nil {
		return "", errors.New("cloudycore: call Init first")
	}
	v, err := f(engine.client)
	if err != nil {
		return "", err
	}
	return marshal(v)
}
func marshal(v any) (string, error) { b, err := json.Marshal(v); return string(b), err }
func idsCSV(csv string) ([]int64, error) {
	ids := make([]int64, 0)
	for _, part := range strings.Split(csv, ",") {
		if strings.TrimSpace(part) == "" {
			continue
		}
		id, err := strconv.ParseInt(strings.TrimSpace(part), 10, 64)
		if err != nil || id <= 0 {
			return nil, fmt.Errorf("invalid song ID %q", part)
		}
		ids = append(ids, id)
	}
	if len(ids) == 0 {
		return nil, errors.New("at least one song ID is required")
	}
	return ids, nil
}
func pageLimit(n int) int {
	if n <= 0 {
		return 30
	}
	return min(n, 1000)
}
func artistDTO(a netease.Artist) dtoArtist { return dtoArtist{Id: a.ID, Name: a.Name} }
func albumDTO(a netease.Album) dtoAlbum    { return dtoAlbum{Id: a.ID, Name: a.Name, CoverUrl: a.PicURL} }
func albumProfileDTO(a netease.AlbumProfile) dtoAlbum {
	d := albumDTO(a.Album)
	d.ArtistName, d.PublishTime, d.Size = a.ArtistNames(), a.PublishTime, a.Size
	return d
}
func trackDTO(t netease.Track) dtoTrack {
	a := make([]dtoArtist, len(t.Artists))
	for i, ar := range t.Artists {
		a[i] = artistDTO(ar)
	}
	return dtoTrack{Id: t.ID, Title: t.Name, Artists: a, Album: albumDTO(t.Album), DurationMs: t.Duration, CoverUrl: t.Album.PicURL, Fee: t.Fee, IsLocal: t.LocalPath != "", LocalUri: t.LocalPath, Reason: t.Reason}
}
func tracksDTO(ts []netease.Track) []dtoTrack {
	out := make([]dtoTrack, len(ts))
	for i, t := range ts {
		out[i] = trackDTO(t)
	}
	return out
}
func playlistDTO(p netease.Playlist) dtoPlaylist {
	return dtoPlaylist{Id: p.ID, Name: p.Name, CoverUrl: p.Cover(), Description: p.Description, CreatorName: p.Creator.Nickname, CreatorId: p.Creator.UserID, TrackCount: p.TrackCount, PlayCount: int64(p.PlayCount), Subscribed: p.Subscribed, Tracks: tracksDTO(p.Tracks)}
}
func playlistsDTO(ps []netease.Playlist) []dtoPlaylist {
	out := make([]dtoPlaylist, len(ps))
	for i, p := range ps {
		out[i] = playlistDTO(p)
	}
	return out
}
func profileDTO(c *netease.Client) (any, error) {
	p, err := c.UserProfile()
	if err != nil {
		return nil, err
	}
	if p == nil {
		return dtoUserProfile{}, nil
	}
	return dtoUserProfile{UserId: p.UserID, Nickname: p.Nickname, AvatarUrl: p.AvatarURL, BackgroundUrl: p.BackgroundURL, Signature: p.Signature, VipType: p.VIPType, Level: p.Level, ListenSongs: p.ListenSongs, IsLoggedIn: true}, nil
}

func GetUserProfileJSON() (string, error)     { return withClient(profileDTO) }
func RefreshLoginStatusJSON() (string, error) { return withClient(profileDTO) }
func GetCookieHeader() string {
	engine.Lock()
	defer engine.Unlock()
	if engine.client == nil {
		return ""
	}
	return engine.client.CookieHeader()
}
func CreateQrLoginKeyJSON() (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		key, err := netease.QRKey()
		return dtoQrLoginKey{Unikey: key, QrUrl: netease.LoginURL(key)}, err
	})
}
func PollQrLoginJSON(unikey string) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		code, msg, nick, avatar, err := netease.QRCheck(unikey)
		if err != nil {
			return nil, err
		}
		status := "ERROR"
		switch code {
		case netease.QRExpired:
			status = "EXPIRED"
		case netease.QRWaiting:
			status = "WAITING_SCAN"
		case netease.QRScanned:
			status = "WAITING_CONFIRM"
		case netease.QRConfirmed:
			if err := netease.SaveSession(); err != nil {
				return nil, err
			}
			engine.cloudFiles = make(map[int64]int64)
			status = "SUCCESS"
		}
		return dtoQrPollResult{Status: status, Message: msg, Nickname: nick, AvatarUrl: avatar}, nil
	})
}
func LoginWithCookieJSON(cookieString string) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		if _, err := netease.ImportCookie(cookieString); err != nil {
			return nil, err
		}
		engine.cloudFiles = make(map[int64]int64)
		return profileDTO(c)
	})
}
func Logout() error {
	_, err := withClient(func(c *netease.Client) (any, error) {
		netease.Logout()
		engine.cloudFiles = make(map[int64]int64)
		return true, nil
	})
	return err
}

func GetDailyRecommendSongsJSON() (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		v, err := netease.DailySongs()
		if err != nil {
			return nil, err
		}
		return tracksDTO(v), nil
	})
}

func GetPersonalFmJSON() (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		v, err := netease.PersonalFM(netease.FMDefault)
		if err != nil {
			return nil, err
		}
		return tracksDTO(v), nil
	})
}

func GetTopPlaylistsJSON(cat string, limit int) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		v, err := netease.CategoryPlaylists(cat, pageLimit(limit))
		if err != nil {
			return nil, err
		}
		return playlistsDTO(v), nil
	})
}

func GetPlaylistDetailJSON(playlistId int64) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		v, err := netease.PlaylistDetail(playlistId)
		if err != nil {
			return nil, err
		}
		return playlistDTO(*v), nil
	})
}

func GetAlbumDetailJSON(albumId int64) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		v, err := netease.AlbumDetail(albumId)
		if err != nil {
			return nil, err
		}
		return struct {
			Album  dtoAlbum   `json:"album"`
			Tracks []dtoTrack `json:"tracks"`
		}{albumProfileDTO(*v), tracksDTO(v.Songs)}, nil
	})
}

func GetArtistTopSongsJSON(artistId int64) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		v, err := netease.ArtistDetail(artistId)
		if err != nil {
			return nil, err
		}
		return struct {
			Artist dtoArtist  `json:"artist"`
			Tracks []dtoTrack `json:"tracks"`
		}{dtoArtist{Id: v.ID, Name: v.Name, CoverUrl: v.Avatar}, tracksDTO(v.Songs)}, nil
	})
}
func GetRecommendPlaylistsJSON(limit int) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		ps, err := netease.RecommendedPlaylists()
		if err != nil {
			return nil, err
		}
		return playlistsDTO(ps[:min(len(ps), pageLimit(limit))]), nil
	})
}

// Tags may be NetEase tag IDs or exact names. The upstream API persists
// the selection on the account, just as Cloudy's desktop style picker does.
func GetStyleRecommendSongsJSON(tagsCSV string) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		if strings.TrimSpace(tagsCSV) != "" {
			categories, err := netease.StyleCategories()
			if err != nil {
				return nil, err
			}
			var category int64
			tags := make([]int64, 0)
			for _, raw := range strings.Split(tagsCSV, ",") {
				token := strings.TrimSpace(raw)
				if token == "" {
					continue
				}
				found := false
				for _, cat := range categories {
					for _, tag := range cat.Tags {
						if token == tag.Name || token == strconv.FormatInt(tag.ID, 10) {
							if len(tags) > 0 && category != cat.ID {
								return nil, errors.New("style tags must belong to one category")
							}
							category = cat.ID
							tags = append(tags, tag.ID)
							found = true
							break
						}
					}
					if found {
						break
					}
				}
				if !found {
					return nil, fmt.Errorf("unknown style tag %q", token)
				}
			}
			if len(tags) > 0 {
				if err := netease.SaveStyleTags(category, tags); err != nil {
					return nil, err
				}
			}
		}
		v, err := netease.DailyStyleSongs()
		return tracksDTO(v.Songs), err
	})
}

func GetPrivateRadarTracksJSON() (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		// NetEase's personalized private-radar playlist resolves for the current cookie.
		p, err := netease.PlaylistDetail(3136952023)
		if err != nil {
			return nil, err
		}
		return tracksDTO(p.Tracks), nil
	})
}
func GetWeeklyReportJSON(userId int64) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		rows, err := c.WeeklyRanking(userId)
		if err != nil {
			return nil, err
		}
		out := make([]dtoWeeklyReportItem, len(rows))
		for i, r := range rows {
			out[i] = dtoWeeklyReportItem{Track: trackDTO(r.Track), PlayCount: r.Plays, Score: r.Score}
		}
		return out, nil
	})
}
func GetUserPlaylistsJSON(userId int64) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		made, saved, err := netease.UserPlaylists(userId)
		return playlistsDTO(append(made, saved...)), err
	})
}
func GetSongDetailsJSON(songIdsCSV string) (string, error) {
	ids, err := idsCSV(songIdsCSV)
	if err != nil {
		return "", err
	}
	return withClient(func(c *netease.Client) (any, error) {
		v, err := netease.SongDetails(ids)
		return tracksDTO(v), err
	})
}
func GetLikedSongIdsJSON(userId int64) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		ids, err := netease.LikedIDs(userId)
		if ids == nil {
			ids = []int64{}
		}
		return ids, err
	})
}
func ToggleLikeSong(songId int64, like bool) (bool, error) {
	_, err := withClient(func(c *netease.Client) (any, error) { return true, netease.Like(songId, like) })
	return err == nil, err
}
func GetRecentSongsJSON(limit int) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		plays, err := netease.RecentPlays(pageLimit(limit))
		if err != nil {
			return nil, err
		}
		out := make([]dtoTrack, len(plays))
		for i, p := range plays {
			out[i] = trackDTO(p.Track)
		}
		return out, nil
	})
}
func GetSongUrlJSON(songId int64, qualityLevel string) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		if qualityLevel == "" {
			qualityLevel = "exhigh"
		}
		index := -1
		for i, level := range netease.Levels {
			if level == qualityLevel {
				index = i
				break
			}
		}
		if index < 0 {
			return nil, fmt.Errorf("unknown quality level %q", qualityLevel)
		}
		var last error
		for i := index; i >= 0; i-- {
			stream, err := netease.SongURL(songId, netease.Levels[i])
			if err == nil {
				// The real core rejects trial URLs, so every returned stream is whole.
				return dtoSongUrlResult{Id: songId, Url: stream.URL, Bitrate: stream.Bitrate, Size: stream.Size, Type: stream.Type, Level: stream.Level}, nil
			}
			last = err
			if errors.Is(err, netease.ErrUnavailable) {
				break
			}
		}
		return nil, last
	})
}
func rawLines(lrc, yrc, translation, roman, ttml string) []lyrics.Line {
	lines := lyrics.AddRoman(lyrics.Build(lrc, translation, yrc), roman)
	if strings.TrimSpace(ttml) != "" {
		if more := lyrics.ParseTTML([]byte(ttml)); len(more) > 0 {
			lines = lyrics.KeepTranslations(more, lines)
		}
	}
	return lines
}
func lyricsDTO(songId int64, lines []lyrics.Line) dtoLyricsData {
	out := dtoLyricsData{SongId: songId, Lines: make([]dtoLyricLine, len(lines))}
	for i, l := range lines {
		words := make([]dtoLyricWord, len(l.Words))
		for j, w := range l.Words {
			words[j] = dtoLyricWord{StartMs: w.Start.Milliseconds(), DurationMs: max(int64(0), (w.End - w.Start).Milliseconds()), Text: w.Text}
		}
		out.Lines[i] = dtoLyricLine{StartMs: l.At.Milliseconds(), DurationMs: max(int64(0), (l.End - l.At).Milliseconds()), Text: l.Text, Translation: l.Translation, Romanization: l.Roman, Words: words}
		out.HasWordTiming = out.HasWordTiming || l.Timed && len(l.Words) > 0
		out.HasTranslation = out.HasTranslation || l.Translation != ""
		out.HasRomanization = out.HasRomanization || l.Roman != ""
		text := strings.ToLower(strings.TrimSpace(l.Text))
		out.IsInstrumental = out.IsInstrumental || strings.Contains(text, "纯音乐") || text == "instrumental" || strings.Contains(text, "此歌曲为没有填词的纯音乐")
	}
	return out
}
func ParseLyricsRawJSON(songId int64, lrc string, yrc string, tlyric string, romalrc string, ttml string) (string, error) {
	return marshal(lyricsDTO(songId, rawLines(lrc, yrc, tlyric, romalrc, ttml)))
}
func GetLyricsJSON(songId int64) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		raw, err := netease.LyricsWithRoman(songId)
		lines := rawLines(raw.LRC, raw.YRC, raw.Translation, raw.Roman, "")
		// Keep native YRC timing. For line-only songs use Cloudy's AMLL/Kugou lookup.
		if raw.YRC == "" {
			song := wordlyrics.Song{ID: songId}
			if tracks, detailErr := netease.SongDetails([]int64{songId}); detailErr == nil && len(tracks) > 0 {
				tr := tracks[0]
				song.Name, song.Length = tr.Name, tr.Length()
				for _, ar := range tr.Artists {
					song.Artists = append(song.Artists, ar.Name)
				}
			}
			ctx, cancel := context.WithTimeout(context.Background(), 25*time.Second)
			defer cancel()
			if more, _ := wordlyrics.Find(ctx, song); len(more) > 0 && (len(lines) == 0 || lyrics.Agrees(more, lines)) {
				lines = lyrics.KeepTranslations(more, lines)
			}
		}
		if err != nil && len(lines) == 0 {
			return nil, err
		}
		result := lyricsDTO(songId, lines)
		result.IsInstrumental = result.IsInstrumental || raw.IsInstrumental
		return result, nil
	})
}
func GetHotSearchKeywordsJSON() (string, error) {
	return withClient(func(c *netease.Client) (any, error) { return c.HotKeywords() })
}
func GetSearchSuggestionsJSON(keyword string) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		s, err := netease.SearchSuggest(keyword)
		if err != nil {
			return nil, err
		}
		out := make([]string, 0)
		seen := map[string]bool{}
		add := func(v string) {
			if v != "" && !seen[v] {
				out = append(out, v)
				seen[v] = true
			}
		}
		order := s.Order
		if len(order) == 0 {
			order = []string{"songs", "artists", "albums", "playlists"}
		}
		for _, kind := range order {
			switch kind {
			case "songs":
				for _, v := range s.Songs {
					add(v.Name)
				}
			case "artists":
				for _, v := range s.Artists {
					add(v.Name)
				}
			case "albums":
				for _, v := range s.Albums {
					add(v.Name)
				}
			case "playlists":
				for _, v := range s.Playlists {
					add(v.Name)
				}
			}
		}
		return out, nil
	})
}
func SearchJSON(keyword string, searchType int, limit int, offset int) (string, error) {
	switch netease.SearchType(searchType) {
	case netease.SearchSongs, netease.SearchAlbums, netease.SearchArtists, netease.SearchPlaylists:
	default:
		return "", fmt.Errorf("unsupported search type %d", searchType)
	}
	return withClient(func(c *netease.Client) (any, error) {
		r, err := netease.SearchPage(keyword, netease.SearchType(searchType), pageLimit(limit), max(0, offset))
		if err != nil {
			return nil, err
		}
		out := dtoSearchResult{Songs: tracksDTO(r.Songs), Playlists: playlistsDTO(r.Playlists), Albums: make([]dtoAlbum, len(r.Albums)), Artists: make([]dtoArtist, len(r.Artists))}
		for i, a := range r.Albums {
			out.Albums[i] = albumProfileDTO(a)
		}
		for i, a := range r.Artists {
			out.Artists[i] = dtoArtist{Id: a.ID, Name: a.Name, CoverUrl: a.Avatar}
		}
		return out, nil
	})
}
func GetCloudDriveSongsJSON(limit int, offset int) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		drive, err := netease.CloudSongs()
		if err != nil {
			return nil, err
		}
		start := min(max(0, offset), len(drive.Songs))
		end := start + min(pageLimit(limit), len(drive.Songs)-start)
		tracks := tracksDTO(drive.Songs[start:end])
		for i, tr := range drive.Songs[start:end] {
			fileID, size := drive.File(tr)
			engine.cloudFiles[tr.ID] = fileID
			tracks[i].IsCloud, tracks[i].CloudFileSize = true, size
			tracks[i].CloudFileName = drive.FileName(tr.ID)
		}
		return dtoCloudDriveState{UsedSizeBytes: drive.Used, MaxSizeBytes: drive.Max, Count: len(drive.Songs), Tracks: tracks}, nil
	})
}
func DeleteCloudSongs(songIdsCSV string) (bool, error) {
	ids, err := idsCSV(songIdsCSV)
	if err != nil {
		return false, err
	}
	_, err = withClient(func(c *netease.Client) (any, error) {
		fileIDs := make([]int64, len(ids))
		for i, id := range ids {
			fileIDs[i] = id
			if mapped, ok := engine.cloudFiles[id]; ok {
				fileIDs[i] = mapped
			}
		}
		deleted, err := netease.CloudDelete(fileIDs)
		if err != nil {
			return nil, err
		}
		have := make(map[int64]bool, len(deleted))
		for _, id := range deleted {
			have[id] = true
		}
		for _, id := range fileIDs {
			if !have[id] {
				return nil, fmt.Errorf("cloud deletion incomplete: file %d was not deleted", id)
			}
		}
		for playable, fileID := range engine.cloudFiles {
			if have[fileID] {
				delete(engine.cloudFiles, playable)
			}
		}
		return true, nil
	})
	return err == nil, err
}
func GetSongCommentsJSON(songId int64, limit int, offset int) (string, error) {
	return withClient(func(c *netease.Client) (any, error) {
		tr := netease.Track{ID: songId}
		comments, err := netease.ThreadComments(tr.Thread(), max(0, offset), pageLimit(limit))
		if err != nil {
			return nil, err
		}
		out := make([]dtoCommentItem, len(comments.Latest))
		for i, v := range comments.Latest {
			out[i] = dtoCommentItem{CommentId: v.ID, UserId: v.User.ID, Nickname: v.User.Nickname, AvatarUrl: v.User.AvatarURL, Content: v.Content, TimeStr: time.UnixMilli(v.Time).UTC().Format(time.RFC3339), LikedCount: v.LikedCount, Liked: v.Liked}
		}
		return out, nil
	})
}
func PostSongComment(songId int64, content string) (bool, error) {
	_, err := withClient(func(c *netease.Client) (any, error) {
		tr := netease.Track{ID: songId}
		_, err := netease.AddComment(tr.Thread(), content)
		return true, err
	})
	return err == nil, err
}
func CoreVersion() string { return "Cloudy Go Core (nya-owo/cloudy)" }
