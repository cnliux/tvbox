package com.github.catvod.net;

import androidx.annotation.NonNull;

import com.github.catvod.bean.Doh;
import com.github.catvod.utils.Util;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import okhttp3.Dns;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.dnsoverhttps.DnsOverHttps;

/**
 * catvod（jar 站点）网络栈的 DNS 实现：静态 hosts 覆盖 + DoH。
 *
 * <p>与 FongMi 上游的差异（均为增强，不改变默认行为）：
 * <ul>
 *   <li>DoH 查询客户端显式设置 connect/read/call 超时：上游用裸 {@code new OkHttpClient()}，
 *       端点不可达时按默认 10s 超时串行等待；</li>
 *   <li>支持多模板候选（{@link #setDohs(List)}）：按声明顺序尝试，判定不可达的下标在本进程内不再重试，
 *       全部失败后回落系统 DNS，而不是让整条解析链失败。</li>
 * </ul>
 * 未调用 {@link #setDoh(Doh)}/{@link #setDohs(List)} 时行为与接线前完全一致（只用系统 DNS）。
 */
public class OkDns implements Dns {

    /** 单条 DoH 查询的硬上限：端点被墙时不能拖住整条解析链。 */
    private static final long DOH_CONNECT_TIMEOUT_SECONDS = 5;
    private static final long DOH_READ_TIMEOUT_SECONDS = 5;
    private static final long DOH_CALL_TIMEOUT_SECONDS = 10;

    private final ConcurrentHashMap<String, String> map;
    private volatile Supplier<Doh> supplier;
    private volatile List<DnsOverHttps> dohs = Collections.emptyList();
    /** 本进程内已判定不可达的 DoH 下标，避免每次解析都等一遍超时。 */
    private final Set<Integer> failed = ConcurrentHashMap.newKeySet();

    public OkDns() {
        this.map = new ConcurrentHashMap<>();
    }

    public synchronized void setDoh(Doh item) {
        setDohs(item == null ? Collections.emptyList() : Collections.singletonList(item));
    }

    /** 多模板候选：第一个可用者生效；失败下标在重新设置前不再重试。 */
    public synchronized void setDohs(List<Doh> items) {
        List<DnsOverHttps> built = new ArrayList<>();
        for (Doh item : items) {
            if (item == null) continue;
            HttpUrl url = HttpUrl.parse(item.getUrl());
            if (url == null) continue;
            built.add(new DnsOverHttps.Builder()
                    .client(new OkHttpClient.Builder()
                            .connectTimeout(DOH_CONNECT_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            .readTimeout(DOH_READ_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            .callTimeout(DOH_CALL_TIMEOUT_SECONDS, TimeUnit.SECONDS)
                            .build())
                    .url(url)
                    .bootstrapDnsHosts(item.getHosts())
                    .build());
        }
        this.dohs = built;
        this.failed.clear();
        this.supplier = null;
    }

    public synchronized void setDoh(Supplier<Doh> supplier) {
        this.supplier = supplier;
    }

    /** 清除 DoH（切换订阅/配置无 doh 段时恢复系统 DNS，避免上一份配置的 DoH 残留）。 */
    public synchronized void clearDoh() {
        this.dohs = Collections.emptyList();
        this.failed.clear();
        this.supplier = null;
    }

    public void clear() {
        map.clear();
    }

    public void addAll(List<String> hosts) {
        map.putAll(hosts.stream().filter(Objects::nonNull).map(host -> host.split("=", 2)).filter(splits -> splits.length == 2).collect(Collectors.toMap(s -> s[0].trim(), s -> s[1].trim(), (oldHost, newHost) -> newHost)));
    }

    private String get(String hostname) {
        String target = map.get(hostname);
        if (target != null) return target;
        for (Map.Entry<String, String> entry : map.entrySet()) if (Util.containOrMatch(hostname, entry.getKey())) return entry.getValue();
        return hostname;
    }

    @NonNull
    @Override
    public List<InetAddress> lookup(@NonNull String hostname) throws UnknownHostException {
        Supplier<Doh> supplier = this.supplier;
        if (supplier != null) initDoh(supplier);
        List<DnsOverHttps> list = this.dohs;
        String target = get(hostname);
        if (list.isEmpty()) return Dns.SYSTEM.lookup(target);
        UnknownHostException last = null;
        for (int i = 0; i < list.size(); i++) {
            if (failed.contains(i)) continue;
            try {
                List<InetAddress> result = list.get(i).lookup(target);
                if (!result.isEmpty()) return result;
            } catch (UnknownHostException error) {
                last = error;
                failed.add(i);
            }
        }
        // DoH 全部不可用时回落系统 DNS（与 FALLBACK 语义一致，而不是直接让解析失败）。
        try {
            return Dns.SYSTEM.lookup(target);
        } catch (UnknownHostException systemError) {
            throw last != null ? last : systemError;
        }
    }

    private synchronized void initDoh(Supplier<Doh> supplier) {
        if (supplier != this.supplier) return;
        setDoh(supplier.get());
    }
}
