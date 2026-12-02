package com.tvbox.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvbox.app.domain.EpgProgram
import com.tvbox.app.domain.LiveChannel

/**
 * my-tv 默认观看态的底部信息条：320×80dp，台标 + 频道名 + 当前节目名。
 * 它是观看态的一部分（不是频道列表浮层），换台时刷新内容，始终贴底居中。
 */
@Composable
internal fun LivePureInfoBar(
    channel: LiveChannel,
    nowProgram: EpgProgram?,
    clockText: String,
    stale: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(bottom = 18.dp)
            .width(320.dp)
            .height(80.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xE6263238))
            .clickable(onClick = onClick),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.width(100.dp),
                contentAlignment = Alignment.Center,
            ) {
                LiveChannelLogo(
                    logo = channel.logo,
                    name = channel.name,
                    width = 84.dp,
                    height = 52.dp,
                    initialFontSize = 18.sp,
                )
            }
            Column(
                modifier = Modifier
                    .width(216.dp)
                    .height(80.dp)
                    .background(Color(0xFF263238))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Text(
                    text = channel.name,
                    color = Color(0xFFEEEEEE),
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = nowProgram?.title
                        ?.let { if (stale) "$it ~" else it }
                        ?: "暂无节目信息",
                    color = if (nowProgram == null) Color(0x80EEEEEE) else Color(0xB3EEEEEE),
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .width(8.dp)
                .height(60.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color.White.copy(alpha = 0.12f)),
        )
        Text(
            text = clockText,
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace,
            textAlign = TextAlign.End,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 14.dp, top = 4.dp),
        )
    }
}

/**
 * 节目弹窗：当前档 + 后续若干档的文字列表，按 OK / 信息键呼出，返回键或点击关闭。
 * 只显示文字，不做频道列表、不画 DIYP 时间轴。
 */
@Composable
internal fun LivePureProgramPopup(
    programs: List<EpgProgram>,
    nowMs: Long,
    stale: Boolean,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = true,
        enter = slideInVertically(initialOffsetY = { it / 10 }, animationSpec = tween(160)) + fadeIn(tween(140)),
        exit = slideOutVertically(targetOffsetY = { it / 10 }, animationSpec = tween(140)) + fadeOut(tween(120)),
        modifier = modifier,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(bottom = 112.dp),
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0xF00E0E12))
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 18.dp, vertical = 14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "节目单",
                        color = Color.White,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.weight(1f))
                    if (stale) {
                        Text("数据可能过期", color = Color(0xFFFFB4A2), fontSize = 12.sp)
                    }
                    Spacer(Modifier.width(8.dp))
                    Text("返回关闭", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                }
                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(Color.White.copy(alpha = 0.1f)))
                Spacer(Modifier.height(8.dp))
                if (programs.isEmpty()) {
                    Text(
                        text = "该频道暂无节目信息",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 14.sp,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                } else {
                    programs.forEachIndexed { index, program ->
                        val current = program.startMs <= nowMs && nowMs < program.stopMs
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = formatClock(program.startMs),
                                color = if (current) LiveTvAccent else Color.White.copy(alpha = 0.55f),
                                fontSize = 13.sp,
                                fontFamily = FontFamily.Monospace,
                                modifier = Modifier.width(48.dp),
                            )
                            Text(
                                text = program.title,
                                color = if (current) Color.White else Color.White.copy(alpha = 0.82f),
                                fontSize = 15.sp,
                                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (current) {
                                Text("正在播出", color = LiveTvAccent, fontSize = 12.sp)
                            } else if (index == 0) {
                                Text("即将播出", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}
