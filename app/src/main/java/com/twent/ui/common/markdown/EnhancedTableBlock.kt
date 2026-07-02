package com.twent.ui.common.markdown

import com.twent.util.AppLogger
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text

import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.twent.R

private const val TAG = "TableBlock"

/**
 *
 */
@Composable
fun EnhancedTableBlock(
    tableContent: String,
    modifier: Modifier = Modifier,
    textColor: Color = MaterialTheme.colorScheme.onSurface
) {
    val componentId = remember { "table-${System.identityHashCode(tableContent)}" }
    AppLogger.d(TAG, "tablecomponentinitialize: id=$componentId, contentlong=${tableContent.length}")
    
    val borderColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.5f)
    val headerBackground = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f)
    
    val horizontalScrollState = rememberScrollState()
    
    // parsetablecontent
    val tableData by remember(tableContent) {
        derivedStateOf<TableData> {
            parseTable(tableContent)
        }
    }
    
    if (tableData.rows.isEmpty()) {
        return
    }
    
    val density = LocalDensity.current
    val textMeasurer = rememberTextMeasurer()
    val baseTextStyle = MaterialTheme.typography.bodyMedium
    
    val columnWidths = remember(tableData, density, baseTextStyle) {
        if (tableData.rows.isEmpty()) {
            emptyList()
        } else {
            val columnCount = tableData.rows.maxOf { it.size }
            
            val widths = MutableList(columnCount) { 80.dp }
            
            tableData.rows.forEachIndexed { rowIndex, row ->
                val isHeaderRow = rowIndex == 0 && tableData.hasHeader
                val rowTextStyle: TextStyle = if (isHeaderRow) {
                    baseTextStyle.copy(fontWeight = FontWeight.Bold)
                } else {
                    baseTextStyle
                }

                row.forEachIndexed { colIndex, cell ->
                    val maxLineWidthPx =
                        cell
                            .split('\n')
                            .maxOfOrNull { line ->
                                textMeasurer
                                    .measure(
                                        text = AnnotatedString(line),
                                        style = rowTextStyle,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    .size
                                    .width
                            }
                            ?: 0

                    val measuredWidthDp = with(density) { maxLineWidthPx.toDp() }
                    val cellMinWidth = (measuredWidthDp + 16.dp).coerceAtLeast(80.dp)
                    if (colIndex < widths.size && cellMinWidth > widths[colIndex]) {
                        widths[colIndex] = cellMinWidth
                    }
                }
            }
            
            widths
        }
    }
    
    val tableBlockDesc = stringResource(R.string.table_block)
    
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics { contentDescription = tableBlockDesc },
        shape = RoundedCornerShape(4.dp),
        color = Color.Transparent
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp)
                .border(
                    width = 1.dp,
                    color = borderColor,
                    shape = RoundedCornerShape(4.dp)
                )
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(horizontalScrollState)
            ) {
                Column(modifier = Modifier.wrapContentWidth(unbounded = true)) {
                    tableData.rows.forEachIndexed { rowIndex, row ->
                        val isHeader = rowIndex == 0 && tableData.hasHeader
                        
                        val rowKey = "$componentId-row-$rowIndex-${row.joinToString("").hashCode()}"
                        
                        androidx.compose.runtime.key(rowKey) {
                            Row(
                                modifier = Modifier
                                    .then(
                                        if (isHeader) Modifier.background(headerBackground) else Modifier
                                    )
                                    .height(IntrinsicSize.Min)
                            ) {
                                row.forEachIndexed { colIndex, cell ->
                                    val columnWidth = if (colIndex < columnWidths.size) {
                                        columnWidths[colIndex]
                                    } else {
                                        80.dp // defaultwide
                                    }
                                    
                                    Box(
                                        modifier = Modifier
                                            .width(columnWidth)
                                            .fillMaxHeight()
                                            .border(width = 0.5.dp, color = borderColor)
                                            .padding(8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = cell,
                                            color = textColor,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = if (isHeader) FontWeight.Bold else FontWeight.Normal,
                                            textAlign = TextAlign.Center,
                                            softWrap = false
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 */
private data class TableData(
    val rows: List<List<String>>,
    val hasHeader: Boolean
)

/**
 * parseMarkdowntablecontent
 */
private fun parseTable(content: String): TableData {
    fun isHeaderSeparatorLine(line: String): Boolean {
        return line.trim().matches(
            Regex("^\\s*\\|?\\s*[-:]+\\s*(\\|\\s*[-:]+\\s*)+\\|?\\s*$")
        )
    }

    fun parseCells(line: String): MutableList<String> {
        val trimmed = line.trim()
        var parts = trimmed.split('|').toMutableList()
        if (trimmed.startsWith("|")) {
            parts = parts.drop(1).toMutableList()
        }
        if (trimmed.endsWith("|") && parts.isNotEmpty()) {
            parts.removeAt(parts.lastIndex)
        }
        return parts
            .map { it.trim().replace(Regex("(?i)<br\\s*/?>"), "\n") }
            .toMutableList()
    }

    val lines = content.lines().filter { it.trim().isNotEmpty() && it.contains('|') }

    if (lines.isEmpty()) {
        return TableData(emptyList(), false)
    }

    val hasHeader = lines.size > 1 && isHeaderSeparatorLine(lines[1])

    val rawRows = mutableListOf<MutableList<String>>()
    var maxColumns = 0

    lines.forEachIndexed { index, line ->
        if (index == 1 && hasHeader) {
            return@forEachIndexed
        }

        val cells = parseCells(line)
        maxColumns = maxOf(maxColumns, cells.size)
        rawRows.add(cells)
    }

    val rows = rawRows.map { row ->
        while (row.size < maxColumns) {
            row.add("")
        }
        row.toList()
    }

    return TableData(rows, hasHeader)
}