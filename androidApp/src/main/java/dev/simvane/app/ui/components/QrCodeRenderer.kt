package dev.simvane.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import dev.simvane.app.ui.theme.SimvanePalette
import dev.simvane.app.ui.theme.SimvaneType
import dev.simvane.app.ui.theme.simvaneColors

/**
 * Pure Compose Canvas deterministic vector QR matrix renderer.
 * Renders crisp dark modules (`DarkGround`) on a `LightSurface` quiet-zone container
 * with 22dp quiet zone inside a 212dp frame and clamped cell geometry.
 */
@Composable
fun QrCodeRenderer(
    qrPayload: String,
    modifier: Modifier = Modifier,
    size: Dp = 212.dp,
    isPreviewMode: Boolean = false,
) {
    val c = simvaneColors
    val matrix = remember(qrPayload) { buildQrMatrix(qrPayload) }
    val quietZone = 22.dp

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(SimvanePalette.ContainerRadius))
                .background(SimvanePalette.LightSurface)
                .border(1.dp, c.lineStrong, RoundedCornerShape(SimvanePalette.ContainerRadius))
                .padding(quietZone)
                .semantics {
                    testTag = "qris_code_matrix"
                    contentDescription = if (isPreviewMode) {
                        "Preview QRIS payment code"
                    } else {
                        "QRIS payment code"
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.size((size - quietZone * 2).coerceAtLeast(64.dp))) {
                val n = matrix.size
                val cell = this.size.width / n
                val dark = SimvanePalette.DarkGround
                for (row in 0 until n) {
                    for (col in 0 until n) {
                        if (matrix[row][col]) {
                            val left = col * cell
                            val top = row * cell
                            val right = ((col + 1) * cell + 0.4f).coerceAtMost(this.size.width)
                            val bottom = ((row + 1) * cell + 0.4f).coerceAtMost(this.size.height)
                            drawRect(
                                color = dark,
                                topLeft = Offset(left, top),
                                size = Size(
                                    width = (right - left).coerceAtLeast(0f),
                                    height = (bottom - top).coerceAtLeast(0f),
                                ),
                            )
                        }
                    }
                }
            }
        }

        if (isPreviewMode) {
            Text(
                text = "Preview QR (copy payload to test)",
                color = c.inkMuted,
                style = SimvaneType.caption,
            )
        }
    }
}

/**
 * Encodes [payload] into a spec-compliant ISO/IEC 18004 QR Code boolean matrix (ECC level M, UTF-8, margin 0).
 */
internal fun buildQrMatrix(payload: String): Array<BooleanArray> {
    val safePayload = payload.ifEmpty { " " }
    val hints = mapOf(
        EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to 0,
    )
    val bitMatrix = QRCodeWriter().encode(safePayload, BarcodeFormat.QR_CODE, 0, 0, hints)
    val width = bitMatrix.width
    val height = bitMatrix.height
    return Array(height) { row ->
        BooleanArray(width) { col -> bitMatrix.get(col, row) }
    }
}
