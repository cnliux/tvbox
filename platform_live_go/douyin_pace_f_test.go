package platformlive

// douyin_pace_f_test.go —— 房间页 React RSC（self.__pace_f）新格式的离线单测。
// 背景：抖音直播间页改版后内联 "state": JSON 消失，房间数据位于
// self.__pace_f.push([1,"..."]) 分块字符串中；enter API 同时返回空 body。
// getRoomDataByHTML 需同时兼容新旧两种格式。

import (
	"strings"
	"testing"
)

// 按真实页面结构构造的最小 fixture：chunk 内 "room" 对象含 status/stream_url。
func douyinPaceFixtureHTML(roomJSONEscaped string) string {
	return `<html><script>(self.__pace_f=self.__pace_f||[]).push([0])</script>` +
		`<script>self.__pace_f.push([1,"2:I{\"id\":\"1\"}"])</script>` +
		`<script>self.__pace_f.push([1,"` + roomJSONEscaped + `"])</script>` +
		`<script>self.__pace_f.push([1,"9:T1,done"])</script></html>`
}

func buildDouyinRoomChunkEscaped(t *testing.T, roomJSON string) string {
	t.Helper()
	// 把 JSON 文本按 JS 字符串字面量规则转义（\ 与 " 即可覆盖 fixture）
	escaped := strings.ReplaceAll(roomJSON, `\`, `\\`)
	escaped = strings.ReplaceAll(escaped, `"`, `\"`)
	return escaped
}

func TestDouyinGetRoomDataByHTML_PaceFChunkFormat(t *testing.T) {
	roomJSON := `{"$":"L2","room":{"id":"7100","status":2,"title":"测试房间","owner":{"web_rid":"403309276429"},"stream_url":{"flv_pull_url":{"FULL_HD1":"http://pull.example.com/stream.flv"},"hls_pull_url_map":{"FULL_HD1":"http://pull.example.com/stream.m3u8"}}}}`
	html := douyinPaceFixtureHTML(buildDouyinRoomChunkEscaped(t, roomJSON))

	detail, err := parseRoomDataFromHTMLFixture(html)
	if err != nil {
		t.Fatalf("getRoomDataByHTML: %v", err)
	}
	room, ok := detail["room"].(map[string]interface{})
	if !ok {
		t.Fatalf("期望返回 {room:...} 包装，实际: %v", detail)
	}
	res := newDouyinResolver(10, "", "web")
	if res.status(room) != 2 {
		t.Fatalf("期望 status=2，实际: %v", room["status"])
	}
	if room["title"] != "测试房间" {
		t.Fatalf("期望标题保留，实际: %v", room["title"])
	}
	candidates, quality := res.extractPlayCandidates(room)
	if len(candidates) == 0 {
		t.Fatal("期望从 stream_url 提取出播放地址")
	}
	if quality == "" {
		t.Fatal("期望画质名非空")
	}
}

func TestDouyinGetRoomDataByHTML_LegacyStateFormat(t *testing.T) {
	// 旧格式：整页内联 "state":{...}，仍需继续支持（页面可能回退）。
	html := `<html><script>window.__data={"state":{"room":{"status":2,"title":"旧格式","stream_url":{"flv_pull_url":{"SD1":"http://pull.example.com/old.flv"}}}}};</script></html>`

	detail, err := parseRoomDataFromHTMLFixture(html)
	if err != nil {
		t.Fatalf("getRoomDataByHTML: %v", err)
	}
	if _, ok := detail["room"]; !ok {
		t.Fatalf("旧格式期望保留 state 下的 room，实际: %v", detail)
	}
}

func TestDouyinGetRoomDataByHTML_BothFormatsMissing(t *testing.T) {
	html := `<html><body>风控页面，无任何数据</body></html>`
	_, err := parseRoomDataFromHTMLFixture(html)
	if err == nil {
		t.Fatal("两种格式都不存在时应返回错误")
	}
	if !strings.Contains(err.Error(), "页面数据不可用") {
		t.Fatalf("期望保留「页面数据不可用」文案，实际: %v", err)
	}
}

func TestDouyinGetRoomDataByHTML_PaceFChunkWithoutStreamURL(t *testing.T) {
	// chunk 存在但没有 stream_url（例如未开播房间的壳数据）应继续找下一个 chunk。
	roomJSON := `{"room":{"status":4,"title":"未开播"}}`
	html := douyinPaceFixtureHTML(buildDouyinRoomChunkEscaped(t, roomJSON))
	_, err := parseRoomDataFromHTMLFixture(html)
	if err == nil {
		t.Fatal("无 stream_url 数据时应返回错误")
	}
}

// parseRoomDataFromHTMLFixture 供离线单测直接走 HTML 解析路径。
func parseRoomDataFromHTMLFixture(html string) (map[string]interface{}, error) {
	res := newDouyinResolver(10, "", "web")
	_ = res
	return parseRoomDataFromHTML(html)
}
