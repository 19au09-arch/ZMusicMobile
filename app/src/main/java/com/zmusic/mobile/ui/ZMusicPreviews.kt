package com.zmusic.mobile.ui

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
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Preview(name = "1. Главная — Моя волна", widthDp = 390, heightDp = 820, showBackground = true)
@Composable
fun YandexStyleHomePreview() {
    Box(modifier = Modifier.fillMaxSize()) {
        HomeWaveAuraBackground(auraColor = Color(0xFF1338D4), isPlaying = true)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 34.dp, bottom = 14.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                YandexYear2026Badge(compact = true)
                Surface(shape = RoundedCornerShape(50), color = Color(0x45000000)) {
                    Text(
                        "Мне нравится",
                        color = YandexColors.Yellow,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                    )
                }
                Icon(Icons.Rounded.Search, contentDescription = null, tint = Color.White)
            }
            Spacer(Modifier.height(64.dp))
            Text(
                "Human Resource 404,\n90RISK09",
                color = Color.White,
                fontSize = 34.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(22.dp))
            TrackCoverImage(url = "", size = 134.dp, cornerRadius = 18.dp)
            Spacer(Modifier.height(18.dp))
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(shape = CircleShape, color = Color(0x2BFFFFFF), modifier = Modifier.size(54.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Pause, contentDescription = null, tint = Color.White)
                    }
                }
                Surface(
                    shape = RoundedCornerShape(27.dp),
                    color = Color(0x2BFFFFFF),
                    modifier = Modifier.weight(1f).height(54.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("CAN'T STOP ME", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
                Surface(shape = CircleShape, color = Color(0x2BFFFFFF), modifier = Modifier.size(54.dp)) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Favorite, contentDescription = null, tint = Color.White)
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            YandexBottomNavBar(activeTab = 0, onSelectTab = {})
        }
    }
}
