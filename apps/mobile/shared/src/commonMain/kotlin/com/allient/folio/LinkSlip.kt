package com.allient.folio

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * What the person compares or types on another device: a six-digit code or an address. It looks the same on the tablet, in the desktop app
 * and in the web app (`.code` in packages/viewer), so that two screens side by side can be compared at a glance.
 */
@Composable
fun LinkSlip(text: String, modifier: Modifier = Modifier, size: TextUnit = 20.sp, spacing: TextUnit = 0.sp) = Text(text,
    modifier.fillMaxWidth().background(FolioColors.AccentSoft, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 14.dp),
    fontSize = size, lineHeight = size * 1.2f, fontWeight = FontWeight.SemiBold, color = FolioColors.Ink, letterSpacing = spacing, textAlign = TextAlign.Center)

/** Spaced for the eye, read digit by digit by a screen reader. */
@Composable
fun LinkCode(code: String, modifier: Modifier = Modifier) =
    LinkSlip(code.chunked(3).joinToString(" "), modifier.semantics { contentDescription = code.toList().joinToString(" ") }, 44.sp, 3.sp)
