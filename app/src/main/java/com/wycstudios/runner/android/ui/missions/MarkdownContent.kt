package com.wycstudios.runner.android.ui.missions

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wycstudios.runner.android.ui.components.RunnerIcons
import com.wycstudios.runner.android.ui.onboarding.ExternalLinks
import com.wycstudios.runner.android.ui.theme.RunnerColors
import com.wycstudios.runner.android.ui.theme.RunnerThemeTokens
import kotlinx.coroutines.delay

@Composable
fun MarkdownContent(
    markdown: String,
    modifier: Modifier = Modifier,
    baseTextStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    textColor: Color = RunnerThemeTokens.colors.fg,
) {
    val blocks = remember(markdown) { MarkdownParser.parse(markdown) }
    val colors = RunnerThemeTokens.colors
    val context = LocalContext.current

    SelectionContainer {
        Column(
            modifier = modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (block in blocks) {
                MarkdownBlockView(
                    block = block,
                    colors = colors,
                    baseTextStyle = baseTextStyle,
                    textColor = textColor,
                    onOpenLink = { url -> ExternalLinks.openInCustomTab(context, url) },
                    onCopyCode = { code -> ExternalLinks.copyToClipboard(context, "Code", code) },
                )
            }
        }
    }
}

@Composable
private fun MarkdownBlockView(
    block: MarkdownBlock,
    colors: RunnerColors,
    baseTextStyle: TextStyle,
    textColor: Color,
    onOpenLink: (String) -> Unit,
    onCopyCode: (String) -> Unit,
) {
    when (block) {
        is MarkdownBlock.Heading -> {
            val headingStyle = when (block.level) {
                1 -> MaterialTheme.typography.titleLarge
                2 -> MaterialTheme.typography.titleMedium
                3 -> MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                else -> baseTextStyle.copy(fontWeight = FontWeight.SemiBold)
            }
            Text(
                text = buildInlineAnnotatedString(block.inlines, colors, onOpenLink),
                style = headingStyle,
                color = textColor,
            )
        }

        is MarkdownBlock.Paragraph -> {
            Text(
                text = buildInlineAnnotatedString(block.inlines, colors, onOpenLink),
                style = baseTextStyle,
                color = textColor,
            )
        }

        is MarkdownBlock.BulletList -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (item in block.items) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "•",
                            style = baseTextStyle.copy(fontWeight = FontWeight.SemiBold),
                            color = colors.fg3,
                        )
                        Text(
                            text = buildInlineAnnotatedString(item, colors, onOpenLink),
                            style = baseTextStyle,
                            color = textColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        is MarkdownBlock.OrderedList -> {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                block.items.forEachIndexed { idx, item ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "${block.start + idx}.",
                            style = baseTextStyle,
                            color = colors.fg3,
                        )
                        Text(
                            text = buildInlineAnnotatedString(item, colors, onOpenLink),
                            style = baseTextStyle,
                            color = textColor,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        is MarkdownBlock.BlockQuote -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .width(2.5.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(colors.lineStrong),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (inner in block.blocks) {
                        MarkdownBlockView(
                            block = inner,
                            colors = colors,
                            baseTextStyle = baseTextStyle,
                            textColor = colors.fg2,
                            onOpenLink = onOpenLink,
                            onCopyCode = onCopyCode,
                        )
                    }
                }
            }
        }

        is MarkdownBlock.CodeBlock -> {
            FencedCodeBlockCard(
                language = block.language,
                code = block.code,
                colors = colors,
                onCopy = { onCopyCode(block.code) },
            )
        }

        is MarkdownBlock.Table -> {
            MarkdownTableCard(
                table = block,
                colors = colors,
                baseTextStyle = baseTextStyle,
                onOpenLink = onOpenLink,
            )
        }

        MarkdownBlock.ThematicBreak -> {
            HorizontalDivider(
                thickness = 1.dp,
                color = colors.line,
                modifier = Modifier.padding(vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun FencedCodeBlockCard(
    language: String?,
    code: String,
    colors: RunnerColors,
    onCopy: () -> Unit,
) {
    var copied by remember(code) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_800L)
            copied = false
        }
    }

    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (colors.isLight) colors.raised else colors.sidebar)
            .border(1.dp, colors.line, shape),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(colors.panel)
                .padding(horizontal = 12.dp, vertical = 7.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = language?.ifBlank { null } ?: "code",
                style = MaterialTheme.typography.labelMedium.copy(fontFamily = FontFamily.Monospace),
                color = colors.fg3,
            )
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable {
                        onCopy()
                        copied = true
                    }
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = if (copied) RunnerIcons.Check else RunnerIcons.Copy,
                    contentDescription = "Copy code",
                    tint = if (copied) colors.accent else colors.fg2,
                    modifier = Modifier.size(13.dp),
                )
                Text(
                    text = if (copied) "Copied" else "Copy",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (copied) colors.accent else colors.fg2,
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = colors.line)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                text = code,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 12.5.sp,
                    lineHeight = 18.sp,
                ),
                color = colors.fg,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun MarkdownTableCard(
    table: MarkdownBlock.Table,
    colors: RunnerColors,
    baseTextStyle: TextStyle,
    onOpenLink: (String) -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    val colCount = table.headers.size.coerceAtLeast(1)
    val wideTable = colCount >= 4

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.panel)
            .border(1.dp, colors.line, shape)
            .let { if (wideTable) it.horizontalScroll(rememberScrollState()) else it },
    ) {
        Column(modifier = if (wideTable) Modifier else Modifier.fillMaxWidth()) {
            // Header row
            Row(
                modifier = (if (wideTable) Modifier else Modifier.fillMaxWidth())
                    .background(colors.raised)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                table.headers.forEachIndexed { colIdx, headerInlines ->
                    val align = table.alignments.getOrElse(colIdx) { TableAlignment.Left }
                    val colModifier = if (wideTable) {
                        Modifier.width(124.dp)
                    } else {
                        Modifier.weight(if (colIdx == 0) 1.3f else 1f)
                    }
                    Text(
                        text = buildInlineAnnotatedString(headerInlines, colors, onOpenLink),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontWeight = FontWeight.Medium,
                            fontFamily = if (align == TableAlignment.Right) FontFamily.Monospace else FontFamily.Default,
                        ),
                        color = colors.fg2,
                        textAlign = align.toTextAlign(),
                        modifier = colModifier,
                    )
                }
            }

            table.rows.forEachIndexed { rowIdx, cells ->
                HorizontalDivider(thickness = 1.dp, color = colors.line)
                Row(
                    modifier = (if (wideTable) Modifier else Modifier.fillMaxWidth())
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    for (colIdx in 0 until colCount) {
                        val cellInlines = cells.getOrElse(colIdx) { emptyList() }
                        val align = table.alignments.getOrElse(colIdx) { TableAlignment.Left }
                        val isLastCol = colIdx == colCount - 1 && colCount >= 2
                        val colModifier = if (wideTable) {
                            Modifier.width(124.dp)
                        } else {
                            Modifier.weight(if (colIdx == 0) 1.3f else 1f)
                        }
                        Text(
                            text = buildInlineAnnotatedString(cellInlines, colors, onOpenLink),
                            style = baseTextStyle.copy(
                                fontSize = 13.sp,
                                fontFamily = if (align == TableAlignment.Right) FontFamily.Monospace else FontFamily.Default,
                                fontWeight = if (isLastCol && align == TableAlignment.Right) FontWeight.Medium else FontWeight.Normal,
                            ),
                            color = if (colIdx == 0 || isLastCol) colors.fg else colors.fg2,
                            textAlign = align.toTextAlign(),
                            modifier = colModifier,
                        )
                    }
                }
            }
        }
    }
}

private fun TableAlignment.toTextAlign(): TextAlign = when (this) {
    TableAlignment.Left -> TextAlign.Start
    TableAlignment.Center -> TextAlign.Center
    TableAlignment.Right -> TextAlign.End
}

private fun buildInlineAnnotatedString(
    inlines: List<MarkdownInline>,
    colors: RunnerColors,
    onOpenLink: (String) -> Unit,
): AnnotatedString = buildAnnotatedString {
    fun appendInline(node: MarkdownInline) {
        when (node) {
            is MarkdownInline.Text -> append(node.text)
            is MarkdownInline.Bold -> {
                pushStyle(SpanStyle(fontWeight = FontWeight.SemiBold))
                node.children.forEach(::appendInline)
                pop()
            }
            is MarkdownInline.Italic -> {
                pushStyle(SpanStyle(fontStyle = FontStyle.Italic))
                node.children.forEach(::appendInline)
                pop()
            }
            is MarkdownInline.Strikethrough -> {
                pushStyle(SpanStyle(textDecoration = TextDecoration.LineThrough, color = colors.fg3))
                node.children.forEach(::appendInline)
                pop()
            }
            is MarkdownInline.Code -> {
                pushStyle(
                    SpanStyle(
                        fontFamily = FontFamily.Monospace,
                        background = colors.raised,
                        color = colors.fg,
                        fontSize = 13.sp,
                    ),
                )
                append(" ${node.code} ")
                pop()
            }
            is MarkdownInline.Link -> {
                pushLink(
                    LinkAnnotation.Clickable(
                        tag = "url",
                        styles = TextLinkStyles(
                            style = SpanStyle(
                                color = colors.accent,
                                fontWeight = FontWeight.Medium,
                            ),
                        ),
                        linkInteractionListener = { onOpenLink(node.url) },
                    ),
                )
                append(node.label)
                pop()
            }
        }
    }
    inlines.forEach(::appendInline)
}
