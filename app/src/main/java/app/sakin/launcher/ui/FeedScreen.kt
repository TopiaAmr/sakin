package app.sakin.launcher.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.sakin.launcher.feed.FeedData
import app.sakin.launcher.feed.FeedItem
import app.sakin.launcher.feed.FeedKind
import app.sakin.launcher.feed.FeedRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MEDIUM = "com.medium.reader"

/** The page right of Home: the latest AI news and quick Medium tutorials. Refreshes when shown. */
@Composable
fun FeedScreen(visible: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val repo = remember { FeedRepository(context.applicationContext) }
    var data by remember { mutableStateOf<FeedData?>(null) }
    var loading by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(FeedKind.NEWS) }
    val scope = rememberCoroutineScope()

    fun refresh(force: Boolean) {
        if (loading) return
        scope.launch {
            loading = true
            val fresh = repo.refresh(force)
            if (fresh != null) data = fresh
            failed = fresh == null && force && data?.items.isNullOrEmpty() != false
            loading = false
        }
    }
    LaunchedEffect(Unit) { data = withContext(Dispatchers.IO) { repo.cached() } }
    LaunchedEffect(visible) { if (visible) refresh(force = false) }

    val all = data?.items.orEmpty()
    val list = all.filter { it.kind == tab }.let { l ->
        if (tab == FeedKind.TUTORIAL) l.filter { it.guide } + l.filterNot { it.guide } else l
    }

    Box(modifier.fillMaxSize().background(Sakin.sheet.copy(alpha = 0.72f))) {
        LazyColumn(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            item {
                Spacer(Modifier.height(28.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("AI TODAY", style = Type.label)
                        Spacer(Modifier.height(4.dp))
                        Text(updatedLabel(data, loading), style = Type.small)
                    }
                    Box(Modifier.size(40.dp).clip(CircleShape).clickable { refresh(force = true) }, contentAlignment = Alignment.Center) {
                        if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = Sakin.inkSoft, strokeWidth = 2.dp)
                        else Icon(Icons.Rounded.Refresh, "Refresh", tint = Sakin.inkSoft)
                    }
                }
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Tab("News", tab == FeedKind.NEWS) { tab = FeedKind.NEWS }
                    Tab("Tutorials", tab == FeedKind.TUTORIAL) { tab = FeedKind.TUTORIAL }
                }
                Spacer(Modifier.height(14.dp))
                if (tab == FeedKind.TUTORIAL) {
                    Row(
                        Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).clickable { openMediumApp(context) }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Your Medium", style = Type.body)
                            Text("Open your feed, lists and saved stories", style = Type.small)
                        }
                        Text("→", style = Type.body.copy(color = Sakin.claude))
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("From ${FeedRepository.MEDIUM_TAGS.joinToString(" · ") { "#$it" }}. Hands-on guides first; stories open in the Medium app.",
                        style = Type.small.copy(fontSize = 11.sp, color = Sakin.inkFaint))
                    Spacer(Modifier.height(8.dp))
                }
            }

            when {
                list.isEmpty() && loading -> item { Hint("Gathering today's AI news…") }
                list.isEmpty() && failed -> item { Hint("Couldn't reach the feeds. Check the connection and tap refresh.") }
                list.isEmpty() && data != null -> item { Hint(if (all.isEmpty()) "Nothing yet — tap refresh." else "Nothing new here in the last few days.") }
            }

            val firstMore = if (tab == FeedKind.TUTORIAL && list.any { it.guide }) list.indexOfFirst { !it.guide } else -1
            itemsIndexed(list, key = { _, it -> it.url }) { i, item ->
                if (i == firstMore) {
                    Text("MORE FROM MEDIUM", style = Type.label, modifier = Modifier.padding(top = 18.dp, bottom = 4.dp))
                }
                FeedRow(item) { open(context, item) }
            }
            item { Spacer(Modifier.height(32.dp)) }
        }
    }
}

@Composable
private fun Tab(label: String, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    Box(
        (if (selected) Modifier.glass(shape) else Modifier.clip(shape))
            .clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(label, style = Type.body.copy(fontSize = 14.sp, color = if (selected) Sakin.ink else Sakin.inkFaint))
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = Type.small, modifier = Modifier.padding(vertical = 24.dp))
}

@Composable
private fun FeedRow(item: FeedItem, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (item.big) {
                Box(Modifier.size(6.dp).clip(CircleShape).background(Sakin.claude))
                Spacer(Modifier.width(6.dp))
            }
            val meta = buildList {
                add(item.source)
                add(DateUtils.getRelativeTimeSpanString(item.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE).toString())
                if (item.points > 0) add("▲ ${item.points}")
            }.joinToString("  ·  ")
            Text(meta, style = Type.small.copy(fontSize = 12.sp, color = Sakin.inkFaint), maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false))
            if (item.guide) {
                Spacer(Modifier.width(8.dp))
                Text("GUIDE", style = Type.label.copy(fontSize = 10.sp, color = Sakin.claude, letterSpacing = 1.sp))
            }
        }
        Spacer(Modifier.height(4.dp))
        Text(item.title, style = Type.body.copy(fontSize = 17.sp, lineHeight = 22.sp, fontWeight = if (item.big) FontWeight.Medium else FontWeight.Normal),
            maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

private fun updatedLabel(d: FeedData?, loading: Boolean): String = when {
    d == null || d.fetchedAt == 0L -> if (loading) "Updating…" else "Not loaded yet"
    else -> "Updated " + DateUtils.getRelativeTimeSpanString(d.fetchedAt, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
}

/** Medium stories open in the Medium app (signed in, member stories readable); the rest in the browser. */
private fun open(context: Context, item: FeedItem) {
    val view = Intent(Intent.ACTION_VIEW, Uri.parse(item.url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (item.kind == FeedKind.TUTORIAL) {
        try { context.startActivity(Intent(view).setPackage(MEDIUM)); return } catch (_: ActivityNotFoundException) {}
    }
    runCatching { context.startActivity(view) }
}

private fun openMediumApp(context: Context) {
    val launch = context.packageManager.getLaunchIntentForPackage(MEDIUM)?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ?: Intent(Intent.ACTION_VIEW, Uri.parse("https://medium.com")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(launch) }
}
