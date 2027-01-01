package com.companion

import com.companion.protocol.ArmPhase
import com.companion.protocol.CompanionAnchorPosition
import com.companion.protocol.CompanionExpression
import com.companion.protocol.CompanionFeedbackType
import com.companion.protocol.CompanionPosture
import com.companion.protocol.DisplaySpec
import com.companion.render.CompanionGeometry
import com.companion.render.CompanionSimulation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class CompanionSimulationTest {

    private fun newSim(): CompanionSimulation {
        return CompanionSimulation(density = 2f, random = Random(42)).apply {
            centerX = 500f
            centerY = 100f
            shoulderLeftX = 480f
            shoulderLeftY = 120f
            shoulderRightX = 520f
            shoulderRightY = 120f
            restLeftX = 480f
            restLeftY = 160f
            restRightX = 520f
            restRightY = 160f
            syncRestPositionsIfIdle()
        }
    }

    @Test
    fun dualArmSchedulerDispatchesIdleArmOnRapidStrikes() {
        val sim = newSim()
        sim.onKeyStrike(600f, 300f, CompanionFeedbackType.LETTER, nowMs = 1000L)
        assertEquals(ArmPhase.EXTENDING, sim.rightArm.phase)
        assertEquals(ArmPhase.REST, sim.leftArm.phase)

        // Rapid second strike while right arm is busy should dispatch left arm concurrently
        sim.onKeyStrike(620f, 300f, CompanionFeedbackType.LETTER, nowMs = 1015L)
        assertEquals(ArmPhase.EXTENDING, sim.rightArm.phase)
        assertEquals(ArmPhase.EXTENDING, sim.leftArm.phase)
    }

    @Test
    fun armTransitionsThroughExtendHoldRetractAndSleepsAtIdle() {
        val sim = newSim()
        sim.onKeyStrike(560f, 300f, CompanionFeedbackType.LETTER, nowMs = 1000L)
        assertEquals(ArmPhase.EXTENDING, sim.rightArm.phase)
        assertEquals(CompanionPosture.ACTIVE_HANG, sim.posture)

        // Finish EXTENDING (38ms)
        sim.step(40f, 1040L)
        assertEquals(ArmPhase.HOLDING, sim.rightArm.phase)
        assertEquals(560f, sim.rightArm.tipX, 0.01f)

        // Finish HOLDING (26ms)
        sim.step(30f, 1070L)
        assertEquals(ArmPhase.RETRACTING, sim.rightArm.phase)

        // Finish RETRACTING (120ms)
        sim.step(130f, 1200L)
        assertEquals(ArmPhase.REST, sim.rightArm.phase)

        // Wait past IDLE_RETURN_DELAY_MS (580ms) and advance particles/posture blend to sleep
        var keepRunning = true
        var now = 1650L
        repeat(40) {
            now += 40L
            keepRunning = sim.step(40f, now)
        }
        assertEquals(CompanionPosture.IDLE_SIT, sim.posture)
        assertFalse("Simulation should stop scheduling frames when idle", keepRunning)
    }

    @Test
    fun passwordModeForcesShyClearsParticlesAndBlocksStrikes() {
        val sim = newSim()
        sim.onKeyStrike(540f, 260f, CompanionFeedbackType.LETTER, nowMs = 1000L)
        assertTrue(sim.particles.any { it.active })
        assertTrue(sim.comboCount > 0)

        sim.setPasswordMode(true)
        assertEquals(CompanionExpression.PASSWORD_SHY, sim.expression)
        assertTrue(sim.particles.none { it.active })
        assertTrue(sim.sweatDrops.none { it.active })
        assertEquals(0, sim.comboCount)
        assertEquals(ArmPhase.REST, sim.rightArm.phase)

        // Subsequent strikes must not spawn particles or reveal key coordinates
        sim.onKeyStrike(100f, 300f, CompanionFeedbackType.LETTER, nowMs = 1050L)
        assertTrue(sim.particles.none { it.active })
        assertEquals(0, sim.comboCount)
        assertEquals(0f, sim.gazeTargetX, 0.001f)
        assertEquals(ArmPhase.REST, sim.leftArm.phase)

        // Idle blink must not override PASSWORD_SHY
        assertFalse(sim.triggerIdleBlink(2000L))
        assertEquals(CompanionExpression.PASSWORD_SHY, sim.expression)

        sim.setPasswordMode(false)
        assertEquals(CompanionExpression.NORMAL, sim.expression)
    }

    @Test
    fun deleteTriggersAngryExpressionWithoutParticles() {
        val sim = newSim()
        sim.onKeyStrike(600f, 280f, CompanionFeedbackType.DELETE, nowMs = 1000L)
        assertEquals(CompanionExpression.ANGRY_DELETE, sim.expression)
        assertTrue(sim.particles.none { it.active })

        sim.step(20f, 1250L)
        assertEquals(CompanionExpression.NORMAL, sim.expression)
    }

    @Test
    fun rapidTypingSpawnsSweatAndHitsComboMilestones() {
        val sim = newSim()
        var now = 1000L
        repeat(30) {
            sim.onKeyStrike(500f, 260f, CompanionFeedbackType.LETTER, nowMs = now)
            now += 40L
        }
        assertEquals(30, sim.comboCount)
        assertTrue(sim.comboPopup.active)
        assertEquals("×30", sim.comboPopup.text)
        assertTrue(sim.sweatDrops.any { it.active })
    }

    @Test
    fun geometryAlignsAnchorLineAndRotatesHandTangent() {
        val display = DisplaySpec(baseSizeDp = 68f, anchorY = 0.80f)
        val rightRect = CompanionGeometry.computeRenderRect(
            overlayWidth = 1080f,
            anchorLineY = 400f,
            position = CompanionAnchorPosition.TOP_RIGHT,
            display = display,
            density = 2f,
            scale = 1f,
            edgeMarginPx = 12f
        )
        assertEquals(136f, rightRect.width, 0.01f)
        assertEquals(1068f, rightRect.right, 0.01f)
        assertEquals(400f, rightRect.top + 0.80f * rightRect.height, 0.01f)

        val leftRect = CompanionGeometry.computeRenderRect(
            overlayWidth = 1080f,
            anchorLineY = 400f,
            position = CompanionAnchorPosition.TOP_LEFT,
            display = display,
            density = 2f,
            scale = 1f,
            edgeMarginPx = 12f
        )
        assertEquals(12f, leftRect.left, 0.01f)
        assertEquals(400f, leftRect.top + 0.80f * leftRect.height, 0.01f)

        // Straight down (+Y) => 0° rotation
        assertEquals(0f, CompanionGeometry.computeHandRotationDeg(0f, 100f), 0.01f)
        // Straight right (+X) => -90° rotation from +Y neutral
        assertEquals(-90f, CompanionGeometry.computeHandRotationDeg(100f, 0f), 0.01f)
        // Straight left (-X) => +90° rotation from +Y neutral
        assertEquals(90f, CompanionGeometry.computeHandRotationDeg(-100f, 0f), 0.01f)
    }

    @Test
    fun dragFractionMapsLeftToRightAndClamps() {
        val display = DisplaySpec(baseSizeDp = 68f, anchorY = 0.80f)
        val center = CompanionGeometry.computeRenderRect(
            overlayWidth = 1000f,
            anchorLineY = 400f,
            position = CompanionAnchorPosition.TOP_RIGHT,
            display = display,
            density = 2f,
            scale = 1f,
            edgeMarginPx = 48f,
            horizontalFraction = 0.5f,
            dragMarginPx = 0f
        )
        assertEquals(500f, center.centerX, 0.01f)

        val clampedLeft = CompanionGeometry.computeRenderRect(
            overlayWidth = 1000f,
            anchorLineY = 400f,
            position = CompanionAnchorPosition.TOP_RIGHT,
            display = display,
            density = 2f,
            scale = 1f,
            edgeMarginPx = 48f,
            horizontalFraction = -0.3f,
            dragMarginPx = 10f
        )
        assertEquals(10f, clampedLeft.left, 0.01f)

        val frac = CompanionGeometry.leftToHorizontalFraction(
            leftPx = 432f,
            overlayWidth = 1000f,
            sizePx = 136f,
            dragMarginPx = 0f
        )
        assertEquals(0.5f, frac, 0.001f)
        assertEquals(0f, CompanionGeometry.leftToHorizontalFraction(-50f, 1000f, 136f, 0f), 0.001f)
        assertEquals(1f, CompanionGeometry.leftToHorizontalFraction(1200f, 1000f, 136f, 0f), 0.001f)
    }
}
