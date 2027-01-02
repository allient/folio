package com.allient.folio.home

import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.unit.IntSize
import android.graphics.RenderEffect as PlatformEffect

internal actual fun glassEffect(size: IntSize, blur: Float, bend: Float): RenderEffect? = when {
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S || size.width <= 0 || size.height <= 0 -> null
    Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU -> PlatformEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP).asComposeRenderEffect()
    else -> bent(size, blur, bend)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun bent(size: IntSize, blur: Float, bend: Float): RenderEffect {
    val lens = RuntimeShader(LENS).apply { setFloatUniform("size", size.width.toFloat(), size.height.toFloat()); setFloatUniform("bend", bend) }
    return PlatformEffect.createRuntimeShaderEffect(lens, "page").let { outer ->
        PlatformEffect.createChainEffect(outer, PlatformEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)).asComposeRenderEffect()
    }
}

/** A pill of glass: flat in the middle, round at its edge, where it shows what lies further in. One look at the page for each pixel. */
private const val LENS = """
uniform shader page;
uniform float2 size;
uniform float bend;
half4 main(float2 at) {
    float r = size.y * 0.5;
    float2 from = float2(at.x - clamp(at.x, r, size.x - r), at.y - r);
    float far = max(length(from), 0.001);
    float rim = clamp(1.0 - (r - far) / bend, 0.0, 1.0);
    float pull = bend * (1.0 - sqrt(max(1.0 - rim * rim, 0.0)));
    half4 c = page.eval(at - from / far * pull);
    half grey = dot(c.rgb, half3(0.299, 0.587, 0.114));
    return half4(clamp(mix(half3(grey), c.rgb, 1.5), 0.0, 1.0), c.a);
}
"""
