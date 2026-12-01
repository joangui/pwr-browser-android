package com.joanguisado.obert.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import com.joanguisado.obert.data.UrlInput

val Orange = Color(0xFFC2410C)
val OrangeLight = Color(0xFFFFA94D)
val PrivatePurple = Color(0xFF6E3FBF)

private val LightColors = lightColorScheme(
    primary = Orange, onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBC9), onPrimaryContainer = Color(0xFF3A0B00),
    secondary = Color(0xFF77574A), secondaryContainer = Color(0xFFFFDBCE),
    tertiary = PrivatePurple,
    background = Color(0xFFFBF8F4), surface = Color(0xFFFBF8F4),
    surfaceContainer = Color(0xFFF2ECE6), surfaceContainerHigh = Color(0xFFECE6E0), surfaceContainerHighest = Color(0xFFE6E0DA),
    surfaceContainerLow = Color(0xFFF7F2EC),
)

private val DarkColors = darkColorScheme(
    primary = OrangeLight, onPrimary = Color(0xFF4A1A00),
    primaryContainer = Color(0xFF6A2A00), onPrimaryContainer = Color(0xFFFFDBC9),
    tertiary = Color(0xFFD0BCFF),
    background = Color(0xFF141218), surface = Color(0xFF141218),
    surfaceContainer = Color(0xFF211F26), surfaceContainerHigh = Color(0xFF2B2930), surfaceContainerHighest = Color(0xFF36343B),
    surfaceContainerLow = Color(0xFF1D1B20),
)

@Composable
fun ObertTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}

/** Site icon: the page's own favicon if we have it, otherwise Google's favicon service, otherwise a letter tile. */
@Composable
fun SiteIcon(url: String?, size: Dp, bitmap: Bitmap? = null, modifier: Modifier = Modifier) {
    val host = UrlInput.bareHost(url) ?: ""
    val shape = RoundedCornerShape(size * 0.24f)
    val hue = (host.fold(0) { a, c -> (a * 31 + c.code) % 360 }).toFloat()
    val letter: @Composable () -> Unit = {
        Box(Modifier.size(size).clip(shape).background(Color.hsv(hue, 0.35f, 0.82f)), contentAlignment = Alignment.Center) {
            Text(host.take(1).uppercase().ifEmpty { "•" }, color = Color.White, fontWeight = FontWeight.SemiBold,
                fontSize = (size.value * 0.46f).sp)
        }
    }
    when {
        bitmap != null -> Image(bitmap.asImageBitmap(), null, modifier.size(size).clip(shape), contentScale = ContentScale.Fit)
        host.isNotEmpty() -> SubcomposeAsyncImage(
            model = "https://www.google.com/s2/favicons?domain=$host&sz=128",
            contentDescription = null,
            modifier = modifier.size(size).clip(shape),
            loading = { letter() },
            error = { letter() },
        )
        else -> Box(modifier) { letter() }
    }
}

@Composable
fun isWide(): Boolean = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600

@Composable
fun privateTint(isPrivate: Boolean): Color =
    if (isPrivate) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.primary
