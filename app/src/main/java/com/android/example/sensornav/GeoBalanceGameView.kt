package com.android.example.sensornav

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

class GeoBalanceGameView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    interface GameListener {
        fun onGameTick(
            score: Int,
            elapsedSeconds: Float,
            headingBonusActive: Boolean,
            enemiesOnScreen: Int
        )

        fun onGameOver(finalScore: Int)
    }

    private data class Enemy(
        var x: Float,
        var y: Float,
        val width: Float,
        val height: Float,
        val speed: Float
    )

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val random = Random(System.currentTimeMillis())

    private var listener: GameListener? = null

    private var isRunning = false
    private var hasGameEnded = false

    private var playerX = 0f
    private var playerY = 0f
    private var playerRadius = 0f

    private var bullseyeX = 0f
    private var bullseyeY = 0f
    private var bullseyeRadius = 0f

    private var statsAreaHeight = 0f
    private var bonusAreaHeight = 0f

    private var tiltX = 0f
    private var tiltY = 0f

    private var requiredHeading = 0f
    private var currentHeading = 0f
    private var headingError = 180f

    private var score = 0f
    private var displayScore = 0
    private var displayHeadingBonusActive = false

    private var startTimeMillis = 0L
    private var lastFrameTimeNanos = 0L
    private var lastEnemySpawnMillis = 0L

    private val enemies = mutableListOf<Enemy>()

    private val headingToleranceDegrees = 8f
    private val basePointsPerSecond = 10f
    private val headingBonusPointsPerSecond = 25f

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!isRunning) return

            updateGame()
            invalidate()
            postOnAnimation(this)
        }
    }

    fun setGameListener(listener: GameListener) {
        this.listener = listener
    }

    fun startGame(requiredHeadingDegrees: Float) {
        requiredHeading = normalizeHeading(requiredHeadingDegrees)
        currentHeading = normalizeHeading(currentHeading)
        headingError = calculateHeadingError(currentHeading, requiredHeading)

        isRunning = true
        hasGameEnded = false

        score = 0f
        displayScore = 0
        displayHeadingBonusActive = false

        enemies.clear()
        resetPlayerToCenter()

        startTimeMillis = System.currentTimeMillis()
        lastEnemySpawnMillis = startTimeMillis
        lastFrameTimeNanos = System.nanoTime()

        removeCallbacks(frameRunnable)
        postOnAnimation(frameRunnable)
        invalidate()
    }

    fun cancelGame() {
        isRunning = false
        removeCallbacks(frameRunnable)
        invalidate()
    }

    fun isGameRunning(): Boolean {
        return isRunning
    }

    fun setTiltFromAccelerometer(x: Float, y: Float) {
        val gravity = 9.81f

        tiltX = (-x / gravity).coerceIn(-1f, 1f)
        tiltY = (y / gravity).coerceIn(-1f, 1f)
    }

    fun setHeading(headingDegrees: Float) {
        currentHeading = normalizeHeading(headingDegrees)
        headingError = calculateHeadingError(currentHeading, requiredHeading)
        invalidate()
    }

    private fun updateGame() {
        val nowNanos = System.nanoTime()
        val nowMillis = System.currentTimeMillis()

        val deltaSeconds = ((nowNanos - lastFrameTimeNanos) / 1_000_000_000f)
            .coerceIn(0f, 0.05f)

        lastFrameTimeNanos = nowNanos

        val elapsedSeconds = (nowMillis - startTimeMillis) / 1000f

        val playerSpeed = dp(360f)
        playerX += tiltX * playerSpeed * deltaSeconds
        playerY += tiltY * playerSpeed * deltaSeconds

        val spawnIntervalMillis = (1500f - elapsedSeconds * 35f).coerceAtLeast(450f)

        if (nowMillis - lastEnemySpawnMillis >= spawnIntervalMillis) {
            spawnEnemy(elapsedSeconds)
            lastEnemySpawnMillis = nowMillis
        }

        updateEnemies(deltaSeconds)
        removeOffscreenEnemies()

        val headingBonusActive = headingError <= headingToleranceDegrees

        score += basePointsPerSecond * deltaSeconds

        if (headingBonusActive) {
            score += headingBonusPointsPerSecond * deltaSeconds
        }

        displayScore = score.roundToInt()
        displayHeadingBonusActive = headingBonusActive

        listener?.onGameTick(
            displayScore,
            elapsedSeconds,
            headingBonusActive,
            enemies.size
        )

        if (isPlayerOutsideBullseye() || isPlayerTouchingEnemy()) {
            endGame()
        }
    }

    private fun spawnEnemy(elapsedSeconds: Float) {
        if (width <= 0 || height <= 0) return

        val enemyWidth = dp(30f)
        val enemyHeight = dp(26f)
        val margin = dp(12f)

        val minY = statsAreaHeight + margin
        val maxY = max(
            minY,
            height - bonusAreaHeight - enemyHeight - margin
        )

        val y = if (maxY > minY) {
            minY + random.nextFloat() * (maxY - minY)
        } else {
            minY
        }

        val baseSpeed = dp(150f)
        val speedIncrease = dp(elapsedSeconds * 6f)
        val speedMagnitude = baseSpeed + speedIncrease

        val fromLeft = random.nextBoolean()

        val enemy = if (fromLeft) {
            Enemy(
                x = -enemyWidth,
                y = y,
                width = enemyWidth,
                height = enemyHeight,
                speed = speedMagnitude
            )
        } else {
            Enemy(
                x = width + enemyWidth,
                y = y,
                width = enemyWidth,
                height = enemyHeight,
                speed = -speedMagnitude
            )
        }

        enemies.add(enemy)
    }

    private fun updateEnemies(deltaSeconds: Float) {
        enemies.forEach { enemy ->
            enemy.x += enemy.speed * deltaSeconds
        }
    }

    private fun removeOffscreenEnemies() {
        val buffer = dp(100f)

        enemies.removeAll { enemy ->
            enemy.x < -enemy.width - buffer || enemy.x > width + enemy.width + buffer
        }
    }

    private fun isPlayerOutsideBullseye(): Boolean {
        val distanceFromCenter = distance(playerX, playerY, bullseyeX, bullseyeY)
        return distanceFromCenter + playerRadius > bullseyeRadius
    }

    private fun isPlayerTouchingEnemy(): Boolean {
        for (enemy in enemies) {
            val enemyRect = RectF(
                enemy.x,
                enemy.y,
                enemy.x + enemy.width,
                enemy.y + enemy.height
            )

            if (circleIntersectsRect(playerX, playerY, playerRadius, enemyRect)) {
                return true
            }
        }

        return false
    }

    private fun circleIntersectsRect(
        circleX: Float,
        circleY: Float,
        radius: Float,
        rect: RectF
    ): Boolean {
        val closestX = circleX.coerceIn(rect.left, rect.right)
        val closestY = circleY.coerceIn(rect.top, rect.bottom)

        val distanceX = circleX - closestX
        val distanceY = circleY - closestY

        return distanceX * distanceX + distanceY * distanceY <= radius * radius
    }

    private fun endGame() {
        if (!isRunning) return

        isRunning = false
        hasGameEnded = true
        removeCallbacks(frameRunnable)

        listener?.onGameOver(displayScore)
        invalidate()
    }

    private fun resetPlayerToCenter() {
        statsAreaHeight = dp(82f)
        bonusAreaHeight = dp(58f)

        val playableHeight = max(1f, height - statsAreaHeight - bonusAreaHeight)

        bullseyeX = width / 2f
        bullseyeY = statsAreaHeight + playableHeight / 2f
        bullseyeRadius = min(width.toFloat(), playableHeight) * 0.32f

        playerRadius = dp(15f)
        playerX = bullseyeX
        playerY = bullseyeY
    }

    override fun onSizeChanged(width: Int, height: Int, oldWidth: Int, oldHeight: Int) {
        super.onSizeChanged(width, height, oldWidth, oldHeight)

        statsAreaHeight = dp(82f)
        bonusAreaHeight = dp(58f)

        val playableHeight = max(1f, height - statsAreaHeight - bonusAreaHeight)

        bullseyeX = width / 2f
        bullseyeY = statsAreaHeight + playableHeight / 2f
        bullseyeRadius = min(width.toFloat(), playableHeight) * 0.32f

        playerRadius = dp(15f)

        if (!isRunning) {
            playerX = bullseyeX
            playerY = bullseyeY
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)

        canvas.drawColor(Color.rgb(18, 18, 24))

        drawTopStats(canvas)
        drawBullseye(canvas)
        drawEnemies(canvas)
        drawPlayer(canvas)
        drawBonusText(canvas)

        if (!isRunning && !hasGameEnded) {
            drawTopMessage(canvas, "Set location, then start")
        }

        if (!isRunning && hasGameEnded) {
            drawTopMessage(canvas, "Game Over")
        }
    }

    private fun drawTopStats(canvas: Canvas) {
        val pointsX = width * 0.17f
        val headingX = width * 0.50f
        val errorX = width * 0.83f

        val labelY = dp(25f)
        val valueY = dp(55f)

        drawStatColumn(canvas, "Points:", displayScore.toString(), pointsX, labelY, valueY)

        val headingValue =
            "${formatWhole(currentHeading)}°/${formatWhole(requiredHeading)}°"

        drawStatColumn(canvas, "Heading:", headingValue, headingX, labelY, valueY)

        drawStatColumn(canvas, "Error:", "${formatWhole(headingError)}°", errorX, labelY, valueY)
    }

    private fun drawStatColumn(
        canvas: Canvas,
        label: String,
        value: String,
        x: Float,
        labelY: Float,
        valueY: Float
    ) {
        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.color = Color.WHITE
        paint.textSize = dp(14f)
        canvas.drawText(label, x, labelY, paint)

        paint.typeface = Typeface.DEFAULT
        paint.color = Color.rgb(230, 230, 230)
        paint.textSize = dp(18f)
        canvas.drawText(value, x, valueY, paint)

        paint.typeface = Typeface.DEFAULT
    }

    private fun drawBullseye(canvas: Canvas) {
        paint.style = Paint.Style.FILL

        paint.color = Color.rgb(42, 126, 67)
        canvas.drawCircle(bullseyeX, bullseyeY, bullseyeRadius, paint)

        paint.color = Color.rgb(88, 196, 112)
        canvas.drawCircle(bullseyeX, bullseyeY, bullseyeRadius * 0.65f, paint)

        paint.color = Color.rgb(178, 240, 180)
        canvas.drawCircle(bullseyeX, bullseyeY, bullseyeRadius * 0.28f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(3f)
        paint.color = Color.WHITE
        canvas.drawCircle(bullseyeX, bullseyeY, bullseyeRadius, paint)
    }

    private fun drawEnemies(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(224, 65, 65)

        enemies.forEach { enemy ->
            val rect = RectF(
                enemy.x,
                enemy.y,
                enemy.x + enemy.width,
                enemy.y + enemy.height
            )

            canvas.drawRoundRect(rect, dp(8f), dp(8f), paint)
        }
    }

    private fun drawPlayer(canvas: Canvas) {
        paint.style = Paint.Style.FILL
        paint.color = Color.rgb(45, 130, 255)
        canvas.drawCircle(playerX, playerY, playerRadius, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp(2f)
        paint.color = Color.WHITE
        canvas.drawCircle(playerX, playerY, playerRadius, paint)
    }

    private fun drawBonusText(canvas: Canvas) {
        if (!isRunning || !displayHeadingBonusActive) return

        paint.style = Paint.Style.FILL
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.color = Color.YELLOW
        paint.textSize = dp(28f)

        val bonusY = min(
            height - dp(18f),
            bullseyeY + bullseyeRadius + dp(42f)
        )

        canvas.drawText("BONUS!", width / 2f, bonusY, paint)

        paint.typeface = Typeface.DEFAULT
    }

    private fun drawTopMessage(canvas: Canvas, message: String) {
        paint.style = Paint.Style.FILL
        paint.color = Color.WHITE
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textSize = dp(18f)

        val messageY = statsAreaHeight + dp(18f)

        canvas.drawText(message, width / 2f, messageY, paint)

        paint.typeface = Typeface.DEFAULT
    }

    private fun distance(x1: Float, y1: Float, x2: Float, y2: Float): Float {
        return sqrt((x1 - x2).pow(2) + (y1 - y2).pow(2))
    }

    private fun calculateHeadingError(current: Float, target: Float): Float {
        return abs(((current - target + 540f) % 360f) - 180f)
    }

    private fun normalizeHeading(value: Float): Float {
        var result = value % 360f

        if (result < 0f) {
            result += 360f
        }

        return result
    }

    private fun formatWhole(value: Float): String {
        return value.roundToInt().toString()
    }

    private fun dp(value: Float): Float {
        return value * resources.displayMetrics.density
    }
}