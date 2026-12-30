package com.tvbox.app.data

import com.tvbox.app.domain.Category
import com.tvbox.app.domain.cleanHtml

private data class CategoryParentGroup(
    val parentAliases: List<String>,
    val childNames: List<String>,
)

private val categoryParentGroups = listOf(
    CategoryParentGroup(
        parentAliases = listOf("电影", "电影片"),
        childNames = listOf(
            "动作片", "喜剧片", "爱情片", "科幻片", "恐怖片", "剧情片", "战争片",
            "纪录片", "动画片", "动画电影", "动漫电影", "4K电影", "邵氏电影", "Netflix电影",
            "悬疑片", "犯罪片", "奇幻片", "灾难片", "歌舞片", "冒险片", "武侠片", "古装片",
            "惊悚片", "音乐片", "微电影", "其他片",
        ),
    ),
    CategoryParentGroup(
        parentAliases = listOf("电视剧", "连续剧"),
        childNames = listOf(
            "国产剧", "大陆剧", "欧美剧", "美国剧", "韩剧", "韩国剧", "日剧", "日本剧",
            "港剧", "香港剧", "台剧", "台湾剧", "港台剧", "港澳剧", "泰剧", "泰国剧",
            "海外剧", "其他剧", "Netflix自制剧",
        ),
    ),
    CategoryParentGroup(
        parentAliases = listOf("综艺", "综艺片"),
        childNames = listOf(
            "大陆综艺", "日韩综艺", "港台综艺", "欧美综艺", "海外综艺",
            "演唱会", "儿童儿歌",
        ),
    ),
    CategoryParentGroup(
        parentAliases = listOf("动漫", "动漫片"),
        childNames = listOf(
            "国产动漫", "中国动漫", "日韩动漫", "日本动漫", "欧美动漫", "港台动漫", "海外动漫",
        ),
    ),
    CategoryParentGroup(
        parentAliases = listOf("短剧", "爽文短剧", "ai短剧"),
        childNames = listOf(
            "女频恋爱", "反转爽剧", "古装仙侠", "年代穿越", "穿越年代", "脑洞悬疑", "现代都市",
            "擦边短剧", "言情总裁", "重生民国", "漫剧", "AI漫剧", "ai短剧", "有声动漫",
        ),
    ),
    CategoryParentGroup(
        parentAliases = listOf("伦理", "伦理片"),
        childNames = listOf(
            "港台三级", "韩国伦理", "西方伦理", "日本伦理", "两性课堂", "写真热舞",
        ),
    ),
    CategoryParentGroup(
        parentAliases = listOf("体育赛事"),
        childNames = listOf("篮球", "足球", "斯诺克", "台球", "其他赛事"),
    ),
)

/**
 * 部分 MacCMS 站点 `class[]` 只回 `type_pid=0` 的扁平分类，导致首页二级分类全部丢失。
 * 仅在整份分类没有任何父子关系时，按 MacCMS 通用分类名补齐父分类。
 */
internal fun inferMacCmsCategoryParents(categories: List<Category>): List<Category> {
    if (categories.size < 2) return categories
    if (categories.any { it.parentId > 0 }) return categories
    val idByName = LinkedHashMap<String, Int>()
    categories.forEach { category ->
        val key = normalizeCategoryName(category.name)
        if (key.isNotEmpty() && key !in idByName) idByName[key] = category.id
    }
    val parentByChild = HashMap<String, Int>()
    categoryParentGroups.forEach { group ->
        val parentId = group.parentAliases.firstNotNullOfOrNull { alias ->
            idByName[normalizeCategoryName(alias)]
        } ?: return@forEach
        group.childNames.forEach { childName ->
            val key = normalizeCategoryName(childName)
            if (key.isNotEmpty() && key !in parentByChild) parentByChild[key] = parentId
        }
    }
    return categories.map { category ->
        if (category.parentId != 0) {
            category
        } else {
            val parentId = parentByChild[normalizeCategoryName(category.name)]
            if (parentId != null && parentId != category.id) category.copy(parentId = parentId) else category
        }
    }
}

private fun normalizeCategoryName(raw: String): String =
    cleanHtml(raw).trim().lowercase().filterNot { it.isWhitespace() }
