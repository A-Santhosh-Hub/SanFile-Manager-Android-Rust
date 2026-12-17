package sanstudio.sanfile.com.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import sanstudio.sanfile.com.data.GpuTelemetry
import sanstudio.sanfile.com.ui.theme.SanAmber
import sanstudio.sanfile.com.ui.theme.SanBlue

enum class PhotoFilterMode(val label: String, val modeId: Int) {
    ORIGINAL("Original", 0),
    VIVID("Vivid", 1),
    MONO("Mono", 2),
    WARM("Warm", 3),
    COOL("Cool", 4)
}

/**
 * HLSL-equivalent AGSL fragment shader executed natively on Android 13+ GPUs (Adreno/Mali)
 * with zero extra APK dependencies or startup overhead.
 */
private const val STORAGE_WAVE_AGSL = """
uniform float2 iResolution;
uniform float iTime;
uniform float iFill;

half4 main(float2 fragCoord) {
    float2 uv = fragCoord / max(iResolution, float2(1.0));
    float wave = sin(uv.x * 8.0 + iTime * 2.2) * 0.035 + cos(uv.x * 13.0 - iTime * 1.6) * 0.02;
    float filled = step(uv.x, clamp(iFill + wave, 0.0, 1.0));

    half3 goldA = half3(0.95, 0.70, 0.05);
    half3 goldB = half3(0.85, 0.45, 0.02);
    half3 bgA   = half3(0.11, 0.14, 0.21);
    half3 bgB   = half3(0.16, 0.21, 0.30);

    float shimmer = 0.5 + 0.5 * sin(uv.x * 6.0 - iTime * 2.5 + uv.y * 3.0);
    half3 activeCol = mix(goldA, goldB, half(shimmer));
    half3 idleCol   = mix(bgA, bgB, half(uv.y));
    half3 col = mix(idleCol, activeCol, half(filled));
    return half4(col, 1.0);
}
"""

private const val PHOTO_FILTER_AGSL = """
uniform shader inputShader;
uniform int iMode;

half4 main(float2 fragCoord) {
    half4 c = inputShader.eval(fragCoord);
    if (iMode == 1) {
        // Vivid saturation + contrast boost
        half luma = dot(c.rgb, half3(0.299, 0.587, 0.114));
        half3 sat = mix(half3(luma), c.rgb, half(1.38));
        half3 con = clamp((sat - 0.5) * 1.12 + 0.5, 0.0, 1.0);
        return half4(con, c.a);
    } else if (iMode == 2) {
        // Crisp monochrome
        half luma = dot(c.rgb, half3(0.299, 0.587, 0.114));
        return half4(half3(luma), c.a);
    } else if (iMode == 3) {
        // Warm film tone
        return half4(clamp(c.r * 1.10, 0.0, 1.0), c.g, clamp(c.b * 0.86, 0.0, 1.0), c.a);
    } else if (iMode == 4) {
        // Cool crisp tone
        return half4(clamp(c.r * 0.88, 0.0, 1.0), c.g, clamp(c.b * 1.12, 0.0, 1.0), c.a);
    }
    return c;
}
"""

@Composable
fun GpuStorageWaveBanner(
    fillRatio: Float,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "gpu_wave")
    val timeSec by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 62.8318f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 20_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "gpu_time"
    )

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        val shader = remember { RuntimeShader(STORAGE_WAVE_AGSL) }
        var widthPx by remember { mutableFloatStateOf(1f) }
        var heightPx by remember { mutableFloatStateOf(1f) }

        Canvas(
            modifier = modifier.onSizeChanged {
                widthPx = it.width.toFloat().coerceAtLeast(1f)
                heightPx = it.height.toFloat().coerceAtLeast(1f)
            }
        ) {
            shader.setFloatUniform("iResolution", widthPx, heightPx)
            shader.setFloatUniform("iTime", timeSec)
            shader.setFloatUniform("iFill", fillRatio.coerceIn(0f, 1f))
            drawRect(brush = ShaderBrush(shader))
        }
    } else {
        Box(
            modifier = modifier.background(
                Brush.horizontalGradient(listOf(SanAmber, SanBlue))
            )
        ) {
            Box(Modifier.fillMaxSize())
        }
    }
}

fun Modifier.gpuPhotoFilter(mode: PhotoFilterMode): Modifier {
    if (mode == PhotoFilterMode.ORIGINAL || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return this
    }
    return this.graphicsLayer {
        val shader = RuntimeShader(PHOTO_FILTER_AGSL)
        shader.setIntUniform("iMode", mode.modeId)
        renderEffect = RenderEffect.createRuntimeShaderEffect(shader, "inputShader").asComposeRenderEffect()
    }
}

/**
 * Renders the animated AGSL wave combined with the 64-bin storage density spectrum
 * produced by Rust's OpenGL ES 3.1 compute shader (`glDispatchCompute`).
 */
@Composable
fun GpuComputeHeatmapBanner(
    gpu: GpuTelemetry,
    fillRatio: Float,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        GpuStorageWaveBanner(fillRatio = fillRatio, modifier = Modifier.fillMaxSize())
        val bins = gpu.gpuHeatmap
        if (bins.isNotEmpty()) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val count = bins.size.coerceAtMost(64)
                val barW = size.width / count.toFloat()
                for (i in 0 until count) {
                    val norm = (bins[i].coerceIn(0, 255) / 255f)
                    if (norm > 0.03f) {
                        val h = (size.height * (0.25f + 0.72f * norm)).coerceAtMost(size.height)
                        drawRect(
                            color = Color.White.copy(alpha = 0.16f + 0.28f * norm),
                            topLeft = Offset(i * barW + 0.5f, size.height - h),
                            size = Size((barW - 1.2f).coerceAtLeast(1f), h)
                        )
                    }
                }
            }
        }
    }
}
