package platformlive

// PC-5 回归：WBI 密钥缓存必须带 TTL（12h）。
// 旧实现 wbiKeysLoaded 一旦置位就永久缓存，B 站密钥实际按天轮换，
// 过期后 signedGet 每次都要「签名请求失败 → 裸参重试」双发请求。

import (
	"fmt"
	"net/url"
	"strings"
	"testing"
)

func TestBilibiliWbiKeysTTLRefresh(t *testing.T) {
	now := int64(1700000000)
	navCalls := 0
	r := newBilibiliResolver(10, "")
	r.nowFn = func() int64 { return now }
	r.getJSONFn = func(rawURL string, params url.Values) (map[string]interface{}, error) {
		if !strings.Contains(rawURL, "/nav") {
			return map[string]interface{}{}, nil
		}
		navCalls++
		return map[string]interface{}{"data": map[string]interface{}{"wbi_img": map[string]interface{}{
			"img_url": fmt.Sprintf("https://s1.hdslb.com/bfs/wbi/key%d.png", navCalls),
			"sub_url": fmt.Sprintf("https://s1.hdslb.com/bfs/wbi/sub%d.png", navCalls),
		}}}, nil
	}

	// 首次获取 + TTL 内重复调用：只应打一次 nav。
	img1, sub1, err := r.getWbiKeys()
	if err != nil {
		t.Fatalf("首次获取 WBI 密钥失败：%v", err)
	}
	if img1 != "key1" || sub1 != "sub1" {
		t.Fatalf("密钥解析错误：img=%q sub=%q", img1, sub1)
	}
	if _, err := r.wbiSignedParams(url.Values{"room_id": {"123"}}); err != nil {
		t.Fatalf("签名参数失败：%v", err)
	}
	if navCalls != 1 {
		t.Fatalf("TTL 内应命中缓存，nav 取数 %d 次，want 1", navCalls)
	}

	// 推进到 TTL 边界前 1 秒：仍然命中缓存。
	now += bilibiliWbiKeysMaxAge - 1
	if _, _, err := r.getWbiKeys(); err != nil {
		t.Fatalf("边界内获取失败：%v", err)
	}
	if navCalls != 1 {
		t.Fatalf("TTL 边界内不应重取，nav 取数 %d 次，want 1", navCalls)
	}

	// 越过 12h：必须重取，且拿到的是新密钥。
	now += 2
	img2, sub2, err := r.getWbiKeys()
	if err != nil {
		t.Fatalf("过期后获取失败：%v", err)
	}
	if navCalls != 2 {
		t.Fatalf("超过 TTL 应重取密钥，nav 取数 %d 次，want 2", navCalls)
	}
	if img2 != "key2" || sub2 != "sub2" {
		t.Fatalf("重取后应更新为新密钥：img=%q sub=%q", img2, sub2)
	}

	// 重取刷新时间戳：再推进不足 TTL 仍命中缓存。
	now += bilibiliWbiKeysMaxAge - 1
	if _, _, err := r.getWbiKeys(); err != nil {
		t.Fatalf("刷新后获取失败：%v", err)
	}
	if navCalls != 2 {
		t.Fatalf("重取后 TTL 应重新计时，nav 取数 %d 次，want 2", navCalls)
	}
}
