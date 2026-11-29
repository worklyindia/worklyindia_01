package com.worklyindia.aivoice

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.platform.ComposeView
import io.github.sceneview.SceneView
import io.github.sceneview.rememberModelInstance
import kotlin.math.min

/**
 * Real-time Filament renderer for the rigged JARVIS female GLB avatar.
 * The model is bundled in app assets, so rendering is offline after install.
 */
internal class Jarvis3DAvatarView(context: Context) : ComposeView(context) {
    enum class Mode { IDLE, LISTENING, THINKING, SPEAKING }

    private val currentMode = mutableStateOf(Mode.IDLE)
    private val currentEmotion = mutableStateOf(JarvisEmotionEngine.Emotion.NEUTRAL)

    init {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            JarvisFemaleAvatarScene(mode = currentMode.value, emotion = currentEmotion.value)
        }
    }

    fun setMode(next: Mode) {
        if (currentMode.value != next) currentMode.value = next
    }

    fun setEmotion(next: JarvisEmotionEngine.Emotion) {
        if (currentEmotion.value != next) currentEmotion.value = next
    }
}

@Composable
private fun JarvisFemaleAvatarScene(
    mode: Jarvis3DAvatarView.Mode,
    emotion: JarvisEmotionEngine.Emotion
) {
    val cyan = when (emotion) {
        JarvisEmotionEngine.Emotion.HAPPY -> Color(0xFF68F0B0)
        JarvisEmotionEngine.Emotion.SAD -> Color(0xFF80B8FF)
        JarvisEmotionEngine.Emotion.ANGRY -> Color(0xFFFF8A75)
        JarvisEmotionEngine.Emotion.FRUSTRATED -> Color(0xFFFFC078)
        JarvisEmotionEngine.Emotion.SURPRISED -> Color(0xFFFFE078)
        JarvisEmotionEngine.Emotion.AFFECTIONATE -> Color(0xFFFF91C8)
        JarvisEmotionEngine.Emotion.PLAYFUL -> Color(0xFFB69CFF)
        JarvisEmotionEngine.Emotion.SHY -> Color(0xFFFFB4D2)
        JarvisEmotionEngine.Emotion.LAUGHING -> Color(0xFFFFE078)
        JarvisEmotionEngine.Emotion.NEUTRAL -> Color(0xFF49E8FF)
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        SceneView(modifier = Modifier.fillMaxSize()) {
            rememberModelInstance(modelLoader, "models/casual-woman.glb")?.let { instance ->
                ModelNode(
                    modelInstance = instance,
                    scaleToUnits = 1.55f,
                    autoAnimate = true,
                    animationLoop = true
                )
            }
        }

        // Subtle HUD rings and scan lines frame the actual 3D human model.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val side = min(size.width, size.height)
            val radius = side * 0.43f
            val center = Offset(size.width / 2f, size.height / 2f)
            drawCircle(
                color = cyan.copy(alpha = if (mode == Jarvis3DAvatarView.Mode.LISTENING) 0.48f else 0.25f),
                radius = radius,
                center = center,
                style = Stroke(width = 1.4.dp.toPx())
            )
            drawArc(
                color = cyan.copy(alpha = 0.78f),
                startAngle = -90f,
                sweepAngle = when (mode) {
                    Jarvis3DAvatarView.Mode.THINKING -> 245f
                    Jarvis3DAvatarView.Mode.SPEAKING -> 305f
                    Jarvis3DAvatarView.Mode.LISTENING -> 180f
                    Jarvis3DAvatarView.Mode.IDLE -> 115f
                },
                useCenter = false,
                topLeft = Offset(center.x - radius, center.y - radius),
                size = androidx.compose.ui.geometry.Size(radius * 2f, radius * 2f),
                style = Stroke(width = 2.2.dp.toPx())
            )
            for (line in 1..16) {
                val y = size.height * line / 17f
                drawLine(
                    color = cyan.copy(alpha = 0.045f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 0.7.dp.toPx()
                )
            }
        }

        Column(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when (mode) {
                    Jarvis3DAvatarView.Mode.IDLE -> "JARVIS · STANDBY"
                    Jarvis3DAvatarView.Mode.LISTENING -> "JARVIS · LISTENING"
                    Jarvis3DAvatarView.Mode.THINKING -> "JARVIS · PROCESSING"
                    Jarvis3DAvatarView.Mode.SPEAKING -> "JARVIS · SPEAKING"
                } + " · " + emotion.label,
                color = cyan,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 2.sp
            )
            Text(
                text = "3D model: Casual Woman by vinish.dev · CC BY 4.0",
                color = Color(0xFF9DB1CC),
                fontSize = 8.sp
            )
        }
    }
}
