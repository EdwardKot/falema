package local.collage.workspace.workspaceui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import local.collage.workspace.composition.BackgroundColor
import local.collage.workspace.composition.CanvasMaterial
import local.collage.workspace.presetlibrary.LayoutExchange

/** Preview of a pasted layout before it is saved as a template (mirrors macOS `LayoutImportSheet`). */
@Composable
fun LayoutImportDialog(
    imported: LayoutExchange.Imported,
    placedPhotos: Int,
    onSave: (name: String, apply: Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val document = imported.document
    var name by remember(imported) { mutableStateOf(document.name) }
    val trimmed = name.trim()
    val canApply = placedPhotos <= document.frames.size

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("导入版式") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    LayoutPreview(document)
                }
                Text(
                    summary(document),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it.take(LayoutExchange.MAX_NAME_LENGTH) },
                    label = { Text("模板名称") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                imported.notices.forEach { notice ->
                    Text(
                        "· $notice",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!canApply) {
                    Text(
                        "当前页已放 $placedPhotos 张照片，多于这个版式的 ${document.frames.size} 个照片框，只能先存为模板。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = { onSave(trimmed, true) }, enabled = trimmed.isNotEmpty() && canApply) {
                Text("存为模板并应用")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("取消") }
                OutlinedButton(onClick = { onSave(trimmed, false) }, enabled = trimmed.isNotEmpty()) {
                    Text("存为模板")
                }
            }
        },
    )
}

@Composable
private fun LayoutPreview(document: LayoutExchange.Document) {
    val ratio = document.canvas.aspect.ratio.toFloat()
    val paper = (document.canvas.background ?: BackgroundColor.Paper).toComposeColor()
    val frameFill = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.22f)
    val frameStroke = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.4f)
    val border = MaterialTheme.colorScheme.outlineVariant
    Canvas(
        modifier = Modifier
            .heightIn(max = 220.dp)
            .aspectRatio(ratio)
            .clip(RoundedCornerShape(4.dp))
            .border(0.5.dp, border, RoundedCornerShape(4.dp)),
    ) {
        drawRect(paper)
        document.frames.forEach { frame ->
            val topLeft = Offset((frame.x * size.width).toFloat(), (frame.y * size.height).toFloat())
            val box = Size((frame.width * size.width).toFloat(), (frame.height * size.height).toFloat())
            drawRoundRect(frameFill, topLeft, box, CornerRadius(2.dp.toPx()))
            drawRoundRect(frameStroke, topLeft, box, CornerRadius(2.dp.toPx()), style = Stroke(0.75.dp.toPx()))
        }
    }
}

private fun summary(document: LayoutExchange.Document): String {
    fun short(value: Double) = if (value == Math.floor(value)) value.toLong().toString() else "%.2f".format(value)
    val aspect = document.canvas.aspect
    val parts = mutableListOf("画布 ${short(aspect.width)}:${short(aspect.height)}", "${document.frames.size} 个照片框")
    document.canvas.background?.let { parts += "底色 ${LayoutExchange.hex(it)}" }
    document.canvas.material?.takeIf { it != CanvasMaterial.Plain }?.let { parts += it.title }
    return parts.joinToString(" · ")
}
