package com.companion.protocol

/**
 * Horizontal placement of the companion character anchored on the keyboard top edge.
 */
enum class CompanionAnchorPosition(val id: String) {
    TOP_RIGHT("top_right"),
    TOP_LEFT("top_left"),
    OFF("off");

    companion object {
        fun fromId(id: String?): CompanionAnchorPosition =
            values().firstOrNull { it.id == id } ?: TOP_RIGHT
    }
}

/**
 * Semantic key type driving expression, particle, and arm-selection feedback.
 */
enum class CompanionFeedbackType {
    LETTER,
    DELETE,
    SPACE,
    ACTION,
    OTHER
}

enum class CompanionExpression {
    NORMAL,
    BLINK,
    ANGRY_DELETE,
    PASSWORD_SHY
}

enum class CompanionPosture {
    IDLE_SIT,
    ACTIVE_HANG
}

enum class ArmPhase {
    REST,
    EXTENDING,
    HOLDING,
    RETRACTING
}

internal class ArmState(val isRight: Boolean) {
    var phase: ArmPhase = ArmPhase.REST
    var elapsedMs: Float = 0f

    var targetX: Float = 0f
    var targetY: Float = 0f

    var tipX: Float = 0f
    var tipY: Float = 0f

    // Whip curve sign & control point computed during retraction
    var whipSign: Float = 1f
    var ctrlX: Float = 0f
    var ctrlY: Float = 0f

    fun isBusy(): Boolean = phase == ArmPhase.EXTENDING || phase == ArmPhase.HOLDING
    fun isAnimating(): Boolean = phase != ArmPhase.REST

    fun strike(tx: Float, ty: Float, shoulderX: Float) {
        targetX = tx
        targetY = ty
        phase = ArmPhase.EXTENDING
        elapsedMs = 0f
        whipSign = if (tx < shoulderX) -1f else 1f
    }

    fun reset() {
        phase = ArmPhase.REST
        elapsedMs = 0f
    }
}

internal class CompanionParticle {
    var active: Boolean = false
    var x: Float = 0f
    var y: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var gravity: Float = 0f
    var ageMs: Float = 0f
    var lifeMs: Float = 620f
    var baseScale: Float = 1f
    var rotationDeg: Float = 0f
    var angularVel: Float = 0f
    var alpha: Float = 1f
}

internal class SweatDrop {
    var active: Boolean = false
    var side: Int = -1
    var offsetX: Float = 0f
    var offsetY: Float = 0f
    var vx: Float = 0f
    var vy: Float = 0f
    var ageMs: Float = 0f
    var lifeMs: Float = 520f
    var scale: Float = 1f
}

internal class ComboPopup {
    var active: Boolean = false
    var text: String = ""
    var echoText: String = ""
    var ageMs: Float = 0f
    var lifeMs: Float = 900f
}
