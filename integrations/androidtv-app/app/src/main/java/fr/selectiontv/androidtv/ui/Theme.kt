package fr.selectiontv.androidtv.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object CinemaColors {
    val Bg = Color(0xFF0A0C10)
    val Surface = Color(0xFF131720)
    val Surface2 = Color(0xFF1B2230)
    val Line = Color(0x22F6F1E7)
    val Ivory = Color(0xFFF6F1E7)
    val InkSoft = Color(0xFFD6D0C4)
    val Muted = Color(0xFF969187)
    val Gold = Color(0xFFDFB871)
    val GoldSoft = Color(0x28DFB871)
    val GoldBorder = Color(0x78DFB871)
    val Emerald = Color(0xFF46BC80)
    val EmeraldBg = Color(0xFF133825)
    val EmeraldInk = Color(0xFFE3FAEC)
    val Amber = Color(0xFFE7934F)
    val AmberBg = Color(0xFF47270E)
    val AmberInk = Color(0xFFFFEBD9)
    val DarkOnGold = Color(0xFF12100C)
}

val CinemaSerif = FontFamily.Serif
val CinemaSans = FontFamily.SansSerif

@Composable
fun TvPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    count: Int? = null,
    selected: Boolean = false,
    accent: Color? = null,
    fontSize: TextUnit = 11.5.sp,
    horizontalPadding: Dp = 11.dp,
    verticalPadding: Dp = 6.dp,
) {
    var focused by remember { mutableStateOf(false) }
    val bg = when {
        focused -> CinemaColors.Gold
        accent != null -> accent
        selected -> Color(0x1FF6F1E7)
        else -> Color(0x0DFFFFFF)
    }
    val fg = when {
        focused -> CinemaColors.DarkOnGold
        accent == CinemaColors.EmeraldBg -> CinemaColors.EmeraldInk
        accent == CinemaColors.GoldSoft -> CinemaColors.Gold
        selected -> CinemaColors.Ivory
        else -> CinemaColors.InkSoft
    }
    val borderColor = when {
        focused -> Color.White
        accent == CinemaColors.EmeraldBg -> CinemaColors.Emerald
        accent == CinemaColors.GoldSoft -> CinemaColors.GoldBorder
        selected -> Color(0x38F6F1E7)
        else -> CinemaColors.Line
    }
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(bg)
            .border(BorderStroke(if (focused) 2.dp else 1.dp, borderColor), shape)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick)
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = fontSize,
            fontFamily = CinemaSans,
            fontWeight = if (focused || selected || accent != null) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
        )
        if (count != null && count > 0) {
            Text(
                text = count.toString(),
                color = if (focused) CinemaColors.DarkOnGold else CinemaColors.Gold,
                fontSize = 10.sp,
                fontFamily = CinemaSans,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
            )
        }
    }
}

@Composable
fun CinemaBadge(
    text: String,
    bg: Color = Color(0x14FFFFFF),
    fg: Color = CinemaColors.InkSoft,
    border: Color = CinemaColors.Line,
    fontSize: TextUnit = 10.sp,
) {
    val shape = RoundedCornerShape(4.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(bg)
            .border(1.dp, border, shape)
            .padding(horizontal = 6.dp, vertical = 2.5.dp),
    ) {
        Text(
            text = text,
            color = fg,
            fontSize = fontSize,
            fontFamily = CinemaSans,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
