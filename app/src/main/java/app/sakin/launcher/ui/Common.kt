package app.sakin.launcher.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.sakin.launcher.apps.AppEntry
import app.sakin.launcher.apps.AppRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun Modifier.glass(shape: Shape = RoundedCornerShape(28.dp)) =
    this.clip(shape).background(Sakin.glass).border(1.dp, Sakin.glassStroke, shape)

@Composable
fun AppIcon(app: AppEntry, repo: AppRepository, size: Dp, modifier: Modifier = Modifier) {
    val bmp by produceState<ImageBitmap?>(null, app.component) {
        value = withContext(Dispatchers.IO) { repo.icon(app) }
    }
    Box(modifier.size(size)) {
        bmp?.let { Image(it, contentDescription = null, modifier = Modifier.size(size).clip(CircleShape)) }
    }
}
