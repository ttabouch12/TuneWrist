package io.github.ttabouch12.tunewrist

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

enum class Backdrop(val label: String) { BLACK("Pure black"), GREY("Dark grey"), TINT("Tint of the colour"), COVER("Faded cover") }

/** How the app looks. Changes show at once and are saved. */
object Look {
    /** [accent] value: take the colour from the album cover. */
    const val FROM_COVER = 0
    /** [seek] value: same as the theme colour. */
    const val SAME = 0
    const val MAX_BUTTONS = 4

    val colours = listOf(
        "Coral" to 0xFFFF7A59, "Red" to 0xFFFF4D4D, "Amber" to 0xFFFFB627, "Lime" to 0xFFB5E550, "Green" to 0xFF3DDC84,
        "Cyan" to 0xFF35D0E0, "Blue" to 0xFF5B9DFF, "Violet" to 0xFFA78BFA, "Pink" to 0xFFFF6FB5, "White" to 0xFFF2F2F2,
    ).map { (name, c) -> name to c.toInt() }

    /** Buttons that can sit at the bottom of the player. The last four are YouTube Music's own action ids. */
    val buttons = linkedMapOf(
        "library" to "Library", "queue" to "Queue", "settings" to "Settings",
        "shuffle_action" to "Shuffle", "loop_mode_action" to "Repeat",
        "thumbs_up_action" to "Like", "thumbs_down_action" to "Dislike",
    )

    var accent by mutableIntStateOf(colours[0].second); private set
    var seek by mutableIntStateOf(SAME); private set
    var backdrop by mutableStateOf(Backdrop.BLACK); private set
    var shown by mutableStateOf(listOf("library", "queue")); private set

    private fun prefs(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)

    fun load(c: Context) = prefs(c).run {
        accent = getInt("accent", accent)
        seek = getInt("seek", seek)
        backdrop = Backdrop.entries[getInt("backdrop", 0)]
        getString("buttons", null)?.let { saved -> shown = saved.split(",").filter { it in buttons } }
    }

    fun setAccent(c: Context, v: Int) { accent = v; prefs(c).edit().putInt("accent", v).apply() }
    fun setSeek(c: Context, v: Int) { seek = v; prefs(c).edit().putInt("seek", v).apply() }
    fun setBackdrop(c: Context, v: Backdrop) { backdrop = v; prefs(c).edit().putInt("backdrop", v.ordinal).apply() }
    fun setShown(c: Context, v: List<String>) { shown = v; prefs(c).edit().putString("buttons", v.joinToString(",")).apply() }

    fun accentFor(song: Song) = Color(if (accent == FROM_COVER) song.coverColour else accent)
    fun seekFor(song: Song) = if (seek == SAME) accentFor(song) else Color(seek)
    fun background(song: Song) = when (backdrop) {
        Backdrop.GREY -> Color(0xFF15161A)
        Backdrop.TINT -> lerp(Color.Black, accentFor(song), 0.14f)
        else -> Color.Black
    }

    /** The liveliest colour of a cover, made bright enough to read on black. */
    fun colourOf(cover: Bitmap): Int {
        val small = Bitmap.createScaledBitmap(cover, 12, 12, true)
        val hsv = FloatArray(3)
        var best = colours[0].second
        var score = 0f
        for (y in 0 until 12) for (x in 0 until 12) {
            val c = small.getPixel(x, y)
            android.graphics.Color.colorToHSV(c, hsv)
            if (hsv[1] * hsv[2] > score) {
                score = hsv[1] * hsv[2]
                best = c
            }
        }
        if (score < 0.12f) return 0xFFF2F2F2.toInt() // black and white covers
        android.graphics.Color.colorToHSV(best, hsv)
        hsv[1] = hsv[1].coerceAtMost(0.75f)
        hsv[2] = 1f
        return android.graphics.Color.HSVToColor(hsv)
    }
}
