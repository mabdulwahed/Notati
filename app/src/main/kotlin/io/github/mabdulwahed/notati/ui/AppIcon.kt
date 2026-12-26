package io.github.mabdulwahed.notati.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.pm.PackageManager.ComponentEnabledSetting
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.mabdulwahed.notati.R

/** An icon for the home screen, by the number it was proposed with. Each is an activity-alias in the manifest, and the one that is on is the choice. */
class AppIcon(val number: Int, val back: Int, val front: Int) {
    private fun component(context: Context) = ComponentName(context.packageName, "io.github.mabdulwahed.notati." + if (this == OWN) "MainActivity" else "Icon$number")

    fun choose(context: Context) = context.packageManager.setComponentEnabledSettings(APP_ICONS.map {
        ComponentEnabledSetting(it.component(context), if (it == this) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP)
    })

    companion object {
        /** The app's own icon until another is chosen */
        val OWN get() = APP_ICONS[7]

        fun chosen(context: Context) = APP_ICONS.find { context.packageManager.getComponentEnabledSetting(it.component(context)) == PackageManager.COMPONENT_ENABLED_STATE_ENABLED } ?: OWN
    }
}

val APP_ICONS = listOf(
    AppIcon(1, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_1_foreground),
    AppIcon(2, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_2_foreground),
    AppIcon(3, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_3_foreground),
    AppIcon(4, R.drawable.ic_launcher_background, R.drawable.ic_launcher_4_foreground),
    AppIcon(5, R.drawable.ic_launcher_background, R.drawable.ic_launcher_5_foreground),
    AppIcon(6, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_6_foreground),
    AppIcon(7, R.drawable.ic_launcher_white_background, R.drawable.ic_launcher_7_foreground),
    AppIcon(8, R.drawable.ic_launcher_background, R.drawable.ic_launcher_foreground),
    AppIcon(9, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_9_foreground),
    AppIcon(10, R.drawable.ic_launcher_background, R.drawable.ic_launcher_10_foreground),
    AppIcon(11, R.drawable.ic_launcher_background, R.drawable.ic_launcher_11_foreground),
    AppIcon(12, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_12_foreground),
    AppIcon(13, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_13_foreground),
    AppIcon(14, R.drawable.ic_launcher_white_background, R.drawable.ic_launcher_14_foreground),
    AppIcon(15, R.drawable.ic_launcher_background, R.drawable.ic_launcher_15_foreground),
    AppIcon(16, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_16_foreground),
    AppIcon(17, R.drawable.ic_launcher_background, R.drawable.ic_launcher_17_foreground),
    AppIcon(18, R.drawable.ic_launcher_background, R.drawable.ic_launcher_18_foreground),
    AppIcon(19, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_19_foreground),
    AppIcon(20, R.drawable.ic_launcher_yellow_background, R.drawable.ic_launcher_20_foreground),
)

@Composable
fun AppIconSheet(chosen: AppIcon, onClose: () -> Unit, onChoose: (AppIcon) -> Unit) = Sheet(stringResource(R.string.app_icon), onClose) {
    val c = LocalColors.current
    Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
        Text(stringResource(R.string.app_icon_what), color = c.muted, fontSize = 14.sp, lineHeight = 21.sp)
        for (row in APP_ICONS.chunked(4)) Row(Modifier.fillMaxWidth()) {
            for (icon in row) {
                val on = icon == chosen
                val said = stringResource(R.string.app_icon_number, "${icon.number}")
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).selectable(on, role = Role.RadioButton) { onChoose(icon) }.semantics { contentDescription = said }.padding(vertical = 6.dp),
                    Arrangement.spacedBy(2.dp), Alignment.CenterHorizontally,
                ) {
                    Box(Modifier.border(2.5.dp, if (on) c.fill else Color.Transparent, RoundedCornerShape(21.dp)).padding(5.dp)) { IconPicture(icon, 58.dp) }
                    Text("${icon.number}", Modifier.clearAndSetSemantics { }, if (on) c.accent else c.muted, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else null)
                }
            }
        }
    }
}

/** As a launcher shows it: the middle two thirds of its layers. */
@Composable
private fun IconPicture(icon: AppIcon, size: Dp) = Box(Modifier.size(size).clip(RoundedCornerShape(16.dp)).border(1.dp, LocalColors.current.noteEdge, RoundedCornerShape(16.dp)), Alignment.Center) {
    for (layer in listOf(icon.back, icon.front)) Image(painterResource(layer), null, Modifier.requiredSize(size * 1.5f))
}
