package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.MediaSessionOption
import com.example.ui.theme.BorderHairline
import com.example.ui.theme.BorderStrong
import com.example.ui.theme.PureBlack
import com.example.ui.theme.SurfaceDark
import com.example.ui.theme.SurfaceElevated
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary

@Composable
fun MediaSourceCard(
    sessions: List<MediaSessionOption>,
    autoSelect: Boolean,
    notificationAccessGranted: Boolean,
    onSelectSession: (String?) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(SurfaceDark, RoundedCornerShape(5.dp))
            .border(1.dp, BorderHairline, RoundedCornerShape(5.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = stringResource(R.string.section_media_source),
                style = MaterialTheme.typography.labelMedium,
                color = TextSecondary,
                modifier = Modifier.padding(start = 2.dp),
            )
            Surface(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .heightIn(min = 26.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .clickable { onSelectSession(null) }
                    .testTag("btn_media_source_auto"),
                color = if (autoSelect) TextPrimary else SurfaceElevated,
                shape = RoundedCornerShape(3.dp),
                border = BorderStroke(1.dp, if (autoSelect) BorderStrong else BorderHairline),
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.media_source_auto),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (autoSelect) FontWeight.Bold else FontWeight.Normal,
                        ),
                        color = if (autoSelect) PureBlack else TextPrimary,
                        maxLines = 1,
                    )
                }
            }
        }

        when {
            !notificationAccessGranted -> {
                Text(
                    text = stringResource(R.string.media_source_no_access),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp),
                )
            }
            sessions.isEmpty() -> {
                Text(
                    text = stringResource(R.string.media_source_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(horizontal = 2.dp, vertical = 3.dp),
                )
            }
            else -> {
                sessions.forEachIndexed { idx, option ->
                    MediaSourceRow(
                        option = option,
                        testTag = "media_source_item_$idx",
                        onClick = { onSelectSession(option.tokenKey) },
                    )
                }
            }
        }
    }
}

@Composable
private fun MediaSourceRow(
    option: MediaSessionOption,
    testTag: String,
    onClick: () -> Unit,
) {
    val bg = if (option.isSelected) SurfaceElevated else PureBlack
    val border = if (option.isSelected) BorderStrong else BorderHairline
    val subtitle = option.artistTitleText.ifEmpty {
        stringResource(R.string.media_source_no_track)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .then(
                    if (option.isPlaying) {
                        Modifier.background(TextPrimary, CircleShape)
                    } else {
                        Modifier.border(1.2.dp, TextSecondary, CircleShape)
                    }
                )
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(1.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(
                    text = option.appName,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (option.isSelected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (option.isSelected) TextPrimary else TextPrimary.copy(alpha = 0.88f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(
                        if (option.isPlaying) R.string.media_source_playing else R.string.media_source_paused
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (option.isPlaying) TextPrimary else TextSecondary,
                    maxLines = 1,
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (option.isSelected) {
            Icon(
                painter = painterResource(id = R.drawable.ic_check),
                contentDescription = option.appName,
                tint = TextPrimary,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}
