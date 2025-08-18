@file:Suppress("MemberVisibilityCanBePrivate")

package com.favoratti.ascciquarium

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Asciiquarium (Android/Compose)
 *
 * Inspired by the original Perl "Asciiquarium" by Kirk Baucom (GPL, 2003),
 * with additional sprites/ideas historically contributed by Joan Stark
 * and Claudio Matsuoka (Android live wallpaper).
 *
 * This Kotlin/Compose version is a ground-up reimplementation for Android.
 * Keep the ASCII art and GPL spirit alive ❤️
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize(), color = Color(0xFF0b1f2a)) {
                    AquariumScreen()
                }
            }
        }
    }
}

@Composable
fun AquariumScreen(
    cols: Int = 100,     // width in characters
    rows: Int = 34,      // height in characters
    targetFps: Int = 12  // ~12 FPS is comfy for ASCII
) {
    // World state
    val world = remember { World(cols, rows) }

    var paused by remember { mutableStateOf(false) }
    var frame by remember { mutableStateOf(world.render()) }

    // Main loop
    LaunchedEffect(targetFps, paused) {
        val frameMillis = 1000L / targetFps
        while (true) {
            if (!paused) {
                world.tick()
                frame = world.render()
            }
            delay(frameMillis)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF001018))
            .clickable { paused = !paused }
            .padding(12.dp),
        contentAlignment = Alignment.TopStart
    ) {
        MonospaceAscii(
            text = frame,
            fontSizeSp = 12f,
            textColor = Color(0xFFBEE3F8)
        )
    }
}

/** Renders a List<String> of ASCII lines with a tight monospaced layout. */
@Composable
fun MonospaceAscii(
    text: List<String>,
    fontSizeSp: Float,
    textColor: Color = Color.White
) {
    // One AnnotatedString is more efficient than many Text composables.
    val content: AnnotatedString = remember(text) {
        buildAnnotatedString {
            text.forEachIndexed { i, line ->
                append(line)
                if (i < text.lastIndex) append("\n")
            }
        }
    }
    androidx.compose.material3.Text(
        text = content,
        color = textColor,
        fontSize = fontSizeSp.sp,
        fontFamily = FontFamily.Monospace,
        lineHeight = fontSizeSp.sp, // single-space lines
        modifier = Modifier.fillMaxWidth(),
        style = MaterialTheme.typography.bodyMedium.copy(
            platformStyle = PlatformTextStyle(includeFontPadding = false),
            lineHeightStyle = LineHeightStyle(
                alignment = LineHeightStyle.Alignment.Center,
                trim = LineHeightStyle.Trim.Both
            )
        )
    )
}

/* ------------------------------- Engine ---------------------------------- */

data class Vec2(var x: Float, var y: Float)
data class Size(val w: Int, val h: Int)

/** One drawable/animatable thing. */
class Entity(
    val name: String,
    val frames: List<List<String>>, // animation frames (each frame = list of lines)
    var pos: Vec2,
    var vel: Vec2 = Vec2(0f, 0f),
    var z: Int = 10,
    val transparent: Char = ' ',
    val frameAdvanceTicks: Int = 4,
    val dieOffscreen: Boolean = true,
    val onDeath: ((World, Entity) -> Unit)? = null,
    val physical: Boolean = true,  // for simple collisions
) {
    private var tickCount = 0
    private var frameIndex = 0
    val size: Size by lazy { measure(frames[0]) }

    fun current(): List<String> = frames[frameIndex]

    fun tick(world: World) {
        // simple animation
        tickCount++
        if (frameAdvanceTicks > 0 && tickCount % frameAdvanceTicks == 0) {
            frameIndex = (frameIndex + 1) % frames.size
        }

        // move
        pos.x += vel.x
        pos.y += vel.y

        // bubble-vs-waterline: kill when touches top waves
        if (name.startsWith("bubble")) {
            if (pos.y <= world.firstWaterlineY()) {
                world.kill(this)
            }
        }

        // die offscreen?
        if (dieOffscreen) {
            if (pos.x > world.cols + size.w || pos.x < -size.w ||
                pos.y > world.rows + size.h || pos.y < -size.h
            ) {
                world.kill(this)
            }
        }
    }

    fun drawOnto(buffer: Array<CharArray>, clamp: Boolean = true) {
        val lines = current()
        val baseX = floor(pos.x).toInt()
        val baseY = floor(pos.y).toInt()
        for (dy in lines.indices) {
            val rowChars = lines[dy]
            val y = baseY + dy
            if (y !in buffer.indices) continue
            val bufRow = buffer[y]
            for (dx in rowChars.indices) {
                val x = baseX + dx
                if (x !in 0 until bufRow.size) continue
                val ch = rowChars[dx]
                if (ch != transparent) bufRow[x] = ch
            }
        }
    }

    private fun measure(frame: List<String>): Size {
        var w = 0
        var h = frame.size
        frame.forEach { w = max(w, it.length) }
        return Size(w, h)
    }
}

/** Owns and updates entities; also handles simple spawning logic. */
class World(val cols: Int, val rows: Int) {
    // Depth ranges roughly match the Perl original
    private val depth = mapOf(
        "guiText" to 0, "gui" to 1,
        "shark" to 2,
        "fish_start" to 3, "fish_end" to 20,
        "seaweed" to 21, "castle" to 22,
        // waterlines layered near top (smaller z draws first)
        "water_line3" to 2, "water_gap3" to 3,
        "water_line2" to 4, "water_gap2" to 5,
        "water_line1" to 6, "water_gap1" to 7,
        "water_line0" to 8, "water_gap0" to 9,
    )

    private val ents = mutableStateListOf<Entity>()
    private val toKill = mutableListOf<Entity>()
    private val rng get() = Random

    private var ticks = 0
    private var lastRandomSpawn = -999

    init {
        addEnvironment()
        addCastle()
        addAllSeaweed()
        addAllFish()
        // start with one “random big thing”
        randomObject()
    }

    fun tick() {
        ticks++

        // fish occasionally emit bubbles
        ents.filter { it.name.startsWith("fish") && rng.nextInt(100) > 97 }
            .forEach { addBubble(it) }

        // step all entities
        ents.toList().forEach { it.tick(this) }

        // very light “collision”: shark teeth vs tiny fish
        val teeth = ents.filter { it.name == "teeth" }
        val smallFish = ents.filter { it.name.startsWith("fish") && it.frames[0].size <= 5 }
        teeth.forEach { t ->
            smallFish.forEach { f ->
                if (overlaps(t, f)) {
                    addSplat(floor(f.pos.x).toInt(), floor(f.pos.y).toInt(), f.z)
                    kill(f)
                }
            }
        }

        // cull dead
        if (toKill.isNotEmpty()) {
            val dead = toKill.toList()
            toKill.clear()
            dead.forEach { victim ->
                ents.remove(victim)
                victim.onDeath?.invoke(this, victim)
            }
        }

        // occasionally spawn a new random large entity
        if (ticks - lastRandomSpawn > 240) { // ~20s at 12fps
            randomObject()
        }
    }

    fun render(): List<String> {
        // background
        val grid = Array(rows) { CharArray(cols) { ' ' } }

        // draw in z-order
        ents.sortedBy { it.z }.forEach { it.drawOnto(grid) }

        // convert to lines, trimming to width
        return grid.map { String(it) }
    }

    fun kill(e: Entity) {
        toKill += e
    }

    fun firstWaterlineY(): Int = 5 // matches environment placement

    /* ------------------------ Spawning helpers ------------------------ */

    private fun addEnvironment() {
        val segments = listOf(
            "~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~~",
            "^^^^ ^^^  ^^^   ^^^    ^^^^      ",
            "^^^^      ^^^^     ^^^    ^^     ",
            "^^      ^^^^      ^^^    ^^^^^^  "
        )

        // tile to screen width
        fun tiled(s: String) = buildString {
            val rep = cols / s.length + 2
            repeat(rep) { append(s) }
        }.take(cols)

        segments.forEachIndexed { i, seg ->
            ents += Entity(
                name = "water$i",
                frames = listOf(listOf(tiled(seg))),
                pos = Vec2(0f, (i + 5).toFloat()),
                z = depth["water_line$i"] ?: 8,
                dieOffscreen = false,
                physical = false
            )
        }
    }

    private fun addCastle() {
        val art = listOf(
            "               T~~",
            "               |",
            "              /^\\",
            "             /   \\",
            " _   _   _  /     \\  _   _   _",
            "[ ]_[ ]_[ ]/ _   _ \\[ ]_[ ]_[ ]",
            "|_=__-_ =_|_[ ]_[ ]_|_=-___-__|",
            " | _- =  | =_ = _    |= _=   |",
            " |= -[]  |- = _ =    |_-=_[] |",
            " | =_    |= - ___    | =_ =  |",
            " |=  []- |-  /| |\\   |=_ =[] |",
            " |- =_   | =| | | |  |- = -  |",
            " |_______|__|_|_|_|__|_______|"
        )
        val y = (rows - art.size - 1).coerceAtLeast(0)
        val x = (cols - art.maxOf { it.length } - 1).coerceAtLeast(0)
        ents += Entity(
            name = "castle",
            frames = listOf(art),
            pos = Vec2(x.toFloat(), y.toFloat()),
            z = depth["castle"] ?: 22,
            dieOffscreen = false,
            physical = false
        )
    }

    private fun addAllSeaweed() {
        val count = max(1, cols / 15)
        repeat(count) { addSeaweed() }
    }

    private fun addSeaweed() {
        val height = rng.nextInt(3, 7)
        val left = MutableList(height) { "(" }
        val right = MutableList(height) { " )" }
        val lines = buildList {
            for (i in 0 until height) add(if (i % 2 == 0) left[i] else right[i])
        }
        val x = rng.nextInt(1, max(2, cols - 2))
        val y = rows - height - 1
        ents += Entity(
            name = "seaweed${rng.nextInt()}",
            frames = listOf(lines),
            pos = Vec2(x.toFloat(), y.toFloat()),
            z = depth["seaweed"] ?: 21,
            frameAdvanceTicks = 0,
            dieOffscreen = false,
            physical = false
        )
    }

    private fun addAllFish() {
        // Estimate fish count from underwater area (excluding top UI/waves)
        val waterRows = rows - 9
        val screenSize = max(1, waterRows * cols)
        val fishCount = max(3, screenSize / 350)
        repeat(fishCount) { addFish() }
    }

    private fun addFish() {
        val (framesLeft, framesRight) = FishSprites.randomSmall()
        val rightward = rng.nextBoolean()
        val frames = if (rightward) framesRight else framesLeft
        val speed = if (rightward) rng.nextDouble(0.25, 2.25) else -rng.nextDouble(0.25, 2.25)
        val depthZ = rng.nextInt(depth["fish_start"]!!, depth["fish_end"]!! + 1)

        val sample = frames[0]
        val w = sample.maxOf { it.length }
        val h = sample.size

        val startY = rng.nextInt(9, max(10, rows - h - 1)).toFloat()
        val startX = if (rightward) -w.toFloat() else cols.toFloat()

        ents += Entity(
            name = "fish${rng.nextInt()}",
            frames = frames,
            pos = Vec2(startX, startY),
            vel = Vec2(speed.toFloat(), 0f),
            z = depthZ,
            onDeath = { wld, _ -> wld.addFish() },
            frameAdvanceTicks = 6
        )
    }

    private fun addBubble(from: Entity) {
        val f = from.frames[0]
        val fh = f.size
        val fw = f.maxOf { it.length }
        val movingRight = from.vel.x > 0
        val bx = if (movingRight) from.pos.x + fw else from.pos.x - 1
        val by = from.pos.y + floor(fh / 2f)

        ents += Entity(
            name = "bubble${rng.nextInt()}",
            frames = listOf(listOf("."), listOf("o"), listOf("O"), listOf("O"), listOf("O")),
            pos = Vec2(bx, by),
            vel = Vec2(0f, -0.8f),
            z = (from.z - 1).coerceAtLeast(0),
            frameAdvanceTicks = 3
        )
    }

    private fun addSplat(x: Int, y: Int, z: Int) {
        val frames = listOf(
            listOf("", "   .", "  ***", "   '"),
            listOf("", " \",*;`", " \"*,**", " *\"'~'"),
            listOf("  , ,", " \" \",\"'", " *\" *'\"", "  \" ; ."),
            listOf("* ' , ' `", "' ` * . '", " ' `' \",'", "* ' \" * .", "\" * ', '")
        )
        ents += Entity(
            name = "splat",
            frames = frames,
            pos = Vec2((x - 4).toFloat(), (y - 2).toFloat()),
            z = (z - 2).coerceAtLeast(0),
            frameAdvanceTicks = 3,
            dieOffscreen = true,
            onDeath = null,
            physical = false
        )
    }

    private fun addShark() {
        val (left, right, teethOffsetLeft, teethOffsetRight) = SharkSprites.sprite()
        val rightward = rng.nextBoolean()
        val frames = if (rightward) right else left
        val speed = if (rightward) -2f else 2f
        val h = frames[0].size
        val y = rng.nextInt(9, max(10, rows - (h + 1))).toFloat()
        val x = if (rightward) cols - 2f else -53f

        // Teeth entity for collision
        val teethPos = if (rightward) {
            Vec2(x + teethOffsetRight.first, y + teethOffsetRight.second)
        } else {
            Vec2(x + teethOffsetLeft.first, y + teethOffsetLeft.second)
        }
        ents += Entity(
            name = "teeth",
            frames = listOf(listOf("*")),
            pos = teethPos,
            vel = Vec2(speed, 0f),
            z = (depth["shark"] ?: 2) + 1
        )

        ents += Entity(
            name = "shark",
            frames = frames,
            pos = Vec2(x, y),
            vel = Vec2(speed, 0f),
            z = depth["shark"] ?: 2,
            onDeath = { wld, _ ->
                // remove stray teeth
                wld.ents.filter { it.name == "teeth" }.forEach { wld.kill(it) }
                wld.randomObject()
            },
            frameAdvanceTicks = 2
        )
    }

    private fun addShip() {
        val (left, right) = ShipSprites.sprite()
        val rightward = rng.nextBoolean()
        val frames = if (rightward) right else left
        val speed = if (rightward) -1f else 1f
        val y = 0f
        val x = if (rightward) cols - 2f else -24f
        ents += Entity(
            name = "ship",
            frames = frames,
            pos = Vec2(x, y),
            vel = Vec2(speed, 0f),
            z = depth["water_gap1"] ?: 7,
            onDeath = { wld, _ -> wld.randomObject() },
            frameAdvanceTicks = 0
        )
    }

    private fun addWhale() {
        val (left, right) = WhaleSprites.sprite()
        val rightward = rng.nextBoolean()
        val frames = if (rightward) right else left
        val speed = if (rightward) -1f else 1f
        val y = 1f
        val x = if (rightward) cols - 2f else -18f
        ents += Entity(
            name = "whale",
            frames = frames,
            pos = Vec2(x, y),
            vel = Vec2(speed, 0f),
            z = depth["water_gap2"] ?: 5,
            onDeath = { wld, _ -> wld.randomObject() },
            frameAdvanceTicks = 3
        )
    }

    private fun addBigFish() {
        val (left, right) = BigFishSprites.random()
        val rightward = rng.nextBoolean()
        val frames = if (rightward) right else left
        val speed = if (rightward) -2.5f else 2.5f
        val h = frames[0].size
        val y = rng.nextInt(9, max(10, rows - (h + 1))).toFloat()
        val x = if (rightward) cols - 1f else -34f
        ents += Entity(
            name = "bigfish",
            frames = frames,
            pos = Vec2(x, y),
            vel = Vec2(speed, 0f),
            z = depth["shark"] ?: 2,
            onDeath = { wld, _ -> wld.randomObject() },
            frameAdvanceTicks = 3
        )
    }

    private fun randomObject() {
        lastRandomSpawn = ticks
        when (rng.nextInt(4)) {
            0 -> addShip()
            1 -> addWhale()
            2 -> addBigFish()
            else -> addShark()
        }
    }

    /* ---------------------------- Utilities ---------------------------- */

    private fun overlaps(a: Entity, b: Entity): Boolean {
        val ax1 = floor(a.pos.x).toInt()
        val ay1 = floor(a.pos.y).toInt()
        val ax2 = ax1 + a.size.w - 1
        val ay2 = ay1 + a.size.h - 1

        val bx1 = floor(b.pos.x).toInt()
        val by1 = floor(b.pos.y).toInt()
        val bx2 = bx1 + b.size.w - 1
        val by2 = by1 + b.size.h - 1

        return ax1 <= bx2 && ax2 >= bx1 && ay1 <= by2 && ay2 >= by1
    }
}

/* ------------------------------- Sprites --------------------------------- */

object FishSprites {
    // Each pair = (left-moving frames, right-moving frames). Keep them small.
    private val classic1 = Pair(
        listOf(
            listOf(
                "      \\",
                "  ,../...",
                " /       '\\  /",
                "< '  )     =<",
                " \\ \\      /  \\",
                "  `'\\'\"'\"'"
            ),
        ),
        listOf(
            listOf(
                "       /",
                "  ...\\..,",
                "\\  /'       \\",
                " >=     (  ' >",
                "/  \\      / /",
                "    \"'\"'/'/'"
            )
        )
    )

    private val chevron = Pair(
        listOf(
            listOf("  /", " /- -\\ /", "<o)   =<", " \\___/ \\", "  \\")
        ),
        listOf(
            listOf("    \\", "\\ /- -\\", ">=   (o>", "/ \\___/", "    /")
        )
    )

    fun randomSmall(): Pair<List<List<String>>, List<List<String>>> {
        return listOf(classic1, chevron).random()
    }
}

object BigFishSprites {
    private val big1 = Pair(
        listOf(
            listOf(
                " ______",
                "`\"\"-.  `````-----.....__",
                "     `.  .      .       `-.",
                "       :     .     .       `.",
                " ,?????:   .    .          _ :",
                ": `.???:                  (@) `._",
                " `. `..'     .     =`-.       .__)",
                "   ;     .        =  ~  :     .-\"",
                " .' .'`.   .    .  =.-'  `._ .'",
                ": .'???:               .   .'",
                " '???.'  .    .     .   .-'",
                "   .'____....----''.'=.'",
                "   \"\"?????????????.'.'",
                "               ''\"'`"
            )
        ),
        listOf(
            listOf(
                "                           ______",
                "          __.....-----'''''  .-\"\"'",
                "       .-'       .      .  .'",
                "     .'       .     .     :",
                "    : _          .    .   :?????,",
                " _.' (@)                  :???.' :",
                "(__.       .-'=     .     `..' .'",
                " \"-.     :  ~  =        .     ;",
                "   `. _.'  `-.=  .    .   .'`. `.",
                "     `.   .               :???`. :",
                "       `-.   .     .    .  `.???`",
                "          `.=`.``----....____`.",
                "            `.`.?????????????\"\"",
                "              '`\"``"
            )
        )
    )

    private val big2 = Pair(
        listOf(
            listOf(
                "                _ _ _",
                "             .='\\ \\ \\`\"=,",
                "           .'\\ \\ \\ \\ \\ \\ \\",
                "\\'=._?????/ \\ \\ \\_\\_\\_\\_\\_\\",
                "\\'=._'.??/\\ \\,-\"`- _ - _ - '-.",
                "  \\`=._\\|'.\\/- _ - _ - _ - _- \\",
                "  ;\"= ._\\=./_ -_ -_ {`\"=_    @ \\",
                "   ;=\"_-_=- _ -  _ - {\"=_\"-     \\",
                "   ;_=_--_.,          {_.='   .-/",
                "  ;.=\"` / ';\\        _.     _.-`",
                "  /_.='/ \\\\/ /;._ _ _{.-;`/\"`",
                "/._=_.'???'/ / / / /{.= /",
                "/.=' ??????`'./_/_.=`{_/"
            )
        ),
        listOf(
            listOf(
                "            _ _ _",
                "        ,=\"`/ / /'=.",
                "       / / / / / / /'.",
                "      /_/_/_/_/_/ / / \\?????_.='/'",
                "   .-' - _ - _ -`\"-,/ /\\??.'_.='/'",
                "  / -_ - _ - _ - _ -\\/.\"|/_.=`/",
                " / @    _=\"`\\} _- _- _\\\\.=/. =\";",
                "/     -\"_=\"\\} - _  - _ -=_-_\"=;",
                "\\-.   '=._\\}          ,._--_=_;",
                " `-._     ._        /;' \\ `\"=.;",
                "     \"\\`;-.\\}_ _ _.;\\ \\\\/ \\\\'=._\\",
                "        \\ =.\\}\\ \\ \\ \\ \\'???'._=_.\\",
                "         \\_\\`=._\\_\\.'`???????'=.\\"
            )
        )
    )

    fun random() = listOf(big1, big2).random()
}

object SharkSprites {
    fun sprite(): Quad<List<List<String>>, List<List<String>>, Pair<Float, Float>, Pair<Float, Float>> {
        val left = listOf(
            listOf(
                "                              __",
                "                             ( `\\",
                "  ,??????????????????????????)   `\\",
                ";' `.????????????????????????(     `\\__",
                " ;   `.?????????????__..---''          `~~~~-._",
                "  `.   `.____...--''                       (b  `--._",
                "    >                     _.-'      .((      ._     )",
                "  .`.-`--...__         .-'     -.___.....-(|/|/|/|/'",
                " ;.'?????????`. ...----`.___.',,,_______......---'",
                " '???????????'-'"
            )
        )
        val right = listOf(
            listOf(
                "                     __",
                "                    /' )",
                "                  /'   (??????????????????????????,",
                "              __/'     )????????????????????????.' `;",
                "      _.-~~~~'          ``---..__?????????????.'   ;",
                " _.--'  b)                       ``--...____.'   .'",
                "(     _.      )).      `-._                     <",
                " `\\|\\|\\|\\|)-.....___.-     `-.         __...--'-.' .",
                "   `---......_______,,,`.___.'----... .'?????????`.;",
                "                                     `-`???????????`"
            )
        )
        // rough offsets where the “teeth” collide
        val teethLeft = Pair(44f, 7f)
        val teethRight = Pair(9f, 7f)
        return Quad(left, right, teethLeft, teethRight)
    }
}

object ShipSprites {
    fun sprite(): Pair<List<List<String>>, List<List<String>>> {
        val left = listOf(
            listOf(
                "     |    |    |",
                "    )_)  )_)  )_)",
                "   )___))___))___)\\",
                "  )____)____)_____)\\\\\\",
                "_____|____|____|____\\\\\\\\\\__",
                "\\                   /"
            )
        )
        val right = listOf(
            listOf(
                "         |    |    |",
                "        (_(  (_(  (_(",
                "      /(___((___((___(",
                "    //(_____(____(____(",
                "__///____|____|____|_____",
                "    \\                   /"
            )
        )
        return Pair(left, right)
    }
}

object WhaleSprites {
    fun sprite(): Pair<List<List<String>>, List<List<String>>> {
        // Idle frames + water spout frames (stacked on top)
        val leftBase = listOf(
            "        .-----:",
            "      .'       `.",
            ",????/       (o) \\",
            "\\`._/          ,__)"
        )
        val rightBase = listOf(
            "    :-----.",
            "  .'       `.",
            " / (o)       \\????,",
            "(__,          \\_.'/"
        )

        // Build animation: a few idle frames + spout sequence
        val left = buildList {
            repeat(5) { add(leftBase) }
            val spouts = listOf(
                listOf("", "", "   :"),
                listOf("", "   :", "   :"),
                listOf("  . .", "  -:-", "   :"),
                listOf("  . .", " .-:-.", "   :"),
                listOf("  . .", "'.-:-.`", "'  :  '"),
                listOf("", " .- -.", ";  :  ;"),
                listOf("", "", ";     ;")
            )
            spouts.forEach { top ->
                add(top + leftBase)
            }
        }

        val right = buildList {
            repeat(5) { add(rightBase) }
            val spouts = listOf(
                listOf("", "", "   :"),
                listOf("", "   :", "   :"),
                listOf("  . .", "  -:-", "   :"),
                listOf("  . .", " .-:-.", "   :"),
                listOf("  . .", "'.-:-.`", "'  :  '"),
                listOf("", " .- -.", ";  :  ;"),
                listOf("", "", ";     ;")
            )
            spouts.forEach { top ->
                add(top + rightBase)
            }
        }

        return Pair(left, right)
    }
}

/* ------------------------- Tiny helper data types ------------------------ */

data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
