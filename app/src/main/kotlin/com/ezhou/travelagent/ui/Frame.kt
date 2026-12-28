package com.ezhou.travelagent.ui

import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.ezhou.travelagent.LedgerRepository
import com.ezhou.travelagent.R

/** The ledger file, which the app cannot show anything without. */
sealed interface Opening {
    data object Reading : Opening
    data class Ready(val repository: LedgerRepository) : Opening
    data class Failed(val message: String) : Opening
}

/** The app within its window, whose status bar icons follow what is drawn under them. */
@Composable
fun ComponentActivity.Frame(opening: Opening, phone: Phone, notices: SnackbarHostState, onRetry: () -> Unit) {
    val dark = isSystemInDarkTheme()
    var darkTop by remember { mutableStateOf(false) }
    val darkIcons = !dark && !darkTop
    SideEffect {
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = darkIcons
            isAppearanceLightNavigationBars = !dark
        }
    }
    AppTheme(dark) {
        when (opening) {
            is Opening.Ready -> App(opening.repository, phone, notices) { darkTop = it }
            Opening.Reading -> Box(Modifier.fillMaxSize().background(Colors.background))
            is Opening.Failed -> Column(Modifier.fillMaxSize().background(Colors.background)) {
                TopBar("Trips")
                Card(Modifier.padding(horizontal = Space.side)) {
                    ListRow(
                        "Trips could not be opened", meta = opening.message, metaLines = 6,
                        icon = R.drawable.ic_triangle_alert, iconTint = Colors.gap, side = 12.dp, minHeight = 52.dp, rule = false,
                    ) { AppButton("Try again", kind = ButtonKind.PRIMARY, onClick = onRetry) }
                }
            }
        }
    }
}

fun ComponentActivity.drawBehindBars() {
    val clear = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT)
    enableEdgeToEdge(clear, clear)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
}
