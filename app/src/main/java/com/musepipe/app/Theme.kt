
package com.musepipe.app
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
object Tokens{val Bg=Color(0xFF0A0A0B);val Surface=Color(0xFF141415);val Text=Color(0xFFECECEC);val Muted=Color(0xFF9A9A9A);val Accent=Color(0xFF2FE92B);val Error=Color(0xFFFF6B6B)}
object Spacing{val Xs=4.dp;val Sm=8.dp;val Md=16.dp;val Lg=24.dp;val Touch=48.dp;val Radius=28.dp}
val AppTypography=Typography(headlineMedium=TextStyle(fontSize=24.sp,fontWeight=FontWeight.SemiBold),titleMedium=TextStyle(fontSize=16.sp,fontWeight=FontWeight.Medium),bodyMedium=TextStyle(fontSize=14.sp),labelLarge=TextStyle(fontSize=14.sp,fontWeight=FontWeight.Medium))
@Composable fun MusePipeTheme(content:@Composable ()->Unit){MaterialTheme(colorScheme=darkColorScheme(primary=Tokens.Accent,background=Tokens.Bg,surface=Tokens.Surface,onBackground=Tokens.Text,onSurface=Tokens.Text,error=Tokens.Error),typography=AppTypography,content=content)}
