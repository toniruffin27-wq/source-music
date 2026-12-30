package com.sourcemusic.app.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sourcemusic.app.lock.LockGate
import com.sourcemusic.app.lock.UnlockResult
import com.sourcemusic.app.ui.theme.Sm
import com.sourcemusic.app.ui.theme.goldTrim

/** Gold-trimmed rounded code pad (same layout as the SourceBots / Great Source lock). */
@Composable
fun LockScreen(gate: LockGate, onUnlocked: () -> Unit) {
    var entry by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var shakeKey by remember { mutableIntStateOf(0) }
    val shake = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        val wait = gate.lockoutSecondsLeft()
        if (wait > 0) status = "Too many wrong tries. Wait " + wait + " seconds."
    }
    LaunchedEffect(shakeKey) {
        if (shakeKey > 0) {
            for (x in listOf(18f, -18f, 12f, -12f, 6f, 0f)) shake.animateTo(x, tween(45))
        }
    }

    fun press(k: String) {
        when (k) {
            "C" -> entry = ""
            "<" -> entry = entry.dropLast(1)
            else -> {
                if (entry.length >= LockGate.CODE_LENGTH) return
                entry += k
                if (entry.length == LockGate.CODE_LENGTH) {
                    when (val r = gate.submit(entry)) {
                        UnlockResult.Unlocked -> { status = ""; entry = ""; onUnlocked() }
                        is UnlockResult.Wrong -> { status = "Wrong code. " + r.triesLeft + " tries left."; entry = ""; shakeKey++ }
                        is UnlockResult.LockedOut -> { status = "Too many wrong tries. Wait " + r.secondsLeft + " seconds."; entry = ""; shakeKey++ }
                    }
                }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Sm.sky).testTag("lock_screen"), contentAlignment = Alignment.Center) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Source Music", color = Sm.Icon, fontSize = 40.sp, fontWeight = FontWeight.Light)
            Spacer(Modifier.height(14.dp))
            Column(
                Modifier
                    .offset { IntOffset(shake.value.toInt(), 0) }
                    .clip(RoundedCornerShape(24.dp))
                    .background(Brush.verticalGradient(listOf(Sm.LockCardTop, Sm.LockCardBottom)))
                    .goldTrim(RoundedCornerShape(24.dp), 1f)
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("Enter your code", color = Sm.LockTitle, fontSize = 18.sp)
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.height(28.dp).testTag("lock_dots").semantics { contentDescription = entry.length.toString() + " digits entered" },
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    repeat(LockGate.CODE_LENGTH) { i ->
                        Box(
                            Modifier.size(16.dp).clip(CircleShape)
                                .background(if (i < entry.length) Sm.Gold else Sm.Gold.copy(alpha = 0.18f))
                                .goldTrim(CircleShape, 1f),
                        )
                    }
                }
                Text(
                    status, color = Sm.LockError, fontSize = 15.sp,
                    modifier = Modifier.padding(top = 6.dp, bottom = 8.dp).testTag("lock_status"),
                )
                val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "<")
                keys.chunked(3).forEach { row ->
                    Row {
                        row.forEach { k ->
                            val isFn = k == "C" || k == "<"
                            Box(
                                Modifier
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                                    .size(72.dp)
                                    .clip(CircleShape)
                                    .background(if (isFn) Brush.verticalGradient(listOf(Sm.LockCardBottom, Sm.LockCardBottom)) else Brush.verticalGradient(Sm.KeyFillColors))
                                    .goldTrim(CircleShape, 1f)
                                    .clickable { press(k) }
                                    .testTag("key_" + k)
                                    .semantics { contentDescription = if (k == "<") "Delete last digit" else if (k == "C") "Clear" else k },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    if (k == "<") "⌫" else if (k == "C") "Clear" else k,
                                    color = if (isFn) Sm.KeyLabel else Sm.Text,
                                    fontSize = if (k == "C") 16.sp else 26.sp,
                                )
                            }
                        }
                    }
                }
            }
            Text("Private · on this device", color = Sm.TextSoft, fontSize = 12.sp, modifier = Modifier.padding(top = 16.dp))
        }
    }
}
