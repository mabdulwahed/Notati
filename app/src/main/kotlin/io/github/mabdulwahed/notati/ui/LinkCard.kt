package io.github.mabdulwahed.notati.ui

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R
import io.github.mabdulwahed.notati.data.Link
import io.github.mabdulwahed.notati.data.Preview
import io.github.mabdulwahed.notati.editor.isRtl
import io.github.mabdulwahed.notati.nameOfPost
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What a card says of a page, or nothing while it is not known. */
fun nameOfPage(context: Context, link: Link, page: Preview?) = page?.title.orEmpty().ifEmpty { context.nameOfPost(link, page).orEmpty() }
/** Under it: the site, or who wrote a post. */
fun siteOfPage(link: Link, page: Preview?) = page?.by?.takeIf { page.title.isNotEmpty() }?.let { "$it · X" } ?: link.host

/**
 * A page: its picture, title and site. `titled` is off where the title is shown already, and `more` counts the links after it.
 * In a `narrow` place the picture is above the text, and there is no room kept for one that is missing.
 */
@Composable
fun LinkCard(link: Link, preview: Preview?, modifier: Modifier = Modifier, titled: Boolean = true, more: Int = 0, narrow: Boolean = false, onClick: (() -> Unit)? = null) {
    val c = LocalColors.current
    val picture by produceState<ImageBitmap?>(null, preview?.picture) { value = preview?.picture?.let { withContext(Dispatchers.IO) { readPicture(it, 480) } }?.asImageBitmap() }
    val back = c.text.copy(alpha = .06f)
    val frame = modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(back).then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
    val context = LocalContext.current
    val title = if (titled) nameOfPage(context, link, preview) else ""
    val image: @Composable (Modifier) -> Unit = { size ->
        Box(size.background(back), Alignment.Center) {
            picture?.let { Image(it, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop) } ?: Glyph(R.drawable.ic_globe, null, c.muted)
        }
    }
    val text: @Composable (Modifier) -> Unit = { place ->
        Column(place.padding(12.dp, 8.dp), Arrangement.spacedBy(2.dp, Alignment.CenterVertically)) {
            if (title.isNotEmpty()) Text(title, Modifier.fillMaxWidth(), c.text, fontSize = sizeOf(title, 15), fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, style = LocalTextStyle.current.copy(lineHeight = 21.sp, textDirection = byContent()))
            // The site is on the side its title starts from, which on an Arabic page is the far one for an English title.
            val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
            val far = title.firstNotNullOfOrNull { isRtl(it) } == !rtl
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, if (far) Alignment.End else Alignment.Start)) {
                val ltr = LocalTextStyle.current.copy(textDirection = TextDirection.Ltr)
                Text(siteOfPage(link, preview), Modifier.weight(1f, fill = false), c.muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, style = if (preview?.by == null) ltr else LocalTextStyle.current.copy(textDirection = byContent()))
                if (more > 0) Text("+$more", color = c.muted, fontSize = 13.sp, style = ltr)
            }
        }
    }
    if (narrow) Column(frame) {
        if (preview?.picture != null) image(Modifier.fillMaxWidth().height(84.dp))
        text(Modifier)
    } else Row(frame.height(IntrinsicSize.Min).heightIn(min = 64.dp), verticalAlignment = Alignment.CenterVertically) {
        image(Modifier.width(72.dp).fillMaxHeight())
        text(Modifier.weight(1f))
    }
}
