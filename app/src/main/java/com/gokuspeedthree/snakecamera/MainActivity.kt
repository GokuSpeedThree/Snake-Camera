package com.gokuspeedthree.snakecamera

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.gokuspeedthree.snakecamera.ui.SnakeCameraApp
import com.gokuspeedthree.snakecamera.ui.theme.SnakeCameraTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SnakeCameraTheme {
                SnakeCameraApp()
            }
        }
    }
}
