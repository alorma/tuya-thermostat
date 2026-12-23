package com.alorma.caliu.designsystem.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alorma.caliu.designsystem.R
import com.alorma.caliu.designsystem.preview.CaliuPreviewTheme
import com.alorma.caliu.designsystem.preview.CaliuPreviews
import com.alorma.caliu.designsystem.theme.CaliuShapes
import com.alorma.caliu.designsystem.theme.CaliuSpacing
import com.alorma.caliu.designsystem.theme.CaliuType
import com.alorma.caliu.designsystem.theme.Mood

private val RowHeight = 64.dp

/** L'horari que es veu al programa, amb el seu estat a sota. Tocar-lo obre la llista d'horaris. */
@Composable
fun ScheduleSelector(
  name: String,
  status: String,
  clickLabel: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  enabled: Boolean = true,
  highlighted: Boolean = false,
) {
  val colors = MaterialTheme.colorScheme
  Surface(
    onClick = onClick,
    enabled = enabled,
    shape = CaliuShapes.control,
    color = colors.surfaceContainerHigh,
    contentColor = colors.onSurface,
    modifier = modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.heightIn(min = RowHeight).padding(horizontal = CaliuSpacing.l, vertical = CaliuSpacing.s),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(CaliuSpacing.s),
    ) {
      ScheduleLabel(name, status, highlighted, Modifier.weight(1f))
      Icon(
        painterResource(R.drawable.ic_keyboard_arrow_down),
        contentDescription = clickLabel,
        modifier = Modifier.size(24.dp),
      )
    }
  }
}

/** Una fila de la llista d'horaris, de selecció única. [trailing] és el menú d'opcions. */
@Composable
fun ScheduleOptionRow(
  name: String,
  status: String?,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  trailing: @Composable () -> Unit = {},
) {
  Row(
    modifier = modifier.fillMaxWidth().heightIn(min = RowHeight),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Row(
      modifier =
        Modifier
          .weight(1f)
          .heightIn(min = RowHeight)
          .selectable(selected = selected, onClick = onClick, role = Role.RadioButton),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(CaliuSpacing.l),
    ) {
      RadioButton(selected = selected, onClick = null)
      ScheduleLabel(name, status, highlighted = true)
    }
    trailing()
  }
}

@Composable
private fun ScheduleLabel(
  name: String,
  status: String?,
  highlighted: Boolean,
  modifier: Modifier = Modifier,
) {
  Column(modifier) {
    Text(
      name,
      style = CaliuType.button,
      color = MaterialTheme.colorScheme.onSurface,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
    )
    if (status != null) {
      Text(
        status,
        style = CaliuType.overline,
        color = if (highlighted) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@CaliuPreviews
@Composable
private fun SavedSchedulesPreview() {
  CaliuPreviewTheme(Mood.OFF) {
    Column(verticalArrangement = Arrangement.spacedBy(CaliuSpacing.section)) {
      ScheduleSelector("Normal", "Actiu", "", {}, highlighted = true)
      ScheduleSelector("Vacances", "No actiu", "", {})
      ScheduleOptionRow("Normal", "Actiu", selected = true, onClick = {})
      ScheduleOptionRow("Vacances", null, selected = false, onClick = {})
    }
  }
}
