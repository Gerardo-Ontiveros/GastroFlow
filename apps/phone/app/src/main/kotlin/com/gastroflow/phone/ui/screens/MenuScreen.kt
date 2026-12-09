package com.gastroflow.phone.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import com.gastroflow.phone.R
import com.gastroflow.phone.data.protocol.Dish
import com.gastroflow.phone.data.ws.ConnectionState
import com.gastroflow.phone.domain.Cart
import com.gastroflow.phone.domain.FloorState
import com.gastroflow.phone.domain.categoryLabel
import com.gastroflow.phone.domain.formatPesos
import com.gastroflow.phone.domain.isAvailable
import com.gastroflow.phone.domain.menuByCategory
import com.gastroflow.phone.domain.total
import com.gastroflow.phone.ui.components.AllergenChip
import com.gastroflow.phone.ui.components.DishPhoto
import com.gastroflow.phone.ui.components.EmptyState
import com.gastroflow.phone.ui.components.GIcon
import com.gastroflow.phone.ui.components.GastroChip
import com.gastroflow.phone.ui.components.PrimaryButton
import com.gastroflow.phone.ui.components.RoundIconButton
import com.gastroflow.phone.ui.components.ScreenHeader
import com.gastroflow.phone.ui.components.categoryIcon
import com.gastroflow.phone.ui.components.grain
import com.gastroflow.phone.ui.theme.Gastro
import com.gastroflow.phone.ui.theme.GastroShapes
import com.gastroflow.phone.ui.theme.GastroType
import com.gastroflow.phone.ui.theme.Motion
import com.gastroflow.phone.ui.theme.Palette
import com.gastroflow.phone.ui.theme.Spacing
import kotlinx.coroutines.launch

/** The menu by category: Fraunces headers, a tab row that jumps to each one, and photo-led cards. */
@Composable
fun MenuScreen(
    table: Int,
    floor: FloorState,
    connection: ConnectionState,
    pending: Int,
    cart: Cart?,
    onBack: () -> Unit,
    onAdd: (String) -> Unit,
    onQuantity: (String, Int) -> Unit,
    onOpenCart: () -> Unit,
) {
    val sections = floor.menuByCategory()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    // Index of the header of each category inside the LazyColumn (header + its dishes).
    val headerIndex = remember(sections) {
        var i = 0
        sections.map { (_, dishes) -> i.also { i += 1 + dishes.size } }
    }
    val current by remember(headerIndex) {
        derivedStateOf { headerIndex.indexOfLast { it <= listState.firstVisibleItemIndex }.coerceAtLeast(0) }
    }
    val menu = remember(floor.menu) { floor.menu.associateBy { it.id } }

    Column(Modifier.fillMaxSize().background(Gastro.colors.background).grain()) {
        ScreenHeader(title = "Menú", eyebrow = "Mesa $table", connection = connection, pending = pending, onBack = onBack)
        if (sections.isEmpty()) {
            EmptyState(
                icon = R.drawable.ic_restaurant_menu,
                title = "El menú aún no llega",
                body = "Llega con la conexión. Revisa el indicador de arriba.",
            )
            return@Column
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = Spacing.l),
            horizontalArrangement = Arrangement.spacedBy(Spacing.s),
            modifier = Modifier.padding(bottom = Spacing.s),
        ) {
            items(sections.size) { i ->
                CategoryTab(
                    label = categoryLabel(sections[i].first),
                    icon = categoryIcon(sections[i].first),
                    selected = i == current,
                    onClick = { scope.launch { listState.animateScrollToItem(headerIndex[i]) } },
                )
            }
        }
        Box(Modifier.weight(1f)) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = Spacing.l, end = Spacing.l, top = Spacing.s, bottom = Spacing.xxxl * 2 + Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.l),
            ) {
                sections.forEach { (category, dishes) ->
                    item(key = "h-$category") {
                        Text(
                            categoryLabel(category),
                            style = GastroType.displayM,
                            color = Gastro.colors.text,
                            modifier = Modifier.padding(top = Spacing.m),
                        )
                    }
                    items(dishes, key = { it.id }) { dish ->
                        DishCard(
                            dish = dish,
                            available = floor.isAvailable(dish),
                            quantity = cart?.quantityOf(dish.id) ?: 0,
                            onAdd = { onAdd(dish.id) },
                            onQuantity = { onQuantity(dish.id, it) },
                        )
                    }
                }
            }
            CartBar(cart, menu, onOpenCart, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** "Ver pedido · 3 · $230.00", slides up when the cart gets its first dish. */
@Composable
private fun CartBar(cart: Cart?, menu: Map<String, Dish>, onOpenCart: () -> Unit, modifier: Modifier) {
    AnimatedVisibility(
        visible = cart != null && !cart.isEmpty,
        enter = slideInVertically(Motion.state()) { it } + fadeIn(Motion.state()),
        exit = slideOutVertically(Motion.state()) { it } + fadeOut(Motion.state()),
        modifier = modifier,
    ) {
        PrimaryButton(
            text = "Ver pedido · ${cart?.itemCount ?: 0}",
            icon = R.drawable.ic_shopping_bag,
            trailing = formatPesos(cart?.total(menu) ?: 0),
            onClick = onOpenCart,
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(Spacing.l),
        )
    }
}

@Composable
private fun CategoryTab(label: String, icon: Int, selected: Boolean, onClick: () -> Unit) {
    val border by animateColorAsState(if (selected) Gastro.colors.text else Gastro.colors.hairline, Motion.micro(), label = "t")
    Row(
        Modifier
            .clip(GastroShapes.pill)
            .background(if (selected) Gastro.colors.surface else Gastro.colors.background, GastroShapes.pill)
            .border(Spacing.hairline, border, GastroShapes.pill)
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = Spacing.l, vertical = Spacing.s),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.s),
    ) {
        GIcon(icon, null, tint = if (selected) Palette.achiote else Gastro.colors.textMuted, size = Spacing.l + Spacing.xs)
        Text(label, style = GastroType.label, color = Gastro.colors.text)
    }
}

/** Photo first (4:3), then name, price in DM Mono, allergens and the add control. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DishCard(
    dish: Dish,
    available: Boolean,
    quantity: Int,
    onAdd: () -> Unit,
    onQuantity: (Int) -> Unit,
) {
    val alpha by animateFloatAsState(if (available) 1f else 0.6f, Motion.state(), label = "dim")
    Column(
        Modifier
            .fillMaxWidth()
            .clip(GastroShapes.card)
            .background(Gastro.colors.surface)
            .border(Spacing.hairline, Gastro.colors.hairline, GastroShapes.card),
    ) {
        Box {
            DishPhoto(dish.photo, dish.name, Modifier.fillMaxWidth(), dimmed = !available)
            if (!available) {
                GastroChip(
                    "Se acabó",
                    R.drawable.ic_close,
                    Palette.chile,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(Spacing.m)
                        .background(Gastro.colors.surface, GastroShapes.chip),
                )
            }
        }
        Column(
            Modifier.padding(Spacing.l).alpha(alpha),
            verticalArrangement = Arrangement.spacedBy(Spacing.s),
        ) {
            Row(verticalAlignment = Alignment.Top) {
                Text(dish.name, style = GastroType.title, color = Gastro.colors.text, modifier = Modifier.weight(1f))
                Spacer(Modifier.padding(start = Spacing.m))
                Text(formatPesos(dish.price), style = GastroType.monoStrong, color = Gastro.colors.text)
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(Spacing.s),
                verticalArrangement = Arrangement.spacedBy(Spacing.s),
            ) {
                dish.allergens.forEach { AllergenChip(it) }
                Text(
                    "${dish.prepTimeMinutes} min",
                    style = GastroType.mono,
                    color = Gastro.colors.textMuted,
                    modifier = Modifier.align(Alignment.CenterVertically),
                )
            }
            Spacer(Modifier.height(Spacing.xs))
            if (!available) {
                Text("Se acabó por hoy. Ofrece otro platillo.", style = GastroType.label, color = Gastro.colors.textMuted)
            } else if (quantity == 0) {
                PrimaryButton("Agregar", onClick = onAdd, icon = R.drawable.ic_add, modifier = Modifier.fillMaxWidth())
            } else {
                Stepper(quantity, onQuantity)
            }
        }
    }
}

/** − 2 + with the number in DM Mono. Used in the menu and the cart. */
@Composable
fun Stepper(quantity: Int, onQuantity: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.m),
    ) {
        RoundIconButton(
            if (quantity == 1) R.drawable.ic_delete else R.drawable.ic_remove,
            if (quantity == 1) "Quitar" else "Uno menos",
            onClick = { onQuantity(quantity - 1) },
        )
        Text("$quantity", style = GastroType.monoTitle, color = Gastro.colors.text)
        RoundIconButton(
            R.drawable.ic_add,
            "Uno más",
            onClick = { onQuantity(quantity + 1) },
            enabled = quantity < com.gastroflow.phone.domain.MAX_QUANTITY,
            filled = true,
        )
    }
}
