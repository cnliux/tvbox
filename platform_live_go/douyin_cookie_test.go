package platformlive

import "testing"

// 进房 API 无 ttwid Cookie 时返回空响应（v1.0.77 修复的根因）：
// Cookie 头必须带 "ttwid=" 键名，而非裸值。
func TestDouyinHeadersCookieHasTTwidKey(t *testing.T) {
	res := newDouyinResolver(10, "", "web")

	// 未传用户 Cookie：使用内置默认 ttwid
	headers := res.headers(douyinReferer)
	if !containsCookieKey(headers["Cookie"], "ttwid=") {
		t.Fatalf("default cookie missing ttwid= key: %q", headers["Cookie"])
	}

	// 用户 Cookie 不含 ttwid：应追加默认 ttwid
	res.cookie = "foo=bar; baz=qux"
	headers = res.headers(douyinReferer)
	if !containsCookieKey(headers["Cookie"], "ttwid=") {
		t.Fatalf("user cookie missing appended ttwid=: %q", headers["Cookie"])
	}
	if !containsCookieKey(headers["Cookie"], "foo=bar") {
		t.Fatalf("user cookie lost: %q", headers["Cookie"])
	}

	// 用户 Cookie 已含 ttwid：不重复追加
	res.cookie = "ttwid=ABC; sessionid=XYZ"
	headers = res.headers(douyinReferer)
	if got := headers["Cookie"]; got != "ttwid=ABC; sessionid=XYZ" {
		t.Fatalf("existing ttwid should be preserved verbatim, got %q", got)
	}
}

func containsCookieKey(cookie, key string) bool {
	return len(cookie) >= len(key) && (func() bool {
		for i := 0; i+len(key) <= len(cookie); i++ {
			if cookie[i:i+len(key)] == key {
				return true
			}
		}
		return false
	})()
}
