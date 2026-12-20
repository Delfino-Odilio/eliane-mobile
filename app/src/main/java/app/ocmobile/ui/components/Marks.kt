package app.ocmobile.ui.components

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import app.ocmobile.ui.theme.MarkFamily
import app.ocmobile.ui.theme.Oc

/**
 * A wordmark in the almost manner: Red Hat Display Bold, lowercase, tight, the last letter pale, as if
 * the word were almost written.
 */
@Composable
fun Mark(word: String, size: TextUnit, modifier: Modifier = Modifier, ink: Color = Oc.c.text, faint: Color = Oc.c.textDim.copy(alpha = 0.55f)) {
    Text(
        buildAnnotatedString {
            append(word.dropLast(1))
            withStyle(SpanStyle(color = faint)) { append(word.takeLast(1)) }
        },
        modifier, color = ink, fontSize = size, fontFamily = MarkFamily, letterSpacing = (-0.03).em, maxLines = 1,
    )
}

@Composable
fun CloudMark(size: TextUnit, modifier: Modifier = Modifier) = Mark("Eliane", size, modifier)

@Composable
fun AlmostMark(size: TextUnit, modifier: Modifier = Modifier, ink: Color = Oc.c.text) = Mark("Eliane", size, modifier, ink)
