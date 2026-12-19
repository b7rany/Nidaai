package com.nidaai.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Sos
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.sp

private val Forest = Color(0xFF126B43)
private val Green = Color(0xFF168653)
private val Pale = Color(0xFFEAF5EE)
private val Ink = Color(0xFF173D2B)
private val Muted = Color(0xFF64756B)
private val Emergency = Color(0xFFD92727)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                MaterialTheme {
                    WadehHome()
                }
            }
        }
    }
}

@Composable
private fun WadehHome() {
    val notice = remember { mutableStateOf("الاتصال بالخدمة غير مهيأ بعد") }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color(0xFFF7FAF8)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Icon(Icons.Default.Info, contentDescription = "معلومات", tint = Forest)
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("واضح", fontSize = 32.sp, fontWeight = FontWeight.Black, color = Forest)
                    Text("إذا نادى أحد، الكل يسمع ويستجيب!", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Muted)
                }
                Icon(Icons.Default.Settings, contentDescription = "الإعدادات", tint = Forest)
            }

            Spacer(Modifier.height(28.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StatusCard(
                    modifier = Modifier.weight(1f),
                    title = "المتواجدون",
                    value = "—",
                    detail = "بانتظار الاتصال",
                    icon = { Icon(Icons.Default.Groups, null, tint = Green) }
                )
                FrequencyCard(modifier = Modifier.weight(1.25f))
                SignalCard(modifier = Modifier.weight(1f))
            }

            Spacer(Modifier.height(44.dp))

            Button(
                onClick = { notice.value = "لم يُرسل النداء: خدمة الاستقبال لم تُربط بعد." },
                modifier = Modifier.size(226.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = Emergency),
                elevation = ButtonDefaults.buttonElevation(defaultElevation = 10.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Sos, contentDescription = null, modifier = Modifier.size(64.dp), tint = Color.White)
                    Spacer(Modifier.height(8.dp))
                    Text("واضح", fontSize = 38.sp, fontWeight = FontWeight.Black, color = Color.White)
                }
            }

            Spacer(Modifier.height(30.dp))

            Text(
                "اضغط لبدء النداء",
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                color = Forest
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "استدعاء واستجابة عبر قناة واضح",
                fontSize = 13.sp,
                color = Muted
            )

            Spacer(Modifier.weight(1f))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = Pale)
            ) {
                Text(
                    text = notice.value,
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    color = Ink,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
            Spacer(Modifier.height(18.dp))
            Text("واضح • أبشر، حاضر، تأمر", color = Forest, fontWeight = FontWeight.Bold)
        }
    }
}


@Composable
private fun SignalCard(modifier: Modifier) {
    Card(
        modifier = modifier.height(126.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Pale)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("إشارة واضح", color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(9.dp))
            Row(
                modifier = Modifier.height(25.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.Bottom
            ) {
                repeat(5) { index ->
                    Box(
                        Modifier.width(5.dp)
                            .height((7 + index * 4).dp)
                            .background(Color(0xFF9BA99F), RoundedCornerShape(2.dp))
                    )
                }
            }
            Text("غير متصل", color = Forest, fontSize = 15.sp, fontWeight = FontWeight.Black)
            Text("بانتظار الخدمة", color = Muted, fontSize = 9.sp)
        }
    }
}

@Composable
private fun FrequencyCard(modifier: Modifier) {
    Card(
        modifier = modifier.height(126.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFFD7DED0)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text("القناة", color = Color(0xFF344638), fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(5.dp),
                colors = CardDefaults.cardColors(containerColor = Color(0xFF202A20)),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 7.dp, vertical = 5.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        "101.1",
                        color = Color(0xFFB9E68A),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.sp
                    )
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        repeat(13) { index ->
                            Box(
                                Modifier.width(1.dp)
                                    .height(if (index % 3 == 0) 6.dp else 3.dp)
                                    .background(Color(0xFF82966E))
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(5.dp))
            Text("قناة واضح العامة", color = Color(0xFF52634F), fontSize = 9.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun StatusCard(
    modifier: Modifier,
    title: String,
    value: String,
    detail: String,
    icon: @Composable () -> Unit
) {
    Card(
        modifier = modifier.height(126.dp),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = Pale)
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(9.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(title, color = Ink, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Box(Modifier.size(25.dp), contentAlignment = Alignment.Center) { icon() }
            Text(value, color = Forest, fontSize = 19.sp, fontWeight = FontWeight.Black)
            Text(detail, color = Muted, fontSize = 9.sp)
        }
    }
}
