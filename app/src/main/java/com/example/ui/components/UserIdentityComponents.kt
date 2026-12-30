package com.example.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.data.PublicUser
import com.example.ui.theme.WePurple

private val MENTION_REGEX = Regex("@([A-Za-z0-9_.]{2,32})")
private const val MENTION_TAG = "weapp_mention"

/**
 * Reusable clickable user avatar that consumes taps independently so parent
 * post/video/chat rows do not trigger underneath.
 */
@Composable
fun UserAvatar(
    userId: String,
    name: String,
    photoUrl: String = "",
    size: Dp = 44.dp,
    highlightBorder: Boolean = false,
    onOpenProfile: ((String) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val cleanUid = userId.trim()
    val canOpen = cleanUid.isNotEmpty() && onOpenProfile != null
    Box(
        modifier = modifier
            .clip(CircleShape)
            .then(
                if (canOpen) {
                    Modifier
                        .clickable { onOpenProfile?.invoke(cleanUid) }
                        .testTag("user_avatar_$cleanUid")
                } else {
                    Modifier
                }
            )
    ) {
        WeAppAvatar(
            name = name,
            size = size,
            highlightBorder = highlightBorder,
            photoUrl = photoUrl
        )
    }
}

/**
 * Reusable clickable user display name or @username that opens /profile/{userId}
 * without propagating the tap to any enclosing card/row.
 */
@Composable
fun UserName(
    userId: String,
    name: String,
    modifier: Modifier = Modifier,
    prefix: String = "",
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight? = null,
    maxLines: Int = 1,
    overflow: TextOverflow = TextOverflow.Ellipsis,
    onOpenProfile: ((String) -> Unit)? = null
) {
    val cleanUid = userId.trim()
    val canOpen = cleanUid.isNotEmpty() && onOpenProfile != null
    val display = if (prefix.isNotEmpty()) "$prefix$name" else name
    Text(
        text = display,
        style = style,
        color = color,
        fontWeight = fontWeight,
        maxLines = maxLines,
        overflow = overflow,
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .then(
                if (canOpen) {
                    Modifier
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onOpenProfile?.invoke(cleanUid) }
                        .testTag("user_name_$cleanUid")
                } else {
                    Modifier
                }
            )
    )
}

/**
 * Renders text with highlighted, tappable @username mentions resolved against real
 * loaded users (plus optional currentUser fallback). Tapping non-mention text does
 * not swallow clicks meant for enclosing surfaces.
 */
@Composable
fun MentionableText(
    text: String,
    publicUsers: List<PublicUser>,
    onOpenProfile: (String) -> Unit,
    modifier: Modifier = Modifier,
    currentUserId: String = "",
    currentUsername: String = "",
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = MaterialTheme.colorScheme.onSurface,
    mentionColor: Color = WePurple,
    maxLines: Int = Int.MAX_VALUE,
    overflow: TextOverflow = TextOverflow.Clip,
    onNonMentionClick: (() -> Unit)? = null
) {
    val userIdByHandle = remember(publicUsers, currentUserId, currentUsername) {
        buildMap<String, String> {
            publicUsers.forEach { u ->
                val uname = u.username.trim().lowercase()
                if (uname.isNotEmpty() && u.userId.isNotBlank()) put(uname, u.userId)
                val dname = u.displayName.trim().lowercase().replace(" ", "")
                if (dname.isNotEmpty() && u.userId.isNotBlank() && dname !in this) put(dname, u.userId)
            }
            val selfHandle = currentUsername.trim().lowercase()
            if (selfHandle.isNotEmpty() && currentUserId.isNotBlank()) {
                put(selfHandle, currentUserId)
            }
        }
    }

    val annotated = remember(text, userIdByHandle, mentionColor) {
        buildAnnotatedString {
            append(text)
            MENTION_REGEX.findAll(text).forEach { match ->
                val handle = match.groupValues[1].trim().lowercase()
                val targetUid = userIdByHandle[handle]
                addStyle(
                    style = SpanStyle(
                        color = mentionColor,
                        fontWeight = FontWeight.SemiBold
                    ),
                    start = match.range.first,
                    end = match.range.last + 1
                )
                if (!targetUid.isNullOrBlank()) {
                    addStringAnnotation(
                        tag = MENTION_TAG,
                        annotation = targetUid,
                        start = match.range.first,
                        end = match.range.last + 1
                    )
                }
            }
        }
    }

    val hasResolvableMentions = remember(annotated) {
        annotated.getStringAnnotations(MENTION_TAG, 0, annotated.length).isNotEmpty()
    }
    var layoutResult by remember(annotated) { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = annotated,
        style = style,
        color = color,
        maxLines = maxLines,
        overflow = overflow,
        onTextLayout = { layoutResult = it },
        modifier = if (hasResolvableMentions) {
            modifier.pointerInput(annotated, onNonMentionClick) {
                detectTapGestures { offset ->
                    val layout = layoutResult ?: return@detectTapGestures
                    val pos = layout.getOffsetForPosition(offset)
                    val hit = annotated
                        .getStringAnnotations(tag = MENTION_TAG, start = pos, end = pos)
                        .firstOrNull()
                    if (hit != null && hit.item.isNotBlank()) {
                        onOpenProfile(hit.item)
                    } else {
                        onNonMentionClick?.invoke()
                    }
                }
            }
        } else if (onNonMentionClick != null) {
            modifier.clickable(onClick = onNonMentionClick)
        } else {
            modifier
        }
    )
}
