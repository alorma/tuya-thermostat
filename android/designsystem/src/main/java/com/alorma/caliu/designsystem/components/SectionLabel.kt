package com.alorma.caliu.designsystem.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alorma.caliu.designsystem.preview.CaliuPreviewTheme
import com.alorma.caliu.designsystem.preview.CaliuPreviews
import com.alorma.caliu.designsystem.theme.CaliuSpacing
import com.alorma.caliu.designsystem.theme.CaliuType

/** Títol petit damunt d'una secció: sagnat 8 dp i a 8 dp de la targeta. */
@Composable
fun SectionLabel(
  text: String,
  modifier: Modifier = Modifier,
) {
  Text(
    text = text,
    style = CaliuType.sectionLabel,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    modifier =
      modifier
        .padding(start = CaliuSpacing.s, bottom = CaliuSpacing.s)
        .semantics { heading() },
  )
}

/**
 * Una secció de la pantalla: el títol i el contingut a sota. Amb [actionLabel], un botó de text a la dreta del títol
 * («Edita»), que no fa més alta la fila del títol: es centra amb el text i en sobresurt. Amb [badge], una etiqueta al
 * costat del títol, que es retalla si no hi cap.
 */
@Composable
fun Section(
  label: String,
  modifier: Modifier = Modifier,
  actionLabel: String? = null,
  badge: String? = null,
  onAction: () -> Unit = {},
  content: @Composable () -> Unit,
) {
  Column(modifier = modifier) {
    if (actionLabel == null) {
      SectionLabel(label)
    } else {
      SectionHeader(label = label, badge = badge, actionLabel = actionLabel, onAction = onAction)
    }
    content()
  }
}

@Composable
private fun SectionHeader(
  label: String,
  badge: String?,
  actionLabel: String,
  onAction: () -> Unit,
) {
  Layout(
    content = {
      SectionLabel(label)
      TextButton(onClick = onAction) {
        Text(actionLabel, style = CaliuType.sectionLabel)
      }
      if (badge != null) SectionBadge(badge)
    },
  ) { measurables, constraints ->
    val loose = constraints.copy(minWidth = 0, minHeight = 0)
    val action = measurables[1].measure(loose)
    val title = measurables[0].measure(loose.copy(maxWidth = (constraints.maxWidth - action.width).coerceAtLeast(0)))
    val gap = CaliuSpacing.s.roundToPx()
    val badgeWidth = (constraints.maxWidth - action.width - title.width - 2 * gap).coerceAtLeast(0)
    val tag = measurables.getOrNull(2)?.measure(loose.copy(maxWidth = badgeWidth))
    val width = constraints.maxWidth
    layout(width, title.height) {
      title.place(0, 0)
      // El centre del botó, al centre del text (el títol porta 8 dp de marge a sota)
      val textCenter = (title.height - CaliuSpacing.s.roundToPx()) / 2
      action.place(width - action.width, textCenter - action.height / 2)
      tag?.place(title.width + gap, textCenter - tag.height / 2)
    }
  }
}

@Composable
private fun SectionBadge(text: String) {
  Surface(
    shape = CircleShape,
    color = MaterialTheme.colorScheme.primaryContainer,
    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
  ) {
    Text(
      text = text,
      style = CaliuType.overline,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
    )
  }
}

@CaliuPreviews
@Composable
private fun SectionLabelPreview() {
  CaliuPreviewTheme {
    Column {
      SectionLabel("Temperatura actual")
      Section("Programa d'avui", actionLabel = "Edita") {}
      Section("Programa d'avui", actionLabel = "Edita", badge = "Vacances") {}
    }
  }
}
