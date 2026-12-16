package ru.doctorakb

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

class AlarmAlertActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val title = intent.getStringExtra(EXTRA_TITLE) ?: "Внимание: аккумулятор"
        val message = intent.getStringExtra(EXTRA_MESSAGE) ?: "Проверьте состояние устройства."
        setContent { MaterialTheme { AlarmAlertScreen(title, message) { finish() } } }
    }

    companion object {
        const val EXTRA_TITLE = "alarm_title"
        const val EXTRA_MESSAGE = "alarm_message"
    }
}

@Composable
private fun AlarmAlertScreen(title: String, message: String, onStop: () -> Unit) {
    val toneGenerator = remember {
        runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 90) }.getOrNull()
    }
    DisposableEffect(toneGenerator) {
        onDispose {
            toneGenerator?.stopTone()
            toneGenerator?.release()
        }
    }
    LaunchedEffect(toneGenerator) {
        while (true) {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 650)
            delay(1_800L)
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color(0xFF170707)).padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("ТРЕВОГА", color = Color(0xFFFF5252), fontSize = 34.sp, fontWeight = FontWeight.Black)
            Text(title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(message, color = Color(0xFFFFCDD2), fontSize = 18.sp, textAlign = TextAlign.Center)
            Button(
                onClick = onStop,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFFFF5252),
                    contentColor = Color.White
                )
            ) {
                Text("Отключить сигнал", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}
