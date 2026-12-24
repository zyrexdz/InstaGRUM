package com.instagrum.local.ui

import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

// Draw these at the same optical weight, with round caps and 2dp breathing room.
private fun outline(name: String, trace: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit) =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.White), strokeLineWidth = 1.65f, strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round, pathBuilder = trace)
    }.build()

internal val ViewsOutline = outline("Views") {
    moveTo(2f, 13f)
    curveTo(5f, 3f, 19f, 3f, 22f, 13f)
    moveTo(16f, 14f)
    curveTo(16f, 8.7f, 8f, 8.7f, 8f, 14f)
    curveTo(8f, 19.3f, 16f, 19.3f, 16f, 14f)
    moveTo(10f, 14f); horizontalLineTo(14f)
    moveTo(12f, 12f); verticalLineTo(16f)
}
internal val PlaneOutline = outline("Plane") {
    moveTo(2f, 3.5f); lineTo(22f, 3.5f); lineTo(14f, 21f); lineTo(10f, 12f); close()
    moveTo(10f, 12f); lineTo(22f, 3.5f)
}
internal val CameraOutline = outline("Video") {
    moveTo(5f, 5f); horizontalLineTo(13f); quadTo(16f, 5f, 16f, 8f)
    verticalLineTo(16f); quadTo(16f, 19f, 13f, 19f); horizontalLineTo(5f)
    quadTo(2f, 19f, 2f, 16f); verticalLineTo(8f); quadTo(2f, 5f, 5f, 5f); close()
    moveTo(16f, 10f); lineTo(22f, 6.5f); verticalLineTo(17.5f); lineTo(16f, 14f)
}
internal val MicOutline = outline("Mic") {
    moveTo(9f, 5f); curveTo(9f, 1f, 15f, 1f, 15f, 5f); verticalLineTo(12f)
    curveTo(15f, 16f, 9f, 16f, 9f, 12f); close()
    moveTo(5.5f, 11f); curveTo(5.5f, 21f, 18.5f, 21f, 18.5f, 11f)
    moveTo(12f, 18.5f); verticalLineTo(22f); moveTo(9f, 22f); horizontalLineTo(15f)
}
internal val FlipOutline = outline("Flip") {
    moveTo(3f, 10f); curveTo(5f, 2f, 15f, 1f, 21f, 8f)
    verticalLineTo(3f); moveTo(21f, 8f); horizontalLineTo(16f)
    moveTo(21f, 14f); curveTo(19f, 22f, 9f, 23f, 3f, 16f)
    verticalLineTo(21f); moveTo(3f, 16f); horizontalLineTo(8f)
}
internal val PeopleOutline = outline("People") {
    moveTo(11f, 8f); curveTo(11f, 3.5f, 4f, 3.5f, 4f, 8f); curveTo(4f, 12.5f, 11f, 12.5f, 11f, 8f)
    moveTo(1.5f, 19.5f); curveTo(1.5f, 12f, 14f, 12f, 14f, 19.5f)
    moveTo(15f, 5f); curveTo(20f, 5f, 20f, 11f, 15f, 11f)
    moveTo(16f, 14f); quadTo(22f, 14f, 22f, 19.5f)
}

internal val CommentOutline = outline("Comment") {
    moveTo(21.5f, 11.6f)
    curveTo(21.5f, 6.4f, 17.2f, 2.3f, 12f, 2.3f)
    curveTo(6.6f, 2.3f, 2.5f, 6.3f, 2.5f, 11.6f)
    curveTo(2.5f, 18.5f, 9.5f, 23.2f, 15.9f, 20f)
    lineTo(21.8f, 21.6f); lineTo(20f, 16.3f)
    quadTo(21.5f, 14.2f, 21.5f, 11.6f); close()
}
internal val SaveOutline = outline("Bookmark") {
    moveTo(4f, 2.5f); horizontalLineTo(20f); verticalLineTo(21.5f)
    lineTo(12f, 15.7f); lineTo(4f, 21.5f); close()
}
internal val SearchOutline = outline("Search") {
    moveTo(18.5f, 10.5f)
    curveTo(18.5f, -.2f, 2.5f, -.2f, 2.5f, 10.5f)
    curveTo(2.5f, 21.2f, 18.5f, 21.2f, 18.5f, 10.5f)
    moveTo(16.4f, 16.4f); lineTo(22f, 22f)
}
internal val HeartOutline = outline("Heart") {
    moveTo(12f, 6.4f)
    curveTo(6.6f, -1.5f, -1.7f, 6.8f, 3.9f, 14f)
    quadTo(6.4f, 17.2f, 12f, 21.1f)
    quadTo(17.6f, 17.2f, 20.1f, 14f)
    curveTo(25.7f, 6.8f, 17.4f, -1.5f, 12f, 6.4f); close()
}
