package io.github.mqmqgo.flymemod.lite

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.Build
import android.os.Looper
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.core.view.allViews
import java.io.File
import java.time.Duration
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35, 36], application = Application::class, qualifiers = "zh-rCN-w390dp-h860dp-xhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class AboutScreenTest {
    @Test fun light() = checkAbout("light")

    @Test
    @Config(qualifiers = "zh-rCN-w320dp-h680dp-night-xhdpi")
    fun compactNight() = checkAbout("dark")

    private fun checkAbout(mode: String) {
        val context = RuntimeEnvironment.getApplication()
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(ModuleSettings.SETTINGS_PAGE_EXTRA, ABOUT_PAGE)
        Robolectric.buildActivity(MainActivity::class.java, intent).setup().use { controller ->
            val activity = controller.get()
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(400))
            val screen = activity.window.decorView
            val root = screen.allViews.filterIsInstance<ViewRootForTest>().single()
            val nodes = root.semanticsOwner.getAllSemanticsNodes(true)
            val links = mapOf(
                "MQMQgo" to "https://github.com/MQMQgo",
                "OpenAI Codex" to "https://openai.com/codex/",
                "Rikumi" to "https://github.com/rikumi",
                "MQMQgo/flyme-mod · personal" to "https://github.com/MQMQgo/flyme-mod/tree/personal",
                "rikumi/coloros-mod" to "https://github.com/rikumi/coloros-mod",
                "rikumi/liri" to "https://github.com/rikumi/liri",
            )
            val image = Bitmap.createBitmap(screen.width, screen.height, Bitmap.Config.ARGB_8888)
            screen.draw(Canvas(image))
            val directory = File("build/about-screens").apply { mkdirs() }
            File(directory, mode + Build.VERSION.SDK_INT + ".png").outputStream().use {
                assertTrue(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
            val avatarSize = activity.resources.getDimensionPixelSize(R.dimen.contributor_avatar_size)
            val start = (FLUIX_DIVIDER_INSET.value * activity.resources.displayMetrics.density).roundToInt()
            for ((name, url) in links) {
                val row = nodes.single { node ->
                    node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == name } == true
                }
                if (name in listOf("MQMQgo", "OpenAI Codex", "Rikumi")) {
                    val bounds = row.boundsInWindow
                    val left = bounds.left.roundToInt() + start
                    val top = bounds.center.y.roundToInt() - avatarSize / 2
                    val circle = Rect(left, top, left + avatarSize, top + avatarSize)
                    val background = image.getPixel(left - 2, top)
                    assertEquals(name, background, image.getPixel(left + 2, top + 2))
                    assertEquals(name, background, image.getPixel(circle.right - 3, circle.bottom - 3))
                    val colors = (circle.top until circle.bottom).flatMap { y ->
                        (circle.left until circle.right).map { x -> image.getPixel(x, y) }
                    }
                    assertTrue(name, colors.distinct().size > 50)
                }
                assertTrue(row.config[SemanticsActions.OnClick].action!!.invoke())
                val opened = shadowOf(activity).nextStartedActivity
                assertEquals(Intent.ACTION_VIEW, opened.action)
                assertEquals(url, opened.dataString)
            }
        }
    }
}
