package com.zyro.vpn.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import kotlin.math.sin
import kotlin.random.Random

private const val N = 36

private class Flakes {
    val x = FloatArray(N) { Random.nextFloat() }
    val y = FloatArray(N) { Random.nextFloat() }
    val r = FloatArray(N) { 1.5f + Random.nextFloat() * 2.5f }
    val v = FloatArray(N) { 0.03f + Random.nextFloat() * 0.05f }
    val ph = FloatArray(N) { Random.nextFloat() * 6.28f }
}

/** Light snowfall: 36 circles, one draw pass per frame, no recomposition (the tick is read in the draw phase). */
@Composable
fun SnowBackground(color: Color, modifier: Modifier = Modifier) {
    val f = remember { Flakes() }
    var tick by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            withFrameNanos { t ->
                if (last != 0L) {
                    val dt = ((t - last) / 1e9f).coerceAtMost(0.05f)
                    for (i in 0 until N) {
                        f.y[i] += f.v[i] * dt; f.ph[i] += dt
                        if (f.y[i] > 1.05f) { f.y[i] = -0.05f; f.x[i] = Random.nextFloat() }
                    }
                    tick = t
                }
                last = t
            }
        }
    }
    Canvas(modifier.fillMaxSize()) {
        if (tick < 0) return@Canvas
        val d = density
        for (i in 0 until N) {
            val px = (f.x[i] + sin(f.ph[i]) * 0.012f) * size.width
            drawCircle(color.copy(alpha = 0.35f + f.r[i] * 0.08f), f.r[i] * d, Offset(px, f.y[i] * size.height))
        }
    }
}
