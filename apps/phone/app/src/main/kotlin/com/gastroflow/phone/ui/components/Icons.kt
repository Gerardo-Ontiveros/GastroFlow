package com.gastroflow.phone.ui.components

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.gastroflow.phone.R
import com.gastroflow.phone.data.protocol.OrderStatus
import com.gastroflow.phone.data.protocol.TableRequestKind
import com.gastroflow.phone.data.protocol.TableStatus

/**
 * Material Symbols Rounded, weight 300, unfilled (DESIGN.md section 6), as vector drawables in
 * res/drawable/ic_*.xml. Never emojis.
 */
@Composable
fun GIcon(
    @DrawableRes icon: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
    size: Dp = 20.dp,
) {
    Icon(painterResource(icon), contentDescription, modifier.size(size), tint = tint)
}

@DrawableRes
fun statusIcon(status: OrderStatus): Int = when (status) {
    OrderStatus.PENDING -> R.drawable.ic_hourglass_empty
    OrderStatus.PREPARING -> R.drawable.ic_local_fire_department
    OrderStatus.READY -> R.drawable.ic_notifications
    OrderStatus.DELIVERED -> R.drawable.ic_check
    OrderStatus.CANCELLED -> R.drawable.ic_close
}

@DrawableRes
fun tableIcon(status: TableStatus): Int = when (status) {
    TableStatus.FREE -> R.drawable.ic_check_circle
    TableStatus.OCCUPIED -> R.drawable.ic_restaurant
    TableStatus.AWAITING_BILL -> R.drawable.ic_receipt_long
}

@DrawableRes
fun allergenIcon(allergen: String): Int = when (allergen) {
    "dairy" -> R.drawable.ic_water_full
    "egg" -> R.drawable.ic_egg
    "gluten" -> R.drawable.ic_grain
    "nuts", "peanuts" -> R.drawable.ic_bakery_dining
    else -> R.drawable.ic_info
}

@DrawableRes
fun requestIcon(kind: TableRequestKind): Int = when (kind) {
    TableRequestKind.BILL -> R.drawable.ic_receipt_long
    TableRequestKind.WAITER -> R.drawable.ic_front_hand
    TableRequestKind.CUTLERY -> R.drawable.ic_restaurant
    TableRequestKind.OTHER -> R.drawable.ic_chat_bubble
}

@DrawableRes
fun categoryIcon(category: String): Int = when (category) {
    "tacos" -> R.drawable.ic_lunch_dining
    "soups" -> R.drawable.ic_soup_kitchen
    "drinks" -> R.drawable.ic_glass_cup
    "snacks" -> R.drawable.ic_bakery_dining
    else -> R.drawable.ic_restaurant_menu
}
