package com.vibepad.controller.ui.icons

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import com.vibepad.controller.model.VibeAction

object VibeIcons {
    private const val STROKE = 1.6f
    private val strokeBrush = SolidColor(Color.White)

    fun forAction(action: VibeAction): ImageVector = when (action) {
        VibeAction.BACKSPACE -> DeleteLeft
        VibeAction.SPACE -> SpaceBar
        VibeAction.TOGGLE_CN_EN -> ArrowLeftRight
        VibeAction.ENTER -> CornerDownLeft
        VibeAction.NEW_LINE -> WrapReturn
        VibeAction.NEW_CHAT -> Plus
        VibeAction.REJECT -> StopSquare
        VibeAction.ACCEPT -> Check
        VibeAction.FOCUS -> Crosshair
        VibeAction.SWITCH_MODEL -> Layers
        VibeAction.OPEN_AGENT -> Terminal
        VibeAction.TOGGLE_SIDEBAR -> Sidebar
        VibeAction.VOICE_TOGGLE -> Mic
        VibeAction.CLEAR_INPUT -> Trash
    }

    val Mic: ImageVector by lazy {
        icon("Mic") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 2f)
                curveTo(10.34f, 2f, 9f, 3.34f, 9f, 5f)
                verticalLineTo(11f)
                curveTo(9f, 12.66f, 10.34f, 14f, 12f, 14f)
                curveTo(13.66f, 14f, 15f, 12.66f, 15f, 11f)
                verticalLineTo(5f)
                curveTo(15f, 3.34f, 13.66f, 2f, 12f, 2f)
                close()
                moveTo(19f, 10f)
                verticalLineTo(11f)
                curveTo(19f, 14.87f, 15.87f, 18f, 12f, 18f)
                curveTo(8.13f, 18f, 5f, 14.87f, 5f, 11f)
                verticalLineTo(10f)
                moveTo(12f, 18f)
                verticalLineTo(22f)
                moveTo(8f, 22f)
                horizontalLineTo(16f)
            }
        }
    }

    val CornerDownLeft: ImageVector by lazy {
        icon("CornerDownLeft") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(9f, 10f)
                lineTo(4f, 15f)
                lineTo(9f, 20f)
                moveTo(20f, 4f)
                verticalLineTo(11f)
                curveTo(20f, 13.21f, 18.21f, 15f, 16f, 15f)
                horizontalLineTo(4f)
            }
        }
    }

    val WrapReturn: ImageVector by lazy {
        icon("WrapReturn") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 6f)
                horizontalLineTo(16f)
                moveTo(4f, 12f)
                horizontalLineTo(19f)
                curveTo(20.1f, 12f, 21f, 12.9f, 21f, 14f)
                curveTo(21f, 15.1f, 20.1f, 16f, 19f, 16f)
                horizontalLineTo(12f)
                moveTo(15f, 13f)
                lineTo(12f, 16f)
                lineTo(15f, 19f)
            }
        }
    }

    val DeleteLeft: ImageVector by lazy {
        icon("DeleteLeft") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(21f, 6f)
                horizontalLineTo(9f)
                lineTo(3f, 12f)
                lineTo(9f, 18f)
                horizontalLineTo(21f)
                verticalLineTo(6f)
                close()
                moveTo(17f, 10f)
                lineTo(13f, 14f)
                moveTo(13f, 10f)
                lineTo(17f, 14f)
            }
        }
    }

    val SpaceBar: ImageVector by lazy {
        icon("SpaceBar") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 11f)
                verticalLineTo(15f)
                horizontalLineTo(20f)
                verticalLineTo(11f)
            }
        }
    }

    val ArrowLeftRight: ImageVector by lazy {
        icon("ArrowLeftRight") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(8f, 3f)
                lineTo(4f, 7f)
                lineTo(8f, 11f)
                moveTo(4f, 7f)
                horizontalLineTo(20f)
                moveTo(16f, 13f)
                lineTo(20f, 17f)
                lineTo(16f, 21f)
                moveTo(20f, 17f)
                horizontalLineTo(4f)
            }
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(20f, 6f)
                lineTo(9f, 17f)
                lineTo(4f, 12f)
            }
        }
    }

    val StopSquare: ImageVector by lazy {
        icon("StopSquare") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(6f, 6f)
                horizontalLineTo(18f)
                verticalLineTo(18f)
                horizontalLineTo(6f)
                close()
            }
        }
    }

    val Crosshair: ImageVector by lazy {
        icon("Crosshair") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                curveTo(16.97f, 3f, 21f, 7.03f, 21f, 12f)
                curveTo(21f, 16.97f, 16.97f, 21f, 12f, 21f)
                curveTo(7.03f, 21f, 3f, 16.97f, 3f, 12f)
                curveTo(3f, 7.03f, 7.03f, 3f, 12f, 3f)
                moveTo(22f, 12f)
                horizontalLineTo(18f)
                moveTo(6f, 12f)
                horizontalLineTo(2f)
                moveTo(12f, 6f)
                verticalLineTo(2f)
                moveTo(12f, 22f)
                verticalLineTo(18f)
            }
        }
    }

    val Plus: ImageVector by lazy {
        icon("Plus") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 5f)
                verticalLineTo(19f)
                moveTo(5f, 12f)
                horizontalLineTo(19f)
            }
        }
    }

    val Layers: ImageVector by lazy {
        icon("Layers") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                lineTo(2f, 8f)
                lineTo(12f, 13f)
                lineTo(22f, 8f)
                close()
                moveTo(2f, 13f)
                lineTo(12f, 18f)
                lineTo(22f, 13f)
                moveTo(2f, 17f)
                lineTo(12f, 22f)
                lineTo(22f, 17f)
            }
        }
    }

    val Terminal: ImageVector by lazy {
        icon("Terminal") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 17f)
                lineTo(10f, 11f)
                lineTo(4f, 5f)
                moveTo(12f, 19f)
                horizontalLineTo(20f)
            }
        }
    }

    val Sidebar: ImageVector by lazy {
        icon("Sidebar") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 4f)
                horizontalLineTo(20f)
                verticalLineTo(20f)
                horizontalLineTo(4f)
                close()
                moveTo(9f, 4f)
                verticalLineTo(20f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(3f, 6f)
                horizontalLineTo(21f)
                moveTo(8f, 6f)
                verticalLineTo(4f)
                horizontalLineTo(16f)
                verticalLineTo(6f)
                moveTo(6f, 6f)
                lineTo(7f, 20f)
                horizontalLineTo(17f)
                lineTo(18f, 6f)
            }
        }
    }

    val Sliders: ImageVector by lazy {
        icon("Sliders") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 21f)
                verticalLineTo(14f)
                moveTo(4f, 10f)
                verticalLineTo(3f)
                moveTo(12f, 21f)
                verticalLineTo(12f)
                moveTo(12f, 8f)
                verticalLineTo(3f)
                moveTo(20f, 21f)
                verticalLineTo(16f)
                moveTo(20f, 12f)
                verticalLineTo(3f)
                moveTo(2f, 14f)
                horizontalLineTo(6f)
                moveTo(10f, 8f)
                horizontalLineTo(14f)
                moveTo(18f, 16f)
                horizontalLineTo(22f)
            }
        }
    }

    val Move2D: ImageVector by lazy {
        icon("Move2D") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                verticalLineTo(21f)
                moveTo(3f, 12f)
                horizontalLineTo(21f)
                moveTo(9f, 6f)
                lineTo(12f, 3f)
                lineTo(15f, 6f)
                moveTo(9f, 18f)
                lineTo(12f, 21f)
                lineTo(15f, 18f)
                moveTo(6f, 9f)
                lineTo(3f, 12f)
                lineTo(6f, 15f)
                moveTo(18f, 9f)
                lineTo(21f, 12f)
                lineTo(18f, 15f)
            }
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(18f, 6f)
                lineTo(6f, 18f)
                moveTo(6f, 6f)
                lineTo(18f, 18f)
            }
        }
    }


    val Clock: ImageVector by lazy {
        icon("Clock") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(12f, 3f)
                curveTo(16.97f, 3f, 21f, 7.03f, 21f, 12f)
                curveTo(21f, 16.97f, 16.97f, 21f, 12f, 21f)
                curveTo(7.03f, 21f, 3f, 16.97f, 3f, 12f)
                curveTo(3f, 7.03f, 7.03f, 3f, 12f, 3f)
                moveTo(12f, 7f)
                verticalLineTo(12f)
                lineTo(15.5f, 14f)
            }
        }
    }

    val MessageSquare: ImageVector by lazy {
        icon("MessageSquare") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 5f)
                horizontalLineTo(20f)
                verticalLineTo(16f)
                horizontalLineTo(9f)
                lineTo(4f, 20f)
                close()
                moveTo(8f, 9f)
                horizontalLineTo(16f)
                moveTo(8f, 12.5f)
                horizontalLineTo(13f)
            }
        }
    }

    val GitBranch: ImageVector by lazy {
        icon("GitBranch") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(7f, 4f)
                verticalLineTo(20f)
                moveTo(17f, 7f)
                curveTo(17f, 11f, 13f, 13f, 7f, 14f)
                moveTo(5f, 4f)
                horizontalLineTo(9f)
                moveTo(15f, 7f)
                horizontalLineTo(19f)
                moveTo(5f, 20f)
                horizontalLineTo(9f)
            }
        }
    }

    val RotateCcw: ImageVector by lazy {
        icon("RotateCcw") {
            path(stroke = strokeBrush, strokeLineWidth = STROKE, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
                moveTo(4f, 12f)
                curveTo(4f, 7.58f, 7.58f, 4f, 12f, 4f)
                curveTo(16.42f, 4f, 20f, 7.58f, 20f, 12f)
                curveTo(20f, 16.42f, 16.42f, 20f, 12f, 20f)
                curveTo(9.2f, 20f, 6.8f, 18.5f, 5.4f, 16.3f)
                moveTo(4f, 7f)
                verticalLineTo(12f)
                horizontalLineTo(9f)
            }
        }
    }

    private fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector {
        return ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply(block).build()
    }
}
