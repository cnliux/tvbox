package com.tvbox.app.domain

/**
 * 合并多来源渐进搜索结果，按 (apiLineId, movieId) 去重并保持先到先得顺序。
 */
fun mergeMoviesBySourceAndId(existing: List<Movie>, incoming: List<Movie>): List<Movie> =
    mergeMoviesBySourceAndId(
        existing,
        incoming,
        existing.mapTo(mutableSetOf()) { movieIdentityKey(it) },
    )

/**
 * [seen] 必须包含 [existing] 的全部 key，通常由多候选搜索会话跨回包复用，
 * 避免每次增量合并都把已累积的几百条结果重新拼一遍字符串 key。
 */
fun mergeMoviesBySourceAndId(
    existing: List<Movie>,
    incoming: List<Movie>,
    seen: MutableSet<String>,
): List<Movie> {
    if (incoming.isEmpty()) return existing
    val merged = existing.toMutableList()
    incoming.forEach { movie ->
        if (seen.add(movieIdentityKey(movie))) {
            merged += movie
        }
    }
    return merged
}

internal fun movieIdentityKey(movie: Movie): String = "${movie.apiLineId}:${movie.id}"

/** 手机端按源分组的一组搜索结果。 */
data class SearchSourceGroup(
    val sourceId: String,
    val sourceName: String,
    val movies: List<Movie>,
)

/**
 * 把每源原始结果整理成有序分组：按用户自定义源顺序（[orderedSources]）排列，
 * 仅保留有结果的源；名称优先取源配置里的名字，回退到影片携带的来源名。
 * 数据中若出现配置外的源（例如刚被删掉但结果仍在），追加在末尾，保证不丢结果。
 */
fun buildSearchSourceGroups(
    resultsBySource: Map<String, List<Movie>>,
    orderedSources: List<ApiLine>,
): List<SearchSourceGroup> {
    if (resultsBySource.isEmpty()) return emptyList()
    val nameById = orderedSources.associate { it.id to it.name }
    val fallbackNameById = resultsBySource.values.flatten()
        .associate { it.apiLineId to it.apiLineName }
    val orderedIds = orderedSources.map { it.id }
    val allIds = resultsBySource.keys
    val sortedIds = orderedIds.filter { it in allIds } + (allIds - orderedIds.toSet()).sorted()
    return sortedIds.mapNotNull { id ->
        val movies = resultsBySource[id].orEmpty()
        if (movies.isEmpty()) return@mapNotNull null
        SearchSourceGroup(
            sourceId = id,
            sourceName = nameById[id]?.takeIf { it.isNotBlank() }
                ?: fallbackNameById[id]?.takeIf { it.isNotBlank() }
                ?: id,
            movies = movies,
        )
    }
}
