package io.github.ttabouch12.tunewrist

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavHostController
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.navigation.SwipeDismissableNavHost
import androidx.wear.compose.navigation.composable
import androidx.wear.compose.navigation.rememberSwipeDismissableNavController
import kotlinx.coroutines.flow.MutableStateFlow

class MainActivity : ComponentActivity() {
    /** Counts requests to show the player that arrive while the app is already open. */
    private val showPlayer = MutableStateFlow(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Look.load(this)
        Phone.restore(this)
        val start = if (Phone.song.value.playing || intent.data != null) "player" else "library"
        setContent {
            MaterialTheme {
                val nav = rememberSwipeDismissableNavController()
                LaunchedEffect(Unit) {
                    showPlayer.collect { if (it > 0) nav.go("player") }
                }
                SwipeDismissableNavHost(nav, startDestination = start) {
                    composable("player") { PlayerScreen(nav::go) }
                    composable("library") { LibraryScreen("", "Library", nav::go) }
                    composable("folder/{id}/{title}") {
                        LibraryScreen(
                            it.arguments?.getString("id").orEmpty(), it.arguments?.getString("title").orEmpty(), nav::go,
                        )
                    }
                    composable("queue") { QueueScreen(nav::go) }
                    composable("seek") { SeekScreen() }
                    composable("settings") { SettingsScreen(nav::go) }
                    composable("buttons") { ButtonsScreen() }
                    composable("colour") { ColourScreen(seekBar = false) }
                    composable("seekcolour") { ColourScreen(seekBar = true) }
                    composable("backdrop") { BackdropScreen() }
                    composable("start") { StartScreen() }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.data != null) showPlayer.value++
    }

    override fun onStart() {
        super.onStart()
        Phone.open(this)
    }

    override fun onStop() {
        Phone.close(this)
        super.onStop()
    }
}

/** Opens a screen, or returns to it when it is already open underneath. */
private fun NavHostController.go(route: String) {
    if (!popBackStack(route, inclusive = false)) navigate(route) { launchSingleTop = true }
}

fun folderRoute(row: Row) = "folder/${Uri.encode(row.id)}/${Uri.encode(row.title.ifEmpty { "Library" })}"
