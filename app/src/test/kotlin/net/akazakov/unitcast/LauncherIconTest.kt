package net.akazakov.unitcast

import android.annotation.SuppressLint
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.roundToInt

/** What a launcher shows of the canvas of an adaptive icon: 72 of 108 dp. */
private const val VISIBLE = 72f / 108

/** The launcher icon as a launcher draws it: in colour and themed, light and dark, under several masks and small. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w624dp-h480dp-xhdpi")
class LauncherIconTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    @SuppressLint("NewApi") // Robolectric runs a newer version than the oldest one of the app.
    fun `the icon fits every mask`() {
        val icon = RuntimeEnvironment.getApplication().getDrawable(R.mipmap.ic_launcher) as AdaptiveIconDrawable
        val color = listOf(icon.background, icon.foreground)
        val monochrome = checkNotNull(icon.monochrome)
        rule.setContent {
            Column {
                Icons(color, Color.White)
                Icons(color, Color.Black)
                Icons(listOf(monochrome), Color.White, Color(0xFFD7E3FF), Color(0xFF3A5BA9))
                Icons(listOf(monochrome), Color.Black, Color(0xFF233865), Color(0xFFD7E3FF))
            }
        }
        rule.onNode(isRoot()).captureRoboImage("src/test/screenshots/launcher_icon.png")
    }

    @Composable
    private fun Icons(layers: List<Drawable>, wall: Color, fill: Color = Color.Unspecified, tint: Color? = null) {
        Row(Modifier.background(wall).padding(12.dp), spacedBy(12.dp), Alignment.CenterVertically) {
            listOf(96, 48, 24).forEach { size ->
                listOf(CircleShape, RoundedCornerShape(percent = 36), RoundedCornerShape(percent = 20)).forEach {
                    Row(
                        Modifier.size(size.dp).clip(it).background(fill).drawBehind {
                            val canvas = (this.size.width / VISIBLE).roundToInt()
                            val edge = (canvas - this.size.width.roundToInt()) / 2
                            layers.forEach { layer ->
                                tint?.let { layer.setTint(it.toArgb()) }
                                layer.setBounds(-edge, -edge, canvas - edge, canvas - edge)
                                drawIntoCanvas { layer.draw(it.nativeCanvas) }
                            }
                        },
                    ) {}
                }
            }
        }
    }
}
