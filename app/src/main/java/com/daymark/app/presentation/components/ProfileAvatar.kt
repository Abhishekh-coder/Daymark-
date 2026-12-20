package com.daymark.app.presentation.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.LocalReducedMotion

@Composable
fun ProfileAvatar(
    photoUri: String?,
    initials: String,
    size: Dp,
    initialsTextStyle: TextStyle,
    decodeBitmap: suspend (String?) -> Bitmap?,
    modifier: Modifier = Modifier,
    border: BorderStroke? = null,
    contentDescription: String = "Profile photo",
) {
    val reducedMotion = LocalReducedMotion.current
    val bitmap by produceState<Bitmap?>(initialValue = null, key1 = photoUri) {
        value = if (photoUri.isNullOrBlank()) null else decodeBitmap(photoUri)
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        border = border,
        modifier = modifier.size(size),
    ) {
        AnimatedContent(
            targetState = bitmap to initials,
            transitionSpec = {
                ContentTransform(
                    targetContentEnter = if (reducedMotion) {
                        EnterTransition.None
                    } else {
                        fadeIn(DaymarkMotionTokens.specSmall(false))
                    },
                    initialContentExit = if (reducedMotion) {
                        ExitTransition.None
                    } else {
                        fadeOut(DaymarkMotionTokens.specMicro(false))
                    },
                )
            },
            label = "profileAvatar",
        ) { (loadedBitmap, textInitials) ->
            if (loadedBitmap != null) {
                Image(
                    bitmap = loadedBitmap.asImageBitmap(),
                    contentDescription = contentDescription,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape),
                )
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                ) {
                    Text(
                        text = textInitials,
                        style = initialsTextStyle,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
            }
        }
    }
}
