package app.sakin.launcher.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import app.sakin.launcher.apps.normalizeForSearch

/** Score how well [key] matches the normalized query: prefix > word-prefix > substring > initials. */
private fun matchScore(app: AppEntry, q: String): Int {
    val k = app.searchKey
    return when {
        k.startsWith(q) -> 4
        k.split(' ').any { it.startsWith(q) } -> 3
        k.contains(q) -> 2
        k.split(' ').mapNotNull { it.firstOrNull() }.joinToString("").startsWith(q) -> 1
        else -> 0
    }
}

@Composable
fun AppDrawer(
    apps: List<AppEntry>,
    frequent: List<AppEntry>,
    repo: AppRepository,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val listState = rememberLazyListState()

    val q = normalizeForSearch(query.trim())
    val results = remember(q, apps) {
        if (q.isEmpty()) apps
        else apps.map { it to matchScore(it, q) }.filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<AppEntry, Int>> { it.second }.thenBy { it.first.label.lowercase() })
            .map { it.first }
    }

    LaunchedEffect(Unit) { focus.requestFocus(); keyboard?.show() }

    fun open(app: AppEntry) { repo.launch(app); onClose() }

    Column(
        Modifier.fillMaxSize().background(Sakin.sheet).statusBarsPadding().navigationBarsPadding().imePadding()
            .pointerInput(Unit) {
                // Pull down at the top of the list to close.
                detectVerticalDragGestures { _, dy ->
                    if (dy > 40 && listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset == 0) onClose()
                }
            }
            .padding(horizontal = 24.dp)
    ) {
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.Search, null, tint = Sakin.inkSoft)
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) Text("Search apps · ابحث", style = Type.body.copy(color = Sakin.inkFaint))
                BasicTextField(
                    value = query, onValueChange = { query = it },
                    singleLine = true, textStyle = Type.body, cursorBrush = SolidColor(if (Sakin.dark) Sakin.ink else Sakin.accent),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go, autoCorrectEnabled = false),
                    keyboardActions = KeyboardActions(onGo = { results.firstOrNull()?.let(::open) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus)
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            if (q.isEmpty() && frequent.isNotEmpty()) {
                item { Text("FREQUENT", style = Type.label, modifier = Modifier.padding(vertical = 8.dp)) }
                item {
                    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        frequent.take(5).forEach { app ->
                            Column(
                                Modifier.width(64.dp).clip(RoundedCornerShape(14.dp)).combinedClickable(onClick = { open(app) }),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                AppIcon(app, repo, 46.dp)
                                Spacer(Modifier.height(6.dp))
                                Text(app.label, style = Type.small, maxLines = 1)
                            }
                        }
                    }
                }
                item { Text("ALL APPS", style = Type.label, modifier = Modifier.padding(vertical = 8.dp)) }
            }
            items(results, key = { it.component.flattenToShortString() }) { app ->
                DrawerRow(app, repo, onOpen = { open(app) }, onInfo = { repo.openAppInfo(app); onClose() })
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DrawerRow(app: AppEntry, repo: AppRepository, onOpen: () -> Unit, onInfo: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .combinedClickable(onClick = onOpen, onLongClick = { menu = true })
                .padding(vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AppIcon(app, repo, 34.dp)
            Spacer(Modifier.width(16.dp))
            Text(app.label, style = Type.appRow.copy(fontSize = Type.appRow.fontSize * 0.86f), maxLines = 1)
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text("App info") }, onClick = { menu = false; onInfo() })
        }
    }
}
