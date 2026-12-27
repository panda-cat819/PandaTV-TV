package com.pandatv.android

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.pandatv.android.data.AppRepository
import com.pandatv.android.ui.PandaTVTvApp

class MainActivity : ComponentActivity() {
    private lateinit var repository: AppRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        repository = AppRepository(applicationContext)

        val tvColors = darkColorScheme(
            primary = Color(0xFF818CF8),
            onPrimary = Color(0xFF0F172A),
            primaryContainer = Color(0xFF312E81),
            onPrimaryContainer = Color(0xFFE0E7FF),
            secondary = Color(0xFF34D399),
            background = Color(0xFF0B0F19),
            onBackground = Color(0xFFF8FAFC),
            surface = Color(0xFF111827),
            onSurface = Color(0xFFF8FAFC),
            surfaceVariant = Color(0xFF1E293B),
            onSurfaceVariant = Color(0xFF94A3B8)
        )

        setContent {
            MaterialTheme(colorScheme = tvColors) {
                PandaTVTvApp(repository = repository)
            }
        }
    }
}
