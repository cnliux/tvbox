package platformlive

import (
	"errors"
	"testing"
	"time"
)

func poolCandidates(urls ...string) []LiveStreamCandidate {
	list := make([]LiveStreamCandidate, 0, len(urls))
	for _, u := range urls {
		list = append(list, LiveStreamCandidate{CDN: "line", URL: u, Protocol: "flv"})
	}
	return list
}

func TestIsTLSTrustError(t *testing.T) {
	if isTLSTrustError(nil) {
		t.Fatal("nil must not be a TLS trust error")
	}
	// 真机观测形态（pullSegment 以「上游拉流失败：%s」保留原始文本）。
	real := errors.New(`上游拉流失败：Get "https://cfss.cc/live.flv": tls: failed to verify certificate: x509: certificate signed by unknown authority`)
	if !isTLSTrustError(real) {
		t.Fatal("x509 unknown-authority must be a TLS trust error")
	}
	if !isTLSTrustError(errors.New("x509: certificate has expired")) {
		t.Fatal("expired cert must be a TLS trust error")
	}
	if isTLSTrustError(errors.New("上游 HTTP 403")) {
		t.Fatal("HTTP status error must not be a TLS trust error")
	}
	if isTLSTrustError(errors.New("connection reset by peer")) {
		t.Fatal("transient network error must not be a TLS trust error")
	}
}

func TestCandidatePoolSubstituteSkipsTLSBadHost(t *testing.T) {
	var pool candidatePool
	cands := poolCandidates(
		"https://cfss.cc/live1.flv",
		"https://good.example/live2.flv",
		"https://other.example/live3.flv",
	)
	// 未拉黑时不替补。
	if idx, ok := pool.substitute(cands, 0); ok || idx != 0 {
		t.Fatalf("clean pool must not substitute: idx=%d ok=%v", idx, ok)
	}
	pool.noteTLSFailure("cfss.cc")
	idx, ok := pool.substitute(cands, 0)
	if !ok || idx != 1 {
		t.Fatalf("tls-bad host must substitute to first healthy: idx=%d ok=%v", idx, ok)
	}
	// 健康主机自身不受影响。
	if idx, ok := pool.substitute(cands, 1); ok || idx != 1 {
		t.Fatalf("healthy host must not substitute: idx=%d ok=%v", idx, ok)
	}
	// 替补按历史最长会话择优。
	pool.noteSession("other.example", 3000)
	pool.noteSession("good.example", 1000)
	if idx, _ := pool.substitute(cands, 0); idx != 2 {
		t.Fatalf("substitute must prefer best-history host, got idx=%d", idx)
	}
	if pool.tlsSkipsSnapshot() != 2 {
		t.Fatalf("tlsSkips = %d, want 2", pool.tlsSkipsSnapshot())
	}
	// 越界下标不 panic、不替补。
	if idx, ok := pool.substitute(cands, 9); ok || idx != 9 {
		t.Fatalf("out-of-range index must pass through: idx=%d ok=%v", idx, ok)
	}
}

func TestCandidatePoolSubstituteAllBadKeepsOriginal(t *testing.T) {
	var pool candidatePool
	cands := poolCandidates("https://a.example/x.flv", "https://b.example/y.flv")
	pool.noteTLSFailure("a.example")
	pool.noteTLSFailure("b.example")
	// 全池拉黑时不替补：至少保留尝试机会，避免彻底无源。
	if idx, ok := pool.substitute(cands, 0); ok || idx != 0 {
		t.Fatalf("all-bad pool must keep original: idx=%d ok=%v", idx, ok)
	}
}

// 虎牙风暴判据：换线连击。
func TestCandidatePoolHuyaStormViaSwitches(t *testing.T) {
	var pool candidatePool
	for i := 0; i < poolHuyaSwitchThreshold-1; i++ {
		pool.noteSwitch()
	}
	if pool.stormActive() {
		t.Fatal("storm must not activate below threshold")
	}
	pool.noteSwitch()
	if !pool.stormActive() {
		t.Fatal("storm must activate at threshold")
	}
	// 风暴模式：退避上限放大 4 倍，封顶 30s。
	if got := pool.stormBackoffMax(5 * time.Second); got != 20*time.Second {
		t.Fatalf("storm backoffMax = %s, want 20s", got)
	}
	if got := pool.stormBackoffMax(10 * time.Second); got != 30*time.Second {
		t.Fatalf("storm backoffMax must cap at 30s, got %s", got)
	}
	// 健康会话（≥15s）解除风暴并清零连击。
	pool.noteSession("good.example", poolStormHealthyMs)
	if pool.stormActive() {
		t.Fatal("healthy session must clear storm")
	}
	if got := pool.stormBackoffMax(5 * time.Second); got != 5*time.Second {
		t.Fatalf("non-storm backoffMax must be unchanged, got %s", got)
	}
	// 短会话不清零连击，只累积主机历史。
	pool.noteSession("good.example", 2000)
	pool.noteSwitch()
	if pool.stormActive() {
		t.Fatal("one switch after reset must not re-enter storm")
	}
}

// 斗鱼风暴判据：短段连击（斗鱼短段永不换线，换线计数不适用）。
func TestCandidatePoolDouyuStormViaShorts(t *testing.T) {
	var pool candidatePool
	for i := 0; i < poolDouyuShortThreshold-1; i++ {
		pool.noteShort()
	}
	if pool.stormActive() {
		t.Fatal("douyu storm must not activate below threshold")
	}
	pool.noteShort()
	if !pool.stormActive() {
		t.Fatal("douyu storm must activate at short threshold")
	}
	// 斗鱼默认退避 2s/8s：风暴期上限 8s→30s（8×4=32 触封顶）。
	if got := pool.stormBackoffMax(8 * time.Second); got != 30*time.Second {
		t.Fatalf("douyu storm backoffMax = %s, want 30s cap", got)
	}
	// 健康会话同时清零短段连击。
	pool.noteSession("hw-h5.example", poolStormHealthyMs)
	if pool.stormActive() {
		t.Fatal("healthy session must clear douyu short-streak storm")
	}
}

func TestCandidatePoolGating(t *testing.T) {
	// 候选池只挂在虎牙/斗鱼两档；通用档平台绝不经过本机制。
	if !poolEnabledForTuning("huya-yqk") || !poolEnabledForTuning("douyu-yqk") {
		t.Fatal("huya/douyu must use candidate pool")
	}
	if poolEnabledForTuning(siteTuningFor("bilibili").name) {
		t.Fatal("generic site must not use candidate pool")
	}
	// 档位名是 streamLoop 门控的唯一依据：三档名必须互异且与门控字符串一致。
	if got := siteTuningFor("huya").name; got != "huya-yqk" {
		t.Fatalf("huya tuning name = %q", got)
	}
	if got := siteTuningFor("douyu").name; got != "douyu-yqk" {
		t.Fatalf("douyu tuning name = %q", got)
	}
}
