package com.daymark.app.presentation.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.OfflinePin
import androidx.compose.material.icons.outlined.TaskAlt
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.daymark.app.presentation.motion.DaymarkMotionTokens
import com.daymark.app.presentation.motion.daymarkPointerHoverOverlay
import com.daymark.app.presentation.motion.daymarkPressFeedback
import com.daymark.app.presentation.theme.DaymarkBorders
import com.daymark.app.presentation.theme.DaymarkMonoTextStyle
import com.daymark.app.presentation.theme.DaymarkRadii
import com.daymark.app.presentation.theme.DaymarkSizes
import com.daymark.app.presentation.theme.DaymarkSpacing

@Composable
fun DaymarkDashboardHeader(
    dateLabel: String,
    profileInitials: String,
    profileName: String,
    profilePhotoUri: String?,
    decodeAvatarBitmap: suspend (String?) -> Bitmap?,
    onProfileClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val horizontalPadding = when {
                maxWidth < 360.dp -> 12.dp
                maxWidth >= 600.dp -> DaymarkSpacing.GutterLg
                else -> DaymarkSpacing.GutterMd
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .padding(horizontal = horizontalPadding, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = "Today",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = dateLabel,
                        style = DaymarkMonoTextStyle,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                val profileInteraction = remember { MutableInteractionSource() }
                ProfileAvatar(
                    photoUri = profilePhotoUri,
                    initials = profileInitials,
                    size = DaymarkSizes.AvatarSm,
                    initialsTextStyle = MaterialTheme.typography.labelLarge,
                    decodeBitmap = decodeAvatarBitmap,
                    border = BorderStroke(DaymarkBorders.Hairline, MaterialTheme.colorScheme.outlineVariant),
                    contentDescription = "Personal Profile: $profileName",
                    modifier = Modifier
                        .clip(CircleShape)
                        .daymarkPressFeedback(
                            interactionSource = profileInteraction,
                            pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                        )
                        .daymarkPointerHoverOverlay(
                            interactionSource = profileInteraction,
                            shape = CircleShape,
                        )
                        .semantics { contentDescription = "Personal Profile: $profileName" }
                        .clickable(
                            interactionSource = profileInteraction,
                            indication = LocalIndication.current,
                            onClick = onProfileClick,
                        ),
                )
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DaymarkSizes.DividerAlpha))
    }
}

@Composable
fun DaymarkSubScreenHeader(
    title: String,
    subtitle: String? = null,
    onBackClick: (() -> Unit)? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
    trailingContent: (@Composable RowScope.() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        BoxWithConstraints(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            val horizontalPadding = when {
                maxWidth < 360.dp -> 12.dp
                maxWidth >= 600.dp -> DaymarkSpacing.GutterLg
                else -> DaymarkSpacing.GutterMd
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 620.dp)
                    .padding(horizontal = horizontalPadding, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(DaymarkSpacing.GutterSm),
                ) {
                    if (onBackClick != null) {
                        val backInteraction = remember { MutableInteractionSource() }
                        IconButton(
                            onClick = onBackClick,
                            interactionSource = backInteraction,
                            modifier = Modifier
                                .size(DaymarkSizes.TouchTargetMin)
                                .daymarkPressFeedback(
                                    interactionSource = backInteraction,
                                    pressedScale = DaymarkMotionTokens.ICON_PRESS_SCALE,
                                ),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                                tint = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    } else if (leadingIcon != null) {
                        leadingIcon()
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                text = subtitle,
                                style = DaymarkMonoTextStyle,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                if (trailingContent != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        content = trailingContent,
                    )
                }
            }
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = DaymarkSizes.DividerAlpha))
    }
}
