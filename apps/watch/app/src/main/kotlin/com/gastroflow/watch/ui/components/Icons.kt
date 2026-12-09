package com.gastroflow.watch.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.wear.compose.material3.Icon
import com.gastroflow.watch.R
import com.gastroflow.watch.data.protocol.TableRequestKind
import com.gastroflow.watch.data.protocol.TaskKind
import com.gastroflow.watch.domain.WatchTask
import com.gastroflow.watch.ui.theme.Spacing

/** Material Symbols Rounded, weight 300, unfilled (DESIGN.md section 6). Decorative unless described. */
@Composable
fun GIcon(
    @DrawableRes id: Int,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = Spacing.icon,
    contentDescription: String? = null,
) {
    Icon(painterResource(id), contentDescription, modifier.size(size), tint)
}

@DrawableRes
fun requestIcon(kind: TableRequestKind): Int = when (kind) {
    TableRequestKind.BILL -> R.drawable.ic_receipt_long
    TableRequestKind.WAITER -> R.drawable.ic_front_hand
    TableRequestKind.CUTLERY -> R.drawable.ic_restaurant
    TableRequestKind.OTHER -> R.drawable.ic_chat_bubble
}

/** Ready order = the bell of DESIGN.md ("ready: campana"); once accepted, the cloche (on its way). */
@DrawableRes
fun taskIcon(task: WatchTask): Int = when {
    task.kind == TaskKind.ORDER && task.accepted -> R.drawable.ic_room_service
    task.kind == TaskKind.ORDER -> R.drawable.ic_notifications
    else -> requestIcon(task.request ?: TableRequestKind.OTHER)
}
