package platformlive

import (
	"fmt"
	"io"
	"net/http"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
)

// kuaishouURLGroups 画质分组展开为候选线路的逻辑测试。
func TestKuaishouExpandQualityGroups(t *testing.T) {
	groups := newKuaishouURLGroups()
	// 最佳画质（蓝光 level=3）：单一 CDN 两条不同地址，去重后 2 条。
	groups.add(kuaishouQualityKey{level: 3, name: "蓝光"}, LiveStreamCandidate{CDN: "蓝光CDN", URL: "https://a.example.com/1.flv", Protocol: "flv"})
	groups.add(kuaishouQualityKey{level: 3, name: "蓝光"}, LiveStreamCandidate{CDN: "蓝光CDN", URL: "https://a.example.com/2.flv", Protocol: "flv"})
	// 高清（level=2）
	groups.add(kuaishouQualityKey{level: 2, name: "高清"}, LiveStreamCandidate{CDN: "高清CDN", URL: "https://a.example.com/3.flv", Protocol: "flv"})
	// 标清（level=1）
	groups.add(kuaishouQualityKey{level: 1, name: "标清"}, LiveStreamCandidate{CDN: "标清CDN", URL: "https://a.example.com/4.flv", Protocol: "flv"})

	best, _ := groups.best()
	candidates := kuaishouExpandQualityGroups(groups, best)

	// 最佳档 2 条 + 高清 1 + 标清 1 = 4 条
	if len(candidates) != 4 {
		t.Fatalf("candidates = %+v", candidates)
	}
	// 首条是最佳画质默认线路，CDN 名不带后缀
	if candidates[0].CDN != "蓝光CDN" {
		t.Fatalf("candidates[0].CDN = %q, want 蓝光CDN", candidates[0].CDN)
	}
	// 其余档位 CDN 名带画质后缀，按 level 降序
	if candidates[2].CDN != "高清CDN·高清" {
		t.Fatalf("candidates[2].CDN = %q", candidates[2].CDN)
	}
	if candidates[3].CDN != "标清CDN·标清" {
		t.Fatalf("candidates[3].CDN = %q", candidates[3].CDN)
	}
}

func TestKuaishouExpandQualityGroupsSingleQuality(t *testing.T) {
	groups := newKuaishouURLGroups()
	groups.add(kuaishouQualityKey{level: 3, name: "蓝光"}, LiveStreamCandidate{CDN: "蓝光CDN", URL: "https://a.example.com/1.flv", Protocol: "flv"})
	best, _ := groups.best()
	candidates := kuaishouExpandQualityGroups(groups, best)
	if len(candidates) != 1 || candidates[0].CDN != "蓝光CDN" {
		t.Fatalf("candidates = %+v", candidates)
	}
}

func TestKuaishouExpandQualityGroupsEmpty(t *testing.T) {
	groups := newKuaishouURLGroups()
	best, _ := groups.best()
	if got := kuaishouExpandQualityGroups(groups, best); got != nil {
		t.Fatalf("got = %+v, want nil", got)
	}
}

// kuaishouCategoryTransport 伪造分类接口响应并统计请求数。
// fullAll=true 时每个父分类都返回满页（30 条），逼翻页走到预算上限；
// 否则只有 type=1 返回满页，其余首页即空（正常分类的真实形态）。
type kuaishouCategoryTransport struct {
	requests int32
	fullAll  bool
}

func (tr *kuaishouCategoryTransport) RoundTrip(req *http.Request) (*http.Response, error) {
	atomic.AddInt32(&tr.requests, 1)
	query := req.URL.Query()
	full := tr.fullAll || query.Get("type") == "1"
	items := make([]string, 0, 30)
	if full {
		for i := 0; i < 30; i++ {
			items = append(items, fmt.Sprintf(
				`{"id":"%s-p%s-%d","name":"分类%s-p%s-%d"}`,
				query.Get("type"), query.Get("page"), i, query.Get("type"), query.Get("page"), i))
		}
	}
	body := `{"data":{"list":[` + strings.Join(items, ",") + `]}}`
	return &http.Response{
		StatusCode: http.StatusOK,
		Header:     http.Header{"Content-Type": []string{"application/json"}},
		Body:       io.NopCloser(strings.NewReader(body)),
	}, nil
}

// PC-7 回归：全局请求预算封顶。所有父分类都返回满页时，
// 一次建树总请求数必须恰好停在预算值，且静态父分类表仍完整登记。
func TestKuaishouCategoryTreeGlobalBudget(t *testing.T) {
	resolver := newKuaishouResolver(10, "", "")
	transport := &kuaishouCategoryTransport{fullAll: true}
	resolver.session.client.Transport = transport

	parents, categories, err := resolver.GetCategoryTree()
	if err != nil {
		t.Fatalf("GetCategoryTree: %v", err)
	}
	if got := atomic.LoadInt32(&transport.requests); got != int32(kuaishouCategoryTotalRequestBudget) {
		t.Fatalf("总请求数 %d，want 预算 %d", got, kuaishouCategoryTotalRequestBudget)
	}
	if len(parents) != len(kuaishouParentCategories) {
		t.Fatalf("父分类应全部登记：%d/%d", len(parents), len(kuaishouParentCategories))
	}
	wantCategories := kuaishouCategoryTotalRequestBudget * 30
	if len(categories) != wantCategories {
		t.Fatalf("子分类数 %d，want %d", len(categories), wantCategories)
	}
}

// PC-7 回归：单父分类页数封顶。只有 type=1 持续返回满页时，
// 它最多翻 kuaishouCategoryMaxPagesPerParent 页；其余父分类首页空列表即停。
func TestKuaishouCategoryTreePerParentPageCap(t *testing.T) {
	resolver := newKuaishouResolver(10, "", "")
	transport := &kuaishouCategoryTransport{}
	resolver.session.client.Transport = transport

	parents, categories, err := resolver.GetCategoryTree()
	if err != nil {
		t.Fatalf("GetCategoryTree: %v", err)
	}
	wantRequests := kuaishouCategoryMaxPagesPerParent + (len(kuaishouParentCategories) - 1)
	if got := int(atomic.LoadInt32(&transport.requests)); got != wantRequests {
		t.Fatalf("总请求数 %d，want %d", got, wantRequests)
	}
	if len(parents) != len(kuaishouParentCategories) {
		t.Fatalf("父分类数 %d，want %d", len(parents), len(kuaishouParentCategories))
	}
	wantCategories := kuaishouCategoryMaxPagesPerParent * 30
	if len(categories) != wantCategories {
		t.Fatalf("type=1 子分类数 %d，want %d", len(categories), wantCategories)
	}
}

// PC-1 回归守卫：cookie 状态（cookieObj/cookie/kww）的读写必须全部持锁。
// 旧实现裸读写 map 会触发 fatal: concurrent map read and map write（不可 recover，
// 整进程崩溃）；-race 下本用例若去掉 r.mu 即报数据竞争。
func TestKuaishouCookieStateConcurrency(t *testing.T) {
	resolver := newKuaishouResolver(10, "seed=1", "")
	var wg sync.WaitGroup
	for worker := 0; worker < 8; worker++ {
		wg.Add(1)
		go func(worker int) {
			defer wg.Done()
			for round := 0; round < 100; round++ {
				resolver.mergeResponseCookies(map[string]string{
					fmt.Sprintf("k%d", worker): fmt.Sprintf("v%d-%d", worker, round),
				})
				if headers := resolver.headers(""); headers["Cookie"] == "" && round > 0 {
					t.Errorf("headers 缺少 Cookie 头")
				}
				_ = resolver.cookieHeader()
			}
		}(worker)
	}
	wg.Wait()
	if resolver.cookieHeader() == "" {
		t.Fatal("并发合并后 Cookie 头不应为空")
	}
}
