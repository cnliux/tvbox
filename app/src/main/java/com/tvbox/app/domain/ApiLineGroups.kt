package com.tvbox.app.domain

import androidx.compose.runtime.Immutable

/** 默认组（内置源 + 手动添加的自定义接口）的组标题。 */
const val BUILTIN_GROUP_LABEL = "内置与自定义"

/**
 * 首页源切换列表的「来源分组」：
 * 内置源与手动添加的自定义接口合为一组（[isSubscription] = false），
 * 每条已导入订阅（[SubscriptionSource]）带来的源各自成组（组名 = 订阅名）。
 * 此前切换列表把所有来源混排平铺，看不出某个源来自哪个订阅，也无法按订阅查看。
 */
@Immutable
data class ApiLineGroup(
    /** 组标题；默认组为「内置与自定义」，订阅组为订阅名。 */
    val label: String,
    val isSubscription: Boolean,
    /** 订阅组的 SubscriptionSource.id；默认组为 null。 */
    val subscriptionId: String? = null,
    val lines: List<ApiLine>,
)

/** 筛选器取值：全部（默认）/ 仅内置与自定义 / 仅某个订阅（按 SubscriptionSource.id）。 */
@Immutable
sealed interface ApiLineFilter {
    data object All : ApiLineFilter
    data object Builtin : ApiLineFilter
    data class Subscription(val subscriptionId: String) : ApiLineFilter
}

/**
 * 按 [SubscriptionSource.videoLineIds] 把源切换列表分组：
 * - 订阅组按 [SubscriptionSource] 登记顺序排列；同一条源只归入先命中的订阅组
 *   （不同订阅导入同名站点时 id 稳定相同，避免重复出现）；
 * - 未被任何订阅覆盖的源（内置 + 手动接口）合成默认组，置于最前；
 * - 订阅记录里已失效的 videoLineIds（源被单独删除）静默跳过；
 * - [subscriptionSources] 为空时整体退化为单一默认组（行为与旧版平铺一致）。
 */
fun groupApiLinesBySubscription(
    apiLines: List<ApiLine>,
    subscriptionSources: List<SubscriptionSource>,
): List<ApiLineGroup> {
    val byId = apiLines.associateBy { it.id }
    val assigned = mutableSetOf<String>()
    val subscriptionGroups = subscriptionSources
        .filter { it.enabled }   // 禁用的订阅不出现在首页源分组里
        .mapNotNull { entry ->
        val lines = entry.videoLineIds.mapNotNull { byId[it] }.filter { it.id !in assigned }
        if (lines.isEmpty()) {
            null
        } else {
            lines.forEach { assigned.add(it.id) }
            ApiLineGroup(label = entry.name, isSubscription = true, subscriptionId = entry.id, lines = lines)
        }
    }
    val builtin = apiLines.filter { it.id !in assigned }
    if (builtin.isEmpty() && subscriptionGroups.isEmpty()) return emptyList()
    return buildList {
        if (builtin.isNotEmpty()) {
            add(ApiLineGroup(label = BUILTIN_GROUP_LABEL, isSubscription = false, lines = builtin))
        }
        addAll(subscriptionGroups)
    }
}

/** 按筛选器裁剪分组；[All] 原样返回，[Builtin] 只留默认组，[Subscription] 只留命中订阅组。 */
fun filterApiLineGroups(
    groups: List<ApiLineGroup>,
    filter: ApiLineFilter,
): List<ApiLineGroup> = when (filter) {
    ApiLineFilter.All -> groups
    ApiLineFilter.Builtin -> groups.filterNot { it.isSubscription }
    is ApiLineFilter.Subscription -> groups.filter { it.subscriptionId == filter.subscriptionId }
}
