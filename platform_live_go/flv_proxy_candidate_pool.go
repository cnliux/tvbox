package platformlive

// 「一起看」候选池质量记忆（仅 huya-yqk / douyu-yqk 两档生效，通用档绝不经过本文件）。
//
// 真机 10 分钟长跑（192.168.1.37 / Android 7.1.2）实测两类风暴形态：
//  1. 开局抖动：候选池里第三方线路主机（cfss.cc）的 TLS 证书链在旧系统信任库上
//     确定性校验失败（x509: certificate signed by unknown authority），每轮换线都
//     会再次撞上它，白白消耗极短会话与硬失败配额——虎牙、斗鱼日志里都出现过；
//  2. 全池风暴：个别房间所有线路稳态会话都只有 2~4s（虎牙 11342412：10 分钟 31 次
//     重连、4 次换线仍不收敛）。斗鱼虽「短段永不换线」，但健康房间的退避减半 +
//     立即重连配额被 ≥4s 会话反复重置，同样可能在一条线路上高速抖动。
//
// 对策（全部按 URL 主机名记账，主机在多次重新解析间稳定，且同主机的默认/移动端
// 变体共享证书链，TLS 判定天然一致）：
//  - x509/TLS 信任失败的主机在本代理生命周期内永久跳过，resolveCandidate 命中时
//    自动替补为历史表现最好的健康主机；
//  - 每次会话结束按主机记录最长会话，供替补择优；
//  - 风暴模式：整池无健康线路时放宽短段退避上限（×4，封顶 30s）并抑制立即重连，
//    把高速轮转降速为低频试探。风暴判据按平台分档，互不借用：
//    虎牙 = 自上次健康会话以来累计**换线**次数（CDN 易抖，换线是风暴信号）；
//    斗鱼 = 自上次健康会话以来累计**短会话**次数（信任线路不换线，短段连击才是
//    风暴信号）。任何一次健康会话（≥15s）立即解除。

import (
	"strings"
	"sync"
	"time"
)

const (
	// 健康会话判定：单段交付 ≥ 该毫秒数说明该主机当前可用，
	// 清零各风暴连击计数并解除风暴模式（与斗鱼 adaptive 的 15s 健康线取值一致）。
	poolStormHealthyMs = int64(15000)
	// 虎牙风暴阈值：自上次健康会话以来累计换线次数。默认候选池约 4~6 条主机，
	// 4 次意味着整池轮转一圈仍无健康线路。
	poolHuyaSwitchThreshold = 4
	// 斗鱼风暴阈值：自上次健康会话以来累计短会话次数。斗鱼不换线，8 次短段
	// （2~4s 会话 + 退避）约对应 1~2 分钟持续抖动，即判为风暴。
	poolDouyuShortThreshold = 8
	// 风暴模式下短段退避上限的放大倍数与绝对封顶。
	poolStormBackoffMultiplier = 4
	poolStormBackoffCap        = 30 * time.Second
)

// poolEnabledForTuning 报告该调档是否启用候选池质量记忆。
// 只有虎牙/斗鱼两档有真机实测的线路质量与证书信任问题；通用档平台
// 不预设任何线路假设，行为与历史完全一致。
func poolEnabledForTuning(name string) bool {
	return name == "huya-yqk" || name == "douyu-yqk"
}

func (p *flvProxy) usesCandidatePool() bool {
	return poolEnabledForTuning(p.tuning.name)
}

// candidatePool 是单个 flvProxy（= 一个房间）的候选池质量记忆。
// 并发安全：写入方是 streamLoop 单协程与 resolveCandidate（含预建协程），
// 读取方还包括 statsJSON 监控采样。
type candidatePool struct {
	mu sync.Mutex
	// URL 主机名 → 该主机交付过的最长会话（毫秒）。
	hostBestMs map[string]int64
	// x509/TLS 信任校验失败的主机：设备信任库的确定性结论，永久跳过。
	tlsBadHosts map[string]bool
	// 自上次健康会话以来的累计换线次数（虎牙风暴判据）。
	switchStreak int
	// 自上次健康会话以来的累计短会话次数（斗鱼风暴判据）。
	shortStreak int
	// 风暴模式：放宽短段退避上限、抑制立即重连。
	storm bool
	// 监控计数：resolveCandidate 因主机被拉黑而替补的次数。
	tlsSkips int64
}

// isTLSTrustError 判断上游错误是否为证书信任/TLS 校验类确定性失败。
// 这类失败与网络瞬态无关，同一主机在本网段、本设备上重试必然复现。
func isTLSTrustError(err error) bool {
	if err == nil {
		return false
	}
	s := err.Error()
	return strings.Contains(s, "x509:") ||
		strings.Contains(s, "certificate is not yet valid") ||
		strings.Contains(s, "certificate has expired") ||
		strings.Contains(s, "tls: failed to verify certificate")
}

// noteSession 在一段上游会话正常结束后按主机记录最长会话；
// 达到健康线的会话清零所有风暴连击并解除风暴模式。
func (pool *candidatePool) noteSession(host string, sessionMs int64) {
	if host == "" {
		return
	}
	pool.mu.Lock()
	defer pool.mu.Unlock()
	if pool.hostBestMs == nil {
		pool.hostBestMs = make(map[string]int64)
	}
	if sessionMs > pool.hostBestMs[host] {
		pool.hostBestMs[host] = sessionMs
	}
	if sessionMs >= poolStormHealthyMs {
		pool.switchStreak = 0
		pool.shortStreak = 0
		pool.storm = false
	}
}

// noteShort 登记一次短会话（斗鱼风暴判据：信任线路不换线，短段连击即风暴信号）。
func (pool *candidatePool) noteShort() {
	pool.mu.Lock()
	defer pool.mu.Unlock()
	pool.shortStreak++
	if pool.shortStreak >= poolDouyuShortThreshold {
		pool.storm = true
	}
}

// noteSwitch 登记一次候选换线（虎牙风暴判据：整池轮转无健康线路即风暴）。
func (pool *candidatePool) noteSwitch() {
	pool.mu.Lock()
	defer pool.mu.Unlock()
	pool.switchStreak++
	if pool.switchStreak >= poolHuyaSwitchThreshold {
		pool.storm = true
	}
}

// stormActive 报告当前是否处于风暴模式。
func (pool *candidatePool) stormActive() bool {
	pool.mu.Lock()
	defer pool.mu.Unlock()
	return pool.storm
}

// stormBackoffMax 按风暴状态修正短段退避上限：风暴模式放大 4 倍、封顶 30s。
func (pool *candidatePool) stormBackoffMax(max time.Duration) time.Duration {
	if !pool.stormActive() {
		return max
	}
	scaled := max * poolStormBackoffMultiplier
	if scaled > poolStormBackoffCap {
		return poolStormBackoffCap
	}
	return scaled
}

// noteTLSFailure 把 TLS 信任校验失败的主机永久拉黑（本代理生命周期内）。
func (pool *candidatePool) noteTLSFailure(host string) {
	if host == "" {
		return
	}
	pool.mu.Lock()
	defer pool.mu.Unlock()
	if pool.tlsBadHosts == nil {
		pool.tlsBadHosts = make(map[string]bool)
	}
	pool.tlsBadHosts[host] = true
}

// substitute 在请求的下标命中被拉黑主机时，把下标替补为候选列表里表现最好的
// 健康主机（历史最长会话优先，全都没有历史时取列表顺序首个健康主机）。
// 返回 (新下标, 是否发生替补)；全部主机都被拉黑时不替补（至少保留尝试机会）。
func (pool *candidatePool) substitute(candidates []LiveStreamCandidate, index int) (int, bool) {
	if index < 0 || index >= len(candidates) {
		return index, false
	}
	pool.mu.Lock()
	defer pool.mu.Unlock()
	if !pool.tlsBadHosts[hostnameOf(candidates[index].URL)] {
		return index, false
	}
	best, bestMs := -1, int64(-1)
	for i := range candidates {
		host := hostnameOf(candidates[i].URL)
		if pool.tlsBadHosts[host] {
			continue
		}
		if ms := pool.hostBestMs[host]; ms > bestMs {
			best, bestMs = i, ms
		}
	}
	if best < 0 || best == index {
		return index, false
	}
	pool.tlsSkips++
	return best, true
}

// tlsSkipsSnapshot 返回替补次数（监控用）。
func (pool *candidatePool) tlsSkipsSnapshot() int64 {
	pool.mu.Lock()
	defer pool.mu.Unlock()
	return pool.tlsSkips
}
