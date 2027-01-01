package com.companion.render

import com.companion.protocol.ArmPhase
import com.companion.protocol.ArmState
import com.companion.protocol.ComboPopup
import com.companion.protocol.CompanionExpression
import com.companion.protocol.CompanionFeedbackType
import com.companion.protocol.CompanionParticle
import com.companion.protocol.CompanionPosture
import com.companion.protocol.SweatDrop
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Pure-Kotlin physics & expression state machine calibrated to `keyboard_companion_spec.md` §4.3.
 * Zero Android framework imports so all timing, scheduling, and privacy guarantees are unit-tested on JVM.
 */
internal class CompanionSimulation(
    private val density: Float,
    private val random: Random = Random.Default
) {
    companion object {
        const val EXTEND_DURATION_MS = 38f
        const val HOLD_DURATION_MS = 26f
        const val RETRACT_DURATION_MS = 120f
        const val IDLE_RETURN_DELAY_MS = 580L
        const val POSTURE_BLEND_MS = 140f
        const val BLINK_DURATION_MS = 135L
        const val BLINK_MIN_DELAY_MS = 2400L
        const val BLINK_MAX_DELAY_MS = 4600L
        const val ANGRY_DELETE_DURATION_MS = 230L
        const val SWEAT_WINDOW_MS = 1400L
        const val SWEAT_MIN_TAPS = 5
        const val SWEAT_COOLDOWN_MS = 220L
        const val COMBO_RESET_MS = 2400L
        const val PARTICLE_POOL_SIZE = 40
        const val SWEAT_POOL_SIZE = 6
    }

    private fun dp(v: Float): Float = v * density

    var posture: CompanionPosture = CompanionPosture.IDLE_SIT
        private set
    var postureBlend: Float = 0f // 0 = IDLE_SIT, 1 = ACTIVE_HANG
        private set
    var expression: CompanionExpression = CompanionExpression.NORMAL
        private set
    var isPasswordMode: Boolean = false
        private set

    var gazeTargetX: Float = 0f
        private set
    var gazeTargetY: Float = 0f
    var gazeCurrentX: Float = 0f
        private set
    var gazeCurrentY: Float = 0f
        private set

    val leftArm = ArmState(isRight = false)
    val rightArm = ArmState(isRight = true)

    val particles = Array(PARTICLE_POOL_SIZE) { CompanionParticle() }
    val sweatDrops = Array(SWEAT_POOL_SIZE) { SweatDrop() }
    val comboPopup = ComboPopup()

    var comboCount: Int = 0
        private set

    private var lastKeyDownMs: Long = 0L
    private var lastDeleteMs: Long = 0L
    private var blinkEndMs: Long = 0L
    private var lastComboTapMs: Long = 0L
    private var lastSweatSpawnMs: Long = 0L
    private var sweatSideToggle: Int = -1
    private val recentTapTimes = ArrayDeque<Long>(32)

    // Current character anchor coordinates in overlay view space
    var centerX: Float = 0f
    var centerY: Float = 0f
    var shoulderLeftX: Float = 0f
    var shoulderLeftY: Float = 0f
    var shoulderRightX: Float = 0f
    var shoulderRightY: Float = 0f
    var restLeftX: Float = 0f
    var restLeftY: Float = 0f
    var restRightX: Float = 0f
    var restRightY: Float = 0f

    fun syncRestPositionsIfIdle() {
        if (!leftArm.isAnimating()) {
            leftArm.tipX = restLeftX
            leftArm.tipY = restLeftY
        }
        if (!rightArm.isAnimating()) {
            rightArm.tipX = restRightX
            rightArm.tipY = restRightY
        }
    }

    fun setPasswordMode(enabled: Boolean) {
        if (isPasswordMode == enabled) return
        isPasswordMode = enabled
        if (enabled) {
            expression = CompanionExpression.PASSWORD_SHY
            clearTransientState()
        } else {
            expression = CompanionExpression.NORMAL
        }
    }

    fun resetForHide() {
        leftArm.reset()
        rightArm.reset()
        syncRestPositionsIfIdle()
        posture = CompanionPosture.IDLE_SIT
        postureBlend = 0f
        gazeTargetX = 0f
        gazeTargetY = 0f
        gazeCurrentX = 0f
        gazeCurrentY = 0f
        if (!isPasswordMode) expression = CompanionExpression.NORMAL
    }

    fun clearTransientState() {
        leftArm.reset()
        rightArm.reset()
        syncRestPositionsIfIdle()
        for (p in particles) p.active = false
        for (s in sweatDrops) s.active = false
        comboPopup.active = false
        comboCount = 0
        recentTapTimes.clear()
        gazeTargetX = 0f
        gazeTargetY = 0f
        gazeCurrentX = 0f
        gazeCurrentY = 0f
    }

    fun triggerIdleBlink(nowMs: Long): Boolean {
        if (isPasswordMode || posture != CompanionPosture.IDLE_SIT || expression != CompanionExpression.NORMAL) {
            return false
        }
        blinkEndMs = nowMs + BLINK_DURATION_MS
        expression = CompanionExpression.BLINK
        return true
    }

    fun nextBlinkDelayMs(): Long = random.nextLong(BLINK_MIN_DELAY_MS, BLINK_MAX_DELAY_MS)

    fun onKeyStrike(keyX: Float, keyY: Float, type: CompanionFeedbackType, nowMs: Long) {
        if (isPasswordMode) return

        lastKeyDownMs = nowMs
        posture = CompanionPosture.ACTIVE_HANG

        // Rolling 1.4s tap window for sweat drops
        recentTapTimes.addLast(nowMs)
        while (recentTapTimes.isNotEmpty() && nowMs - recentTapTimes.first() > SWEAT_WINDOW_MS) {
            recentTapTimes.removeFirst()
        }

        // Cumulative combo counter (resets after 2.4s pause)
        if (nowMs - lastComboTapMs > COMBO_RESET_MS) {
            comboCount = 1
        } else {
            comboCount++
        }
        lastComboTapMs = nowMs

        if (comboCount == 30 || comboCount == 50 || comboCount == 100 || (comboCount > 100 && comboCount % 50 == 0)) {
            comboPopup.active = true
            comboPopup.text = "×$comboCount"
            comboPopup.echoText = "×$comboCount"
            comboPopup.ageMs = 0f
        }

        // Expression transitions
        if (type == CompanionFeedbackType.DELETE) {
            lastDeleteMs = nowMs
            expression = CompanionExpression.ANGRY_DELETE
        } else if (nowMs - lastDeleteMs > ANGRY_DELETE_DURATION_MS) {
            expression = CompanionExpression.NORMAL
        }

        // Pupil gaze target vector toward struck key
        val dx = keyX - centerX
        val dy = keyY - centerY
        val dist = max(1f, hypot(dx, dy))
        gazeTargetX = (dx / dist).coerceIn(-1f, 1f)
        gazeTargetY = (dy / dist).coerceIn(-0.4f, 1f)

        // Dual-arm concurrent strike scheduler
        val preferRight = (type == CompanionFeedbackType.DELETE ||
            type == CompanionFeedbackType.ACTION ||
            keyX >= centerX - dp(12f))
        val chosen = when {
            preferRight && !rightArm.isBusy() -> rightArm
            !preferRight && !leftArm.isBusy() -> leftArm
            preferRight && !leftArm.isBusy() -> leftArm
            !preferRight && !rightArm.isBusy() -> rightArm
            else -> if (preferRight) rightArm else leftArm
        }
        val shoulderX = if (chosen.isRight) shoulderRightX else shoulderLeftX
        chosen.strike(keyX, keyY, shoulderX)

        // Particles on LETTER / SPACE only (suppressed on DELETE)
        if (type == CompanionFeedbackType.LETTER || type == CompanionFeedbackType.SPACE) {
            spawnParticles(keyX, keyY)
        }

        // Rapid-typing blue sweat drops
        if (type != CompanionFeedbackType.DELETE &&
            recentTapTimes.size >= SWEAT_MIN_TAPS &&
            nowMs - lastSweatSpawnMs > SWEAT_COOLDOWN_MS
        ) {
            spawnSweatDrop()
            lastSweatSpawnMs = nowMs
        }
    }

    /**
     * Advances simulation by `dtMs`. Returns `true` if another frame should be scheduled.
     */
    fun step(dtMs: Float, nowMs: Long): Boolean {
        val dtSec = dtMs / 1000f
        var keepRunning = false

        // 1. Return to IDLE_SIT after 580ms idle
        if (posture == CompanionPosture.ACTIVE_HANG &&
            nowMs - lastKeyDownMs > IDLE_RETURN_DELAY_MS &&
            !leftArm.isAnimating() &&
            !rightArm.isAnimating()
        ) {
            posture = CompanionPosture.IDLE_SIT
            gazeTargetX = 0f
            gazeTargetY = 0f
        }

        val targetBlend = if (posture == CompanionPosture.ACTIVE_HANG) 1f else 0f
        if (abs(postureBlend - targetBlend) > 0.005f) {
            val step = dtMs / POSTURE_BLEND_MS
            postureBlend = if (postureBlend < targetBlend) {
                min(1f, postureBlend + step)
            } else {
                max(0f, postureBlend - step)
            }
            keepRunning = true
        } else {
            postureBlend = targetBlend
        }

        // 2. Expression timeouts
        if (!isPasswordMode) {
            when (expression) {
                CompanionExpression.BLINK -> {
                    if (nowMs >= blinkEndMs) expression = CompanionExpression.NORMAL
                    else keepRunning = true
                }
                CompanionExpression.ANGRY_DELETE -> {
                    if (nowMs - lastDeleteMs > ANGRY_DELETE_DURATION_MS) expression = CompanionExpression.NORMAL
                    else keepRunning = true
                }
                else -> {}
            }
        }

        // 3. Smooth pupil gaze interpolation
        val gazeLerp = (dtMs / 55f).coerceIn(0f, 1f)
        gazeCurrentX += (gazeTargetX - gazeCurrentX) * gazeLerp
        gazeCurrentY += (gazeTargetY - gazeCurrentY) * gazeLerp
        if (abs(gazeTargetX - gazeCurrentX) > 0.01f || abs(gazeTargetY - gazeCurrentY) > 0.01f) {
            keepRunning = true
        }

        // 4. Dual arms
        if (updateArm(leftArm, dtMs)) keepRunning = true
        if (updateArm(rightArm, dtMs)) keepRunning = true

        // 5. Particles
        for (p in particles) {
            if (!p.active) continue
            p.ageMs += dtMs
            if (p.ageMs >= p.lifeMs) {
                p.active = false
                continue
            }
            p.vy += p.gravity * dtSec
            p.x += p.vx * dtSec
            p.y += p.vy * dtSec
            p.rotationDeg += p.angularVel * dtSec
            val t = p.ageMs / p.lifeMs
            p.alpha = (1f - t * t).coerceIn(0f, 1f)
            keepRunning = true
        }

        // 6. Sweat drops
        for (s in sweatDrops) {
            if (!s.active) continue
            s.ageMs += dtMs
            if (s.ageMs >= s.lifeMs) {
                s.active = false
                continue
            }
            s.vy += dp(145f) * dtSec
            s.offsetX += s.vx * dtSec
            s.offsetY += s.vy * dtSec
            keepRunning = true
        }

        // 7. Combo popup
        if (comboPopup.active) {
            comboPopup.ageMs += dtMs
            if (comboPopup.ageMs >= comboPopup.lifeMs) {
                comboPopup.active = false
            } else {
                keepRunning = true
            }
        }

        if (posture == CompanionPosture.ACTIVE_HANG) {
            keepRunning = true
        }

        return keepRunning
    }

    private fun updateArm(arm: ArmState, dtMs: Float): Boolean {
        val anchorX = if (arm.isRight) shoulderRightX else shoulderLeftX
        val anchorY = if (arm.isRight) shoulderRightY else shoulderLeftY
        val restX = if (arm.isRight) restRightX else restLeftX
        val restY = if (arm.isRight) restRightY else restLeftY

        if (arm.phase == ArmPhase.REST) {
            arm.tipX = restX
            arm.tipY = restY
            arm.ctrlX = (anchorX + restX) * 0.5f
            arm.ctrlY = (anchorY + restY) * 0.5f
            return false
        }

        arm.elapsedMs += dtMs
        when (arm.phase) {
            ArmPhase.EXTENDING -> {
                val t = (arm.elapsedMs / EXTEND_DURATION_MS).coerceIn(0f, 1f)
                val eased = 1f - (1f - t) * (1f - t)
                arm.tipX = restX + (arm.targetX - restX) * eased
                arm.tipY = restY + (arm.targetY - restY) * eased
                arm.ctrlX = (anchorX + arm.tipX) * 0.5f
                arm.ctrlY = (anchorY + arm.tipY) * 0.5f
                if (t >= 1f) {
                    arm.phase = ArmPhase.HOLDING
                    arm.elapsedMs = 0f
                }
            }
            ArmPhase.HOLDING -> {
                arm.tipX = arm.targetX
                arm.tipY = arm.targetY
                arm.ctrlX = (anchorX + arm.tipX) * 0.5f
                arm.ctrlY = (anchorY + arm.tipY) * 0.5f
                if (arm.elapsedMs >= HOLD_DURATION_MS) {
                    arm.phase = ArmPhase.RETRACTING
                    arm.elapsedMs = 0f
                }
            }
            ArmPhase.RETRACTING -> {
                val t = (arm.elapsedMs / RETRACT_DURATION_MS).coerceIn(0f, 1f)
                val eased = t * t * (3f - 2f * t)
                arm.tipX = arm.targetX + (restX - arm.targetX) * eased
                arm.tipY = arm.targetY + (restY - arm.targetY) * eased
                val ctrl = CompanionGeometry.computeWhipControlPoint(
                    anchorX = anchorX,
                    anchorY = anchorY,
                    tipX = arm.tipX,
                    tipY = arm.tipY,
                    retractProgress = t,
                    whipSign = arm.whipSign,
                    maxBendPx = dp(26f)
                )
                arm.ctrlX = ctrl.x
                arm.ctrlY = ctrl.y
                if (t >= 1f) {
                    arm.phase = ArmPhase.REST
                    arm.elapsedMs = 0f
                    arm.tipX = restX
                    arm.tipY = restY
                }
            }
            ArmPhase.REST -> {}
        }
        return arm.isAnimating()
    }

    private fun spawnParticles(cx: Float, cy: Float) {
        val count = if (random.nextFloat() < 0.55f) 2 else 1
        var spawned = 0
        for (p in particles) {
            if (!p.active) {
                p.active = true
                p.x = cx + dp(random.nextFloat() * 24f - 12f)
                p.y = cy - dp(random.nextFloat() * 10f + 4f)
                p.vx = dp(random.nextFloat() * 110f - 55f)
                p.vy = -dp(random.nextFloat() * 82f + 55f)
                p.gravity = dp(330f)
                p.ageMs = 0f
                p.lifeMs = 560f + random.nextFloat() * 180f
                p.baseScale = 0.65f + random.nextFloat() * 0.35f
                p.rotationDeg = random.nextFloat() * 44f - 22f
                p.angularVel = random.nextFloat() * 70f - 35f
                p.alpha = 1f
                spawned++
                if (spawned >= count) break
            }
        }
    }

    private fun spawnSweatDrop() {
        for (s in sweatDrops) {
            if (!s.active) {
                sweatSideToggle = -sweatSideToggle
                s.active = true
                s.side = sweatSideToggle
                s.offsetX = 0f
                s.offsetY = 0f
                s.vx = sweatSideToggle * dp(16f + random.nextFloat() * 10f)
                s.vy = -dp(14f)
                s.ageMs = 0f
                s.lifeMs = 480f + random.nextFloat() * 140f
                s.scale = 0.85f + random.nextFloat() * 0.3f
                break
            }
        }
    }
}
