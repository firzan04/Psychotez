package com.assessforge.proedge.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp

/** The bar at the top and the space below it. Every normal screen has one; questions bring their own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenFrame(
    title: CharSequence,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    snackbar: SnackbarHostState = remember { SnackbarHostState() },
    bottom: @Composable () -> Unit = {},
    content: @Composable (Modifier) -> Unit,
) = Scaffold(
    topBar = {
        TopAppBar(
            title = { Words(title, style = MaterialTheme.typography.titleLarge, maxLines = 2) },
            navigationIcon = { if (onBack != null) IconAction(R.drawable.ic_back, tr(R.string.back), onClick = onBack) },
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(containerColor = App.colors.background, scrolledContainerColor = App.colors.surface),
        )
    },
    bottomBar = bottom,
    snackbarHost = { SnackbarHost(snackbar) },
) { padding -> content(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) }

@Composable
fun IconAction(icon: Int, name: CharSequence, enabled: Boolean = true, onClick: () -> Unit) =
    IconButton(onClick, enabled = enabled) { Icon(painterResource(icon), name.toString()) }

/** A page of cards that scrolls. */
@Composable
fun CardList(modifier: Modifier = Modifier, content: LazyListScope.() -> Unit) =
    LazyColumn(modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
