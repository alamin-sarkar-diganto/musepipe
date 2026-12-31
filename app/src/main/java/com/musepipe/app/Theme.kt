package com.musepipe.app
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
object Tokens{val Bg=Color(0xFFF4F4F6);val Surface=Color.White;val Text=Color(0xFF111114);val Muted=Color(0xFF7A7A80);val Accent=Color(0xFF1FA84A);val Error=Color(0xFFD64545);val White=Color.White;val Divider=Color(0xFFE5E5EA);val Glass=Color.White.copy(alpha=0.72f);val GlassRim=Color.White.copy(alpha=0.9f)}
object Spacing{val Xs=4.dp;val Sm=8.dp;val Md=16.dp;val Lg=24.dp;val Touch=48.dp;val Radius=28.dp;val D1=1.dp;val D12=12.dp;val D20=20.dp;val D28=28.dp;val D56=56.dp;val D60=60.dp;val D120=120.dp;val Pill=50.dp;val Field=20.dp;val DockPad=12.dp;val RowPad=12.dp;val CardPad=8.dp}
val AppTypography=Typography(headlineLarge=TextStyle(fontSize=36.sp,fontWeight=FontWeight.Bold),headlineMedium=TextStyle(fontSize=28.sp,fontWeight=FontWeight.Bold),titleLarge=TextStyle(fontSize=18.sp,fontWeight=FontWeight.SemiBold),bodyLarge=TextStyle(fontSize=17.sp),labelSmall=TextStyle(fontSize=13.sp,fontWeight=FontWeight.SemiBold),titleMedium=TextStyle(fontSize=17.sp,fontWeight=FontWeight.SemiBold),bodyMedium=TextStyle(fontSize=15.sp),labelLarge=TextStyle(fontSize=15.sp,fontWeight=FontWeight.Medium))
@Composable fun MusePipeTheme(content:@Composable ()->Unit){MaterialTheme(colorScheme=lightColorScheme(primary=Tokens.Accent,background=Tokens.Bg,surface=Tokens.Surface,onBackground=Tokens.Text,onSurface=Tokens.Text,onPrimary=Color.White,error=Tokens.Error),typography=AppTypography,content=content)}
