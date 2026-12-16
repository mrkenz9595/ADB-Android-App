package com.example.ui.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.SettingsApplications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.model.AppType
import com.example.domain.model.ConnectionState
import com.example.ui.theme.MonoFontFamily
import com.example.ui.theme.StatusConnectedGreen
import com.example.ui.theme.StatusConnectingAmber
import com.example.ui.theme.StatusErrorCoral

@Composable
fun ConnectionStatusBadge(
    state: ConnectionState,
    modifier: Modifier = Modifier
) {
    val (dotColor, label, containerColor) = when (state) {
        is ConnectionState.Connected -> Triple(
            StatusConnectedGreen,
            stringResource(R.string.status_connected),
            StatusConnectedGreen.copy(alpha = 0.16f)
        )
        is ConnectionState.Connecting -> Triple(
            StatusConnectingAmber,
            stringResource(R.string.status_connecting),
            StatusConnectingAmber.copy(alpha = 0.16f)
        )
        is ConnectionState.AwaitingAuthorization -> Triple(
            StatusConnectingAmber,
            stringResource(R.string.status_awaiting_auth),
            StatusConnectingAmber.copy(alpha = 0.18f)
        )
        is ConnectionState.Error -> Triple(
            StatusErrorCoral,
            stringResource(R.string.status_error),
            StatusErrorCoral.copy(alpha = 0.16f)
        )
        ConnectionState.Disconnected -> Triple(
            MaterialTheme.colorScheme.outline,
            stringResource(R.string.status_disconnected),
            MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.8f)
        )
    }

    val isPulsing = state is ConnectionState.Connected ||
        state is ConnectionState.Connecting ||
        state is ConnectionState.AwaitingAuthorization

    val pulseAlpha = if (isPulsing) {
        val transition = rememberInfiniteTransition(label = "status_pulse")
        val anim by transition.animateFloat(
            initialValue = 0.35f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(900),
                repeatMode = RepeatMode.Reverse
            ),
            label = "pulse_alpha"
        )
        anim
    } else {
        1f
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = containerColor,
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .alpha(pulseAlpha)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (state is ConnectionState.Disconnected) {
                    MaterialTheme.colorScheme.onSurfaceVariant
                } else {
                    dotColor
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun AppMonogramBadge(
    appName: String,
    packageName: String,
    appType: AppType,
    size: Dp = 46.dp,
    modifier: Modifier = Modifier
) {
    val palette = listOf(
        MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer,
        MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer to MaterialTheme.colorScheme.onTertiaryContainer,
        Color(0xFF1E3A5F) to Color(0xFF93C5FD),
        Color(0xFF1F3B36) to Color(0xFF6EE7B7),
        Color(0xFF3A2A4D) to Color(0xFFD8B4FE)
    )
    val (bg, fg) = if (appType == AppType.SYSTEM) {
        MaterialTheme.colorScheme.surfaceContainerHighest to MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        palette[FormatUtils.colorBucketFor(packageName)]
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(bg),
        contentAlignment = Alignment.Center
    ) {
        if (appType == AppType.SYSTEM) {
            Icon(
                imageVector = Icons.Rounded.SettingsApplications,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(size * 0.52f)
            )
        } else {
            Text(
                text = FormatUtils.monogramFor(appName, packageName),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontFamily = MonoFontFamily,
                    fontWeight = FontWeight.SemiBold
                ),
                color = fg
            )
        }
    }
}

@Composable
fun AppTypeTag(
    appType: AppType,
    modifier: Modifier = Modifier
) {
    val isSystem = appType == AppType.SYSTEM
    val container = if (isSystem) {
        MaterialTheme.colorScheme.surfaceContainerHighest
    } else {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
    }
    val content = if (isSystem) {
        MaterialTheme.colorScheme.onSurfaceVariant
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = if (isSystem) Icons.Rounded.SettingsApplications else Icons.Rounded.Android,
                contentDescription = null,
                modifier = Modifier.size(12.dp),
                tint = content
            )
            Text(
                text = if (isSystem) {
                    stringResource(R.string.apps_filter_system)
                } else {
                    stringResource(R.string.apps_filter_user)
                },
                style = MaterialTheme.typography.labelSmall,
                color = content
            )
        }
    }
}

@Composable
fun ErrorBannerCard(
    message: String,
    technicalDetail: String? = null,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f)
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(22.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                if (!technicalDetail.isNullOrBlank()) {
                    Text(
                        text = technicalDetail,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.78f),
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
