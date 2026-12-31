package com.assessforge.proedge

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.assessforge.proedge.ui.AssessForgeTheme
import dagger.hilt.android.AndroidEntryPoint

/** AppCompat, because its language setting also works on Android 11 and 12. */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AssessForgeTheme { AssessForgeRoot() } }
    }
}
