package com.assessforge.proedge

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.assessforge.proedge.feature.widget.WidgetTap
import com.assessforge.proedge.feature.widget.Widgets
import com.assessforge.proedge.ui.AssessForgeTheme
import dagger.hilt.android.AndroidEntryPoint
import id.psychotez.access.Access
import javax.inject.Inject

/** AppCompat, because its language setting also works on Android 11 and 12. */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {
    private val root: RootViewModel by viewModels()
    @Inject lateinit var widgets: Widgets

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) root.tapped(WidgetTap.read(intent))
        setContent { val access by root.access.collectAsStateWithLifecycle(); AssessForgeTheme(access = access ?: Access()) { AssessForgeRoot() } }
    }

    /** The app was already open when a button of a widget was pressed. */
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); root.tapped(WidgetTap.read(intent)) }

    /** Now the home screen comes back into view, and with it the widgets. */
    override fun onStop() { super.onStop(); widgets.showSoon() }
}
