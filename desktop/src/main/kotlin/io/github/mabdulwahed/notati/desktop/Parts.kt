package io.github.mabdulwahed.notati.desktop

import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import kotlin.math.roundToInt

/** A press with either button of the mouse. The right one gets its place in the window. */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.mouse(name: String, onMenu: ((IntOffset) -> Unit)? = null, on: Boolean = false, onPress: (ctrl: Boolean, shift: Boolean) -> Unit): Modifier = composed {
    val (press, menu) = rememberUpdatedState(onPress) to rememberUpdatedState(onMenu)
    val placed = remember { arrayOfNulls<LayoutCoordinates>(1) }
    semantics { role = Role.Button; contentDescription = name; selected = on; onClick(name) { press.value(false, false); true } }
        .onGloballyPositioned { placed[0] = it }
        .pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitPointerEvent().takeIf { it.type == PointerEventType.Press && it.changes.none { c -> c.isConsumed } } ?: return@awaitEachGesture
                val change = down.changes.first().also { it.consume() }
                if (down.button == PointerButton.Secondary) {
                    val corner = placed[0]?.positionInRoot() ?: return@awaitEachGesture
                    menu.value?.invoke(IntOffset((corner.x + change.position.x).roundToInt(), (corner.y + change.position.y).roundToInt()))
                } else if (down.button == PointerButton.Primary || down.button == null) {
                    var up = awaitPointerEvent()
                    while (up.changes.any { it.pressed }) up = awaitPointerEvent()
                    val at = up.changes.first().also { it.consume() }.position
                    if (at.x in 0f..size.width.toFloat() && at.y in 0f..size.height.toFloat()) press.value(up.keyboardModifiers.isCtrlPressed, up.keyboardModifiers.isShiftPressed)
                }
            }
        }
}

/** Lighter or darker under the mouse. */
@Composable
fun Modifier.hovered(shape: Shape, back: Color = Color.Transparent): Modifier {
    val mouse = remember { MutableInteractionSource() }
    val over by mouse.collectIsHoveredAsState()
    return clip(shape).background(back).background(if (over) LocalColors.current.code else Color.Transparent).hoverable(mouse)
}

/** A menu beside the mouse or under a button. The keys stay where they are. */
@Composable
fun MenuPopup(menu: Menu, onClose: () -> Unit) {
    val rtl = LocalTongue.current.rtl
    val place = remember(menu, rtl) { object : PopupPositionProvider {
        override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
            val (w, h) = popupContentSize.width to popupContentSize.height
            val x = if (menu.under) menu.at.x - w / 2 else if (rtl && menu.at.x >= w || !rtl && menu.at.x + w > windowSize.width) menu.at.x - w else menu.at.x
            return IntOffset(x.coerceIn(0, maxOf(0, windowSize.width - w)), menu.at.y.coerceIn(0, maxOf(0, windowSize.height - h)))
        }
    } }
    Popup(place, onClose, PopupProperties(focusable = false)) {
        Card(Modifier.width(270.dp)) { Column(Modifier.verticalScroll(rememberScrollState())) {
            for (row in menu.rows) if (row == null) Divider(Modifier.padding(vertical = 5.dp)) else MenuRow(row.icon, row.name, row.keys, row.on, row.enabled, tint = row.tint) { onClose(); row.run() }
        } }
    }
}

@Composable
fun Divider(modifier: Modifier = Modifier) = Box(modifier.fillMaxWidth().height(1.dp).background(LocalColors.current.line))

@Composable
fun Button(text: String, modifier: Modifier = Modifier, icon: String? = null, enabled: Boolean = true, back: Color = LocalColors.current.fill, front: Color = LocalColors.current.onFill, onClick: () -> Unit) {
    val now by rememberUpdatedState(onClick)
    Row(
        modifier.hovered(RoundedCornerShape(22.dp), if (enabled) back else back.copy(alpha = .4f)).press(text, enabled, remember { { now() } }).heightIn(min = 40.dp).padding(horizontal = 20.dp),
        Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, front, 19.dp)
        Words(text, color = front, weight = FontWeight.SemiBold)
    }
}

/** One line to write in. `onKey` says whether it took the key. */
@Composable
fun Field(
    text: String, onText: (String) -> Unit, hint: String, modifier: Modifier = Modifier, focus: FocusRequester = remember { FocusRequester() }, selectAll: Boolean = false, ltr: Boolean = false,
    onKey: (Key) -> Boolean = { false }, start: @Composable () -> Unit = {}, end: @Composable () -> Unit = {},
) {
    val c = LocalColors.current
    val letters = LocalLetters.current
    var value by remember { mutableStateOf(TextFieldValue(text, if (selectAll) TextRange(0, text.length) else TextRange(text.length))) }
    if (value.text != text) value = TextFieldValue(text, TextRange(text.length)) // changed from outside
    Row(modifier.heightIn(min = 40.dp).clip(RoundedCornerShape(12.dp)).background(c.field).border(2.dp, c.fill, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
        start()
        BasicTextField(
            value, { value = it; if (it.text != text) onText(it.text) },
            Modifier.weight(1f).semantics { contentDescription = hint }.focusRequester(focus).onPreviewKeyEvent { it.type == KeyEventType.KeyDown && onKey(it.key) },
            textStyle = TextStyle(c.text, 15.sp, fontFamily = letters.latin, textDirection = if (ltr) TextDirection.Ltr else if (letters.rtl) TextDirection.ContentOrRtl else TextDirection.ContentOrLtr), singleLine = true,
            cursorBrush = SolidColor(c.accent), visualTransformation = { TransformedText(letters.paired(it.text), OffsetMapping.Identity) },
            decorationBox = { inner -> Box(contentAlignment = Alignment.CenterStart) { if (value.text.isEmpty()) Words(hint, color = c.muted); inner() } },
        )
        end()
    }
}

/** Over the page, which waits until it is closed. */
@Composable
fun SheetOver(desk: Desk, sheet: Sheet) {
    val c = LocalColors.current
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = if (c.dark) .5f else .28f)).pointerInput(sheet) { awaitPointerEventScope { while (true) {
        val e = awaitPointerEvent()
        if (e.type == PointerEventType.Press && e.changes.none { it.isConsumed }) desk.closeSheet()
        e.changes.forEach { it.consume() }
    } } }, Alignment.Center) {
        Column(
            Modifier.padding(24.dp).widthIn(max = sheet.width).fillMaxWidth().heightIn(max = 640.dp).clip(RoundedCornerShape(16.dp)).background(if (c.dark) Color(0xff242427) else c.page).border(1.dp, c.line, RoundedCornerShape(16.dp))
                .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent().let { if (it.type == PointerEventType.Press) it.changes.forEach { c -> c.consume() } } } }.padding(18.dp),
            Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Words(sheet.title, Modifier.weight(1f), size = 18, weight = FontWeight.Bold, lines = 2)
                Tool("x", t("close")) { desk.closeSheet() }
            }
            with(sheet) { content() }
        }
    }
}

/** Rows on a card, for choosing one. */
@Composable
fun Rows(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.clip(RoundedCornerShape(14.dp)).background(LocalColors.current.card).verticalScroll(rememberScrollState()).padding(6.dp), content = content)

@Composable
fun PickRow(icon: String?, text: String, on: Boolean, depth: Int = 0, tint: Color = LocalColors.current.accent, hint: String? = null, enabled: Boolean = true, end: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    val c = LocalColors.current
    val now by rememberUpdatedState(onClick)
    Row(
        Modifier.fillMaxWidth().then(if (enabled) Modifier.hovered(RoundedCornerShape(8.dp)) else Modifier).press(text, enabled, remember { { now() } }).semantics { selected = on }.heightIn(min = 42.dp).padding(start = (10 + 24 * minOf(depth, 6)).dp, end = 10.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        if (icon != null) Glyph(icon, tint)
        Column(Modifier.weight(1f)) {
            Words(text, color = if (enabled) c.text else c.muted, weight = if (on) FontWeight.SemiBold else FontWeight.Normal)
            if (hint != null) Words(hint, color = c.muted, size = 13)
        }
        end?.invoke()
        if (on) Glyph("check", c.accent, 18.dp)
    }
}

@Composable
fun Dot(color: Color, on: Boolean, name: String, size: Dp = 30.dp, onClick: () -> Unit) {
    val c = LocalColors.current
    val now by rememberUpdatedState(onClick)
    Box(Modifier.size(size + 10.dp).clip(CircleShape).then(if (on) Modifier.border(2.5.dp, c.fill, CircleShape) else Modifier).press(name, true, remember { { now() } }).semantics { selected = on }, Alignment.Center) {
        Box(Modifier.size(size - 2.dp).background(color, CircleShape).border(1.dp, c.muted.copy(alpha = .4f), CircleShape))
    }
}

@Composable
fun Chip(icon: String, text: String, tint: Color, back: Color, modifier: Modifier = Modifier) = Row(modifier.clip(RoundedCornerShape(8.dp)).background(back).padding(9.dp, 4.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Glyph(icon, tint, 13.dp)
    Words(text, color = tint, size = 13)
}

@Composable
fun GroupTitle(text: String, icon: String? = null, modifier: Modifier = Modifier, end: @Composable () -> Unit = {}) = Row(modifier.fillMaxWidth().heightIn(min = 32.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    if (icon != null) Glyph(icon, LocalColors.current.accent, 15.dp)
    Words(text, Modifier.weight(1f), LocalColors.current.muted, 14)
    end()
}

@Composable
fun EmptyText(text: String) = Box(Modifier.fillMaxWidth().padding(20.dp, 56.dp), Alignment.Center) { Words(text, color = LocalColors.current.muted, lines = 4, align = androidx.compose.ui.text.style.TextAlign.Center) }

@Composable
fun bars() = ScrollbarStyle(48.dp, 8.dp, RoundedCornerShape(4.dp), 200, LocalColors.current.muted.copy(alpha = .25f), LocalColors.current.muted.copy(alpha = .5f))
