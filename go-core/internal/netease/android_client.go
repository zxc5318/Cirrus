package netease

import (
	"fmt"
	"net/url"
)

// MobileProfile includes fields the desktop's small account badge does not use.
type MobileProfile struct {
	Profile
	BackgroundURL string `json:"backgroundUrl"`
	Signature     string `json:"signature"`
	VIPType       int    `json:"vipType"`
	Level         int    `json:"level"`
	ListenSongs   int    `json:"listenSongs"`
}

func (c *Client) UserProfile() (*MobileProfile, error) {
	p, err := Account()
	if err != nil || p == nil {
		return nil, err
	}
	var res struct {
		Profile     MobileProfile `json:"profile"`
		Level       int           `json:"level"`
		ListenSongs int           `json:"listenSongs"`
	}
	if err := get("/api/v1/user/detail/"+fmt.Sprint(p.UserID), nil, &res); err != nil {
		return nil, err
	}
	res.Profile.Profile = *p
	res.Profile.Level, res.Profile.ListenSongs = res.Level, res.ListenSongs
	return &res.Profile, nil
}

func (c *Client) WeeklyRanking(uid int64) ([]Ranked, error) {
	var res struct {
		WeekData []struct {
			Song      Track `json:"song"`
			PlayCount int   `json:"playCount"`
			Score     int   `json:"score"`
		} `json:"weekData"`
	}
	if err := post("/api/v1/play/record", url.Values{"uid": {fmt.Sprint(uid)}, "type": {"1"}}, &res); err != nil {
		return nil, err
	}
	out := make([]Ranked, len(res.WeekData))
	for i, r := range res.WeekData {
		out[i] = Ranked{Track: r.Song, Plays: r.PlayCount, Score: r.Score}
	}
	return out, nil
}

func (c *Client) HotKeywords() ([]string, error) {
	var res struct {
		Result struct {
			Hots []struct {
				First string `json:"first"`
			} `json:"hots"`
		} `json:"result"`
	}
	if err := get("/api/search/hot", nil, &res); err != nil {
		return nil, err
	}
	out := make([]string, len(res.Result.Hots))
	for i, h := range res.Result.Hots {
		out[i] = h.First
	}
	return out, nil
}
