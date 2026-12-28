package com.tvbox.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tvbox.app.ui.theme.LocalMobileTypography
import com.tvbox.app.ui.theme.MobileDimens
import com.tvbox.app.ui.theme.TvColors

internal fun mobileSortOptionStateLabel(selected: Boolean): String =
    if (selected) "已选中" else "未选中"

internal fun mobileSortMenuLabel(currentLabel: String): String = "排序：$currentLabel"

internal fun mobileSortMenuStateDescription(currentLabel: String): String = "当前排序 $currentLabel"

/**
 * 手机端二元排序分段控件：同时展示两个选项，当前项高亮，避免“按钮文案显示目标状态”
 * 导致用户误判当前排序。触摸目标整体不小于 48dp。
 */
@Composable
internal fun MobileSortSegmented(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    dark: Boolean = false,
) {
    val type = LocalMobileTypography.current
    val shape = RoundedCornerShape(MobileDimens.ChipRadius)
    val container = if (dark) Color.White.copy(alpha = 0.10f) else TvColors.Surface
    val border = if (dark) Color.White.copy(alpha = 0.18f) else TvColors.Border.copy(alpha = 0.6f)
    val selectedContainer = if (dark) TvColors.Success else TvColors.Accent
    val selectedContent = TvColors.Background
    val idleContent = if (dark) Color.White.copy(alpha = 0.78f) else TvColors.TextSecondary
    Row(
        modifier = modifier
            .heightIn(min = MobileDimens.MinTouchTarget)
            .clip(shape)
            .background(container)
            .border(BorderStroke(1.dp, border), shape),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        options.forEachIndexed { index, option ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 44.dp)
                    .clip(RoundedCornerShape(MobileDimens.ChipRadius - 2.dp))
                    .background(if (selected) selectedContainer else Color.Transparent)
                    .clickable(role = Role.Button) { onSelect(index) }
                    .semantics {
                        contentDescription = option
                        stateDescription = mobileSortOptionStateLabel(selected)
                    }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = option,
                    style = type.chip,
                    color = if (selected) selectedContent else idleContent,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * 手机端多选排序入口：显示“排序：当前项”，点击弹出底部选择表。
 * 选项列表由调用方提供，当前项打勾；适合历史页等需要 2 个以上排序维度的场景。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MobileSortMenuButton(
    currentLabel: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val type = LocalMobileTypography.current
    var showSheet by remember { mutableStateOf(false) }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    Surface(
        modifier = modifier
            .heightIn(min = MobileDimens.MinTouchTarget)
            .clip(RoundedCornerShape(MobileDimens.ChipRadius))
            .clickable(role = Role.Button) { showSheet = true }
            .semantics {
                contentDescription = mobileSortMenuLabel(currentLabel)
                stateDescription = mobileSortMenuStateDescription(currentLabel)
            },
        shape = RoundedCornerShape(MobileDimens.ChipRadius),
        color = TvColors.Surface,
        border = BorderStroke(1.dp, TvColors.Border.copy(alpha = 0.6f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = mobileSortMenuLabel(currentLabel),
                style = type.chip,
                color = TvColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Icon(
                imageVector = Icons.Filled.ArrowDropDown,
                contentDescription = null,
                tint = TvColors.TextSecondary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
    if (showSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSheet = false },
            sheetState = sheetState,
            containerColor = TvColors.Surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                Text(
                    text = "排序方式",
                    style = type.sectionTitle,
                    color = TvColors.TextPrimary,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
                options.forEachIndexed { index, option ->
                    val selected = index == selectedIndex
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clip(RoundedCornerShape(MobileDimens.ChipRadius))
                            .clickable(role = Role.Button) {
                                onSelect(index)
                                showSheet = false
                            }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = option,
                            style = type.body,
                            color = if (selected) TvColors.Accent else TvColors.TextPrimary,
                            modifier = Modifier.weight(1f),
                        )
                        if (selected) {
                            Icon(
                                imageVector = Icons.Filled.Check,
                                contentDescription = "已选中",
                                tint = TvColors.Accent,
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}
