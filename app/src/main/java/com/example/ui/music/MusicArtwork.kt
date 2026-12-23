package com.example.ui.music

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.music.MusicLibraryRepository
import com.example.ui.theme.VidoxIcons

@Composable
fun TrackAlbumArt(
    uri: String?,
    repository: MusicLibraryRepository?,
    contentDescription: String,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    iconSize: Dp = 36.dp
) {
    var bitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(uri, repository) {
        bitmap = if (!uri.isNullOrBlank() && repository != null) {
            repository.loadAlbumArt(uri, maxSizePx = 512)
        } else {
            null
        }
    }

    val shape = RoundedCornerShape(cornerRadius)
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.tertiary
    val surface = MaterialTheme.colorScheme.surfaceContainerHigh

    Box(
        modifier = modifier
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.28f),
                        surface,
                        secondary.copy(alpha = 0.24f)
                    )
                )
            ),
        contentAlignment = Alignment.Center
    ) {
        val loaded = bitmap
        if (loaded != null) {
            Image(
                bitmap = loaded.asImageBitmap(),
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize(0.62f)
                    .border(
                        width = 1.5.dp,
                        color = primary.copy(alpha = 0.28f),
                        shape = CircleShape
                    )
                    .background(Color.Black.copy(alpha = 0.14f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = VidoxIcons.MusicNote,
                    contentDescription = contentDescription,
                    tint = primary.copy(alpha = 0.9f),
                    modifier = Modifier.size(iconSize)
                )
            }
        }
    }
}
