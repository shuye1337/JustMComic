package com.justmcomic.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.LocalImageLoader
import com.justmcomic.app.ui.navigation.JustMComicNavHost
import com.justmcomic.app.ui.theme.JustMComicTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as JustMComicApplication).container

        setContent {
            val settings by container.settingsRepository.settings.collectAsStateWithLifecycle()

            @Suppress("DEPRECATION")
            CompositionLocalProvider(LocalImageLoader provides container.imageLoader) {
                JustMComicTheme(
                    themeMode = settings.themeMode,
                    dynamicColor = settings.useDynamicColor,
                    useAmoledDark = settings.useAmoledDark,
                ) {
                    JustMComicNavHost(container = container)
                }
            }
        }
    }
}
