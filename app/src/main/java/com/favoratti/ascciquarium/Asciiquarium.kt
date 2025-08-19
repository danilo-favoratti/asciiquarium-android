@file:Suppress("MagicNumber")

package com.favoratti.ascciquarium

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.isActive
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

@OptIn(ExperimentalTextApi::class)
@Composable
fun Asciiquarium(
    modifier: Modifier = Modifier.fillMaxSize(),
    targetFps: Int = 60,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val widthPx = size.width.toFloat()
    val heightPx = size.height.toFloat()

    Box(
        modifier = modifier
            .background(Color.Black)
            .onSizeChanged { size = it },
        contentAlignment = Alignment.TopStart
    ) {
        val density = LocalDensity.current
        val fontSp = 16.sp
        val fontPx = with(density) { fontSp.toPx() }
        val textMeasurer = rememberTextMeasurer()

        // Measure the actual monospace glyph width (don’t assume = font size)
        val charW = remember(fontPx) {
            textMeasurer
                .measure(
                    AnnotatedString("~"),
                    style = TextStyle(fontFamily = FontFamily.Monospace, fontSize = fontSp, lineHeight = fontSp)
                )
                .size.width.toFloat()
                .coerceAtLeast(1f)
        }
        val lineHeightPx = fontPx
        val random = remember { Random(System.currentTimeMillis()) }

        // Sky cycle
        val skyColors = listOf(
            rgb(70, 130, 180),   // day
            rgb(255, 140, 0),    // evening
            rgb(25, 25, 112),    // night
            rgb(139, 0, 0)       // sunrise
        )
        var skyStep by remember { mutableStateOf(0) }
        var skyPhase by remember { mutableStateOf(0) }
        val steps = 100

        // y where sky ends and water begins
        var seaLevelY by remember { mutableStateOf(0f) }

        // Entities
        val fishList = remember { mutableStateListOf<Fish>() }
        val bubbleList = remember { mutableStateListOf<Bubble>() }
        val seaweedList = remember { mutableStateListOf<Seaweed>() }
        val waves = remember { mutableStateListOf<Wave>() }

        // ---------- Bootstrap with initial sea + wave positions, then spawn fish below waves ----------
        LaunchedEffect(widthPx, heightPx, charW) {
            if (widthPx <= 0f || heightPx <= 0f) return@LaunchedEffect

            // initial sea level (t=0)
            val amp = 5f
            val skyBase = 20f
            val skyBandHeight = skyBase + (sin(0.0).toFloat() * amp)
            seaLevelY = ((skyBandHeight * 4f) - 20f).roundToInt().toFloat()

            // Build waves to exactly fill screen width in columns
            val cols = colsForWidth(widthPx, charW)
            waves.clear()
            createWaves(waves, cols, random)

            // position waves: tight, one line below sea
            val centerWaveY0 = seaLevelY - 0.5f * lineHeightPx + lineHeightPx
            val waveOffset = 0.35f * lineHeightPx
            waves.getOrNull(0)?.y = centerWaveY0
            waves.getOrNull(1)?.y = centerWaveY0 - waveOffset
            waves.getOrNull(2)?.y = centerWaveY0 + waveOffset
            val bottomWaveY0 = listOfNotNull(
                waves.getOrNull(0)?.y, waves.getOrNull(1)?.y, waves.getOrNull(2)?.y
            ).maxOrNull() ?: centerWaveY0

            // underwater spawn band
            val minFishYSpawn = bottomWaveY0 + 0.7f * lineHeightPx
            val sandStripeH = 10f
            val sandStripes = 8
            val sandTop = heightPx - sandStripeH * sandStripes
            val maxFishYSpawn = (sandTop - lineHeightPx).coerceAtMost(heightPx - lineHeightPx)

            // Spawn entities
            if (fishList.isEmpty()) createFish(fishList, widthPx, minFishYSpawn, maxFishYSpawn, random)
            if (bubbleList.isEmpty()) createBubbles(bubbleList, widthPx, heightPx, random)
            if (seaweedList.isEmpty()) createSeaweed(seaweedList, widthPx, random) // 1–6 lines
        }

        // Rebuild wave strings when the number of columns changes (rotation/resize)
        val cols = colsForWidth(widthPx, charW)
        LaunchedEffect(cols) {
            if (cols <= 0) return@LaunchedEffect
            val densities = listOf(0.55f, 0.40f, 0.35f)
            repeat(3) { i ->
                if (waves.size <= i) waves += Wave("", 0f, 0f)
                waves[i].art = randomWaveString(cols, densities[i], random)
            }
        }

        // Animation loop
        LaunchedEffect(targetFps, widthPx, heightPx, charW) {
            if (targetFps <= 0) return@LaunchedEffect
            val frameNanos = 1_000_000_000L / targetFps
            while (isActive) {
                withFrameNanos { /* sync to frame */ }

                // Sky advance
                skyStep = (skyStep + 1) % (steps + 1)
                if (skyStep == 0) skyPhase = (skyPhase + 1) % skyColors.size

                val t = skyStep.toFloat() / steps
                val amp = 5f
                val skyBase = 20f
                val skyBandHeight = skyBase + (sin(t * 2f * PI).toFloat() * amp)

                // Move sea level (align to integer px to avoid seams)
                seaLevelY = ((skyBandHeight * 4f) - 20f).roundToInt().toFloat()

                // Waves: tight around center, one line down
                val centerWaveY = seaLevelY - 0.5f * lineHeightPx + lineHeightPx
                val waveOffset = 0.35f * lineHeightPx
                waves.getOrNull(0)?.y = centerWaveY
                waves.getOrNull(1)?.y = centerWaveY - waveOffset
                waves.getOrNull(2)?.y = centerWaveY + waveOffset
                val bottomWaveY = listOfNotNull(
                    waves.getOrNull(0)?.y, waves.getOrNull(1)?.y, waves.getOrNull(2)?.y
                ).maxOrNull() ?: centerWaveY

                // Move entities and keep fish below waves
                fishList.forEach { f ->
                    f.move(widthPx, charW)
                    val minUnderwaterY = bottomWaveY + 0.7f * lineHeightPx
                    if (f.y < minUnderwaterY) f.y = minUnderwaterY
                }
                bubbleList.forEach { b ->
                    b.move()
                    if (b.y <= centerWaveY) { // reset when reaching waves
                        b.y = heightPx
                        b.x = random.nextFloat() * widthPx
                        b.updateColor(heightPx)
                    }
                }
                seaweedList.forEach { it.move() }
                waves.forEach { it.move() }
            }
        }

        // Background (sky + sea + sand)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    val cw = this.size.width
                    val ch = this.size.height

                    val t = skyStep.toFloat() / steps
                    val startColor = skyColors[skyPhase]
                    val endColor = skyColors[(skyPhase + 1) % skyColors.size]
                    val skyColor = lerp(startColor, endColor, t)
                    val seaColor = rgb(8, 20, 48) // dark blue sea

                    val skyBottom = seaLevelY.coerceIn(0f, ch)
                    if (skyBottom > 0f) {
                        drawRect(color = skyColor, topLeft = Offset.Zero, size = Size(cw, skyBottom))
                    }
                    if (skyBottom < ch) {
                        drawRect(color = seaColor, topLeft = Offset(0f, skyBottom), size = Size(cw, ch - skyBottom))
                    }

                    // Sand
                    val sandStripeH = 10f
                    val sandStripes = 8
                    val sandTop = ch - sandStripeH * sandStripes
                    repeat(sandStripes) { i ->
                        val colorIntensity = 100 - (i * 10)
                        val blueIntensity = 50 + (i * 10)
                        drawRect(
                            color = rgb(colorIntensity, colorIntensity - 30, blueIntensity),
                            topLeft = Offset(0f, sandTop + i * sandStripeH),
                            size = Size(cw, sandStripeH)
                        )
                    }
                }
        ) {
            // Waves
            waves.forEach { wave ->
                AsciiEntity(text = wave.art, x = wave.x, y = wave.y, color = Color.Cyan, fontPx = fontPx)
            }
            // Fish
            fishList.forEach { fish ->
                AsciiEntity(text = fish.currentArt(), x = fish.x, y = fish.y, color = fish.color, fontPx = fontPx)
            }
            // Bubbles
            bubbleList.forEach { b ->
                AsciiEntity(text = b.char.toString(), x = b.x, y = b.y, color = b.color, fontPx = fontPx)
            }
            // Seaweed (anchor to bottom → draw upward)
            seaweedList.forEach { s ->
                val lines = lineCount(s.art)
                val seaweedHeightPx = lines * lineHeightPx
                val topY = (heightPx - s.bottomOffsetPx - seaweedHeightPx).coerceAtLeast(0f)
                AsciiEntity(text = s.art, x = s.x, y = topY, color = rgb(0, 120, 0), fontPx = fontPx, alignTopLeft = true)
            }
        }
    }
}

@Composable
private fun AsciiEntity(
    text: String,
    x: Float,
    y: Float,
    color: Color,
    fontPx: Float,
    alignTopLeft: Boolean = false
) {
    val density = LocalDensity.current
    val offset = IntOffset(x.roundToInt(), y.roundToInt())
    Text(
        text = text,
        color = color,
        style = TextStyle(
            fontFamily = FontFamily.Monospace,
            fontSize = with(density) { (fontPx).toSp() },
            lineHeight = with(density) { (fontPx).toSp() }
        ),
        softWrap = false,
        modifier = Modifier
            .offset { offset }
            .wrapContentSize(Alignment.TopStart.takeIf { alignTopLeft } ?: Alignment.CenterStart)
    )
}

/* ==================== Entities with SNAPSHOT STATE ==================== */

private class Fish(
    val originalArt: String,
    x: Float,
    y: Float,
    speedX: Float,
    color: Color
) {
    var x by mutableStateOf(x)
    var y by mutableStateOf(y)
    var speedX by mutableStateOf(speedX)
    var color by mutableStateOf(color)

    fun currentArt(): String = if (speedX < 0f) flipArt(originalArt) else originalArt
    fun move(width: Float, charW: Float) {
        x += speedX
        val w = textWidthGuess(originalArt, charW)
        if (speedX > 0 && x > width) x = -w
        if (speedX < 0 && x < -w) x = width
        if (Random.nextFloat() < 0.001f) speedX = -speedX
    }
}

private class Bubble(
    x: Float,
    y: Float,
    speedY: Float,
    color: Color,
    val char: Char
) {
    var x by mutableStateOf(x)
    var y by mutableStateOf(y)
    var speedY by mutableStateOf(speedY)
    var color by mutableStateOf(color)
    fun move() { y -= speedY }
    fun updateColor(screenH: Float) {
        val depth = ((y / screenH) * 8f).toInt().coerceIn(0, 7)
        color = bubbleBlue(depth)
    }
}

private class Seaweed(
    art: String,
    x: Float,
    val bottomOffsetPx: Float
) {
    var art by mutableStateOf(art)
    var x by mutableStateOf(x)
    private var lastTick = 0L
    fun move() {
        val now = System.currentTimeMillis()
        if (now - lastTick > 500) {
            art = art.map {
                when (it) {
                    '(' -> if (Random.nextBoolean()) '(' else ')'
                    ')' -> if (Random.nextBoolean()) ')' else '('
                    else -> it
                }
            }.joinToString("")
            lastTick = now
        }
    }
}

private class Wave(
    art: String,
    x: Float,
    y: Float
) {
    var art by mutableStateOf(art)
    var x by mutableStateOf(x)
    var y by mutableStateOf(y)

    fun move() {
        val arr = art.toCharArray()
        if (arr.isNotEmpty()) {
            val idx = Random.nextInt(arr.size)
            arr[idx] = if (arr[idx] == ' ') '~' else ' '
        }
        art = String(arr)
    }
}

/* ==================== Creators & Utils ==================== */

private fun createFish(
    target: MutableList<Fish>,
    width: Float,
    minY: Float,
    maxY: Float,
    rnd: Random
) {
    val fishArts = defaultFishArts()
    val count = 15
    val safeMinY = minY.coerceAtLeast(0f)
    val safeMaxY = maxY.coerceAtLeast(safeMinY + 1f)
    repeat(count) {
        val art = fishArts.random(rnd)
        val x = rnd.nextFloat() * width
        val y = rnd.nextFloat() * (safeMaxY - safeMinY) + safeMinY
        val speed = (0.6f + rnd.nextFloat() * 1.2f) * if (rnd.nextBoolean()) 1f else -1f
        val color = randomFishColor(rnd)
        target += Fish(art, x, y, speed, color)
    }
}

private fun createBubbles(
    target: MutableList<Bubble>,
    width: Float,
    height: Float,
    rnd: Random
) {
    val chars = charArrayOf('o', 'O', '.', 'º')
    repeat(40) {
        val x = rnd.nextFloat() * width
        val y = rnd.nextFloat() * height
        val speedY = (0.6f + rnd.nextFloat())
        val c = chars.random(rnd)
        target += Bubble(x, y, speedY, bubbleBlue(((y / height) * 8f).toInt().coerceIn(0, 7)), c)
    }
}

private fun createSeaweed(
    target: MutableList<Seaweed>,
    width: Float,
    rnd: Random
) {
    repeat(25) {
        val h = rnd.nextInt(1, 7) // 1..6 lines tall
        val art = buildString {
            repeat(h) { i ->
                append(if (i % 2 == 0) '(' else ')')
                if (i != h - 1) append('\n')
            }
        }
        val x = rnd.nextFloat() * width
        val bottom = 10f + rnd.nextFloat() * 30f
        target += Seaweed(art, x, bottom)
    }
}

private fun createWaves(
    target: MutableList<Wave>,
    cols: Int,
    rnd: Random
) {
    target.clear()
    target += Wave(randomWaveString(cols, 0.55f, rnd), 0f, 0f) // center, denser
    target += Wave(randomWaveString(cols, 0.40f, rnd), 0f, 0f) // top
    target += Wave(randomWaveString(cols, 0.35f, rnd), 0f, 0f) // bottom
}

private fun randomWaveString(cols: Int, density: Float, rnd: Random): String {
    val arr = CharArray(cols.coerceAtLeast(1)) { if (rnd.nextFloat() < density) '~' else ' ' }
    return String(arr)
}

private fun colsForWidth(widthPx: Float, charW: Float): Int =
    ceil(widthPx / charW).toInt().coerceAtLeast(1)

private fun flipArt(art: String): String =
    art.lines().joinToString("\n") { line ->
        line.reversed()
            .replace("\\", "TEMP_BACKSLASH")
            .replace("/", "\\")
            .replace("TEMP_BACKSLASH", "/")
            .replace("<", "TEMP_LT")
            .replace(">", "<")
            .replace("TEMP_LT", ">")
            .replace("(", "TEMP_OP")
            .replace(")", "(")
            .replace("TEMP_OP", ")")
    }

private fun textWidthGuess(art: String, charW: Float): Float =
    (art.lines().maxOfOrNull { it.length } ?: 1).toFloat() * charW

private fun randomFishColor(r: Random) = listOf(
    rgb(255, 69, 0), rgb(255, 215, 0), rgb(50, 205, 50), rgb(30, 144, 255),
    rgb(148, 0, 211), rgb(255, 20, 147), rgb(255, 165, 0), rgb(0, 255, 255)
).random(r)

private fun bubbleBlue(depth: Int): Color {
    val shades = listOf(
        rgb(200, 200, 255), rgb(180, 180, 240), rgb(160, 160, 230), rgb(140, 140, 220),
        rgb(120, 120, 210), rgb(100, 100, 200), rgb(80, 80, 190), rgb(60, 60, 180)
    )
    return shades[depth.coerceIn(0, shades.lastIndex)]
}

private fun rgb(r: Int, g: Int, b: Int) = Color(r, g, b)
private fun lerp(a: Color, b: Color, t: Float) =
    Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, 1f)

private fun lineCount(art: String): Int = art.trimEnd('\n').lines().size

/* Sample fish set */
private fun defaultFishArts(): List<String> = listOf(
    "><(((('>", "><((('>", "><('>", "><>", ">===='>", ">+++'>", "><(((º>", "><{{{*>",
    "~~~><{{{º>", "><((º>", "><>>>º>", "><^)))º>", "><((((*>", "><((((+>", "><((((•>",
    "><•)))•>", "><+++'>", "><(((*>", "><(((°>", "><(((>", ">><(((º>", "><((((º>",
    "><)))'>", ">>>(((('>", "><|||*>", "><{{{(°>", "><{{{'°>", "><(())'>", "><((((o>", "><))))º>"
)
