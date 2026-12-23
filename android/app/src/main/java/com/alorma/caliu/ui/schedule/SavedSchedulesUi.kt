package com.alorma.caliu.ui.schedule

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.alorma.caliu.R
import com.alorma.caliu.designsystem.R as DsR
import com.alorma.caliu.designsystem.components.ScheduleOptionRow
import com.alorma.caliu.designsystem.components.ScheduleSelector
import com.alorma.caliu.designsystem.theme.CaliuSpacing
import com.alorma.caliu.designsystem.theme.CaliuType
import com.alorma.caliu.domain.SavedSchedule
import kotlinx.coroutines.launch

/** Els diàlegs i el full dels horaris desats. Només n'hi ha un d'obert alhora. */
internal sealed interface SchedulesDialog {
  data object Pick : SchedulesDialog

  data object SaveAs : SchedulesDialog

  /** Posar nom al programa del termòstat abans d'activar-ne un altre. */
  data object SaveDevice : SchedulesDialog

  data object Activate : SchedulesDialog

  data class Rename(
    val schedule: SavedSchedule,
  ) : SchedulesDialog

  data class Delete(
    val schedule: SavedSchedule,
  ) : SchedulesDialog

  /** Es vol veure [id] però hi ha canvis sense desar. */
  data class DiscardAndView(
    val id: String?,
  ) : SchedulesDialog
}

/** L'horari que es veu i què s'hi pot fer: activar-lo si no és al termòstat, o desar-lo si encara no té nom. */
@Composable
internal fun ScheduleHeader(
  state: ScheduleUiState.Editing,
  onPick: () -> Unit,
  onActivate: () -> Unit,
  onSaveAs: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val viewed = state.viewed
  Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(CaliuSpacing.s)) {
    ScheduleSelector(
      name = viewed?.name ?: stringResource(R.string.schedules_unsaved),
      status =
        stringResource(
          when {
            viewed == null -> R.string.schedules_on_thermostat
            state.viewingDevice -> R.string.schedules_active
            else -> R.string.schedules_inactive
          },
        ),
      clickLabel = stringResource(R.string.schedules_pick),
      onClick = onPick,
      enabled = !state.saving,
      highlighted = state.viewingDevice,
    )
    val buttonModifier = Modifier.fillMaxWidth().height(48.dp)
    if (viewed == null) {
      FilledTonalButton(onClick = onSaveAs, enabled = !state.saving, modifier = buttonModifier) {
        Text(stringResource(R.string.schedules_save_as), style = CaliuType.button)
      }
    } else if (!state.viewingDevice) {
      Button(onClick = onActivate, enabled = !state.saving, modifier = buttonModifier) {
        Text(stringResource(R.string.schedules_activate), style = CaliuType.button)
      }
    }
  }
}

@Composable
internal fun SchedulesDialogs(
  dialog: SchedulesDialog?,
  state: ScheduleUiState.Editing,
  viewModel: ScheduleViewModel,
  onDialogChange: (SchedulesDialog?) -> Unit,
) {
  val dismiss = { onDialogChange(null) }
  when (dialog) {
    null -> Unit
    SchedulesDialog.Pick ->
      SchedulesSheet(
        state = state,
        onView = { id ->
          if (state.hasChanges && id != state.viewedId) {
            onDialogChange(SchedulesDialog.DiscardAndView(id))
          } else {
            if (id != state.viewedId) viewModel.view(id)
            dismiss()
          }
        },
        onDialogChange = onDialogChange,
      )
    SchedulesDialog.SaveAs ->
      NameDialog(
        title = stringResource(R.string.schedules_save_as),
        isAvailable = state.schedules::isNameAvailable,
        onConfirm = {
          viewModel.saveAs(it)
          dismiss()
        },
        onDismiss = dismiss,
      )
    // En desar-lo es torna a la confirmació, que ja no avisa que es perdrà res
    SchedulesDialog.SaveDevice ->
      NameDialog(
        title = stringResource(R.string.schedules_save_device_title),
        isAvailable = state.schedules::isNameAvailable,
        onConfirm = {
          viewModel.saveDeviceAs(it)
          onDialogChange(SchedulesDialog.Activate)
        },
        onDismiss = { onDialogChange(SchedulesDialog.Activate) },
      )
    is SchedulesDialog.Rename ->
      NameDialog(
        title = stringResource(R.string.schedules_rename),
        initial = dialog.schedule.name,
        isAvailable = { state.schedules.isNameAvailable(it, exceptId = dialog.schedule.id) },
        onConfirm = {
          viewModel.rename(dialog.schedule.id, it)
          dismiss()
        },
        onDismiss = dismiss,
      )
    is SchedulesDialog.Delete ->
      ConfirmDialog(
        title = stringResource(R.string.schedules_delete_title, dialog.schedule.name),
        confirm = stringResource(R.string.schedules_delete),
        onConfirm = {
          viewModel.delete(dialog.schedule.id)
          dismiss()
        },
        onDismiss = dismiss,
      )
    SchedulesDialog.Activate ->
      ConfirmDialog(
        title = stringResource(R.string.schedules_activate_title, state.viewed?.name.orEmpty()),
        body =
          stringResource(
            if (state.deviceUnsaved) R.string.schedules_activate_unsaved_body else R.string.schedules_activate_body,
          ),
        confirm = stringResource(R.string.schedules_activate),
        enabled = !state.saving,
        onConfirm = {
          viewModel.activate()
          dismiss()
        },
        onDismiss = dismiss,
        extra =
          if (state.deviceUnsaved) {
            stringResource(R.string.schedules_save_first) to { onDialogChange(SchedulesDialog.SaveDevice) }
          } else {
            null
          },
      )
    is SchedulesDialog.DiscardAndView ->
      DiscardDialog(
        onDiscard = {
          viewModel.view(dialog.id)
          dismiss()
        },
        onKeepEditing = dismiss,
      )
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SchedulesSheet(
  state: ScheduleUiState.Editing,
  onView: (String?) -> Unit,
  onDialogChange: (SchedulesDialog?) -> Unit,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val scope = rememberCoroutineScope()

  fun close(then: () -> Unit) {
    scope.launch { sheetState.hide() }.invokeOnCompletion { then() }
  }

  ModalBottomSheet(
    onDismissRequest = { onDialogChange(null) },
    sheetState = sheetState,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    SchedulesSheetContent(
      state = state,
      onView = { id -> close { onView(id) } },
      onSaveAs = { close { onDialogChange(SchedulesDialog.SaveAs) } },
      onRename = { close { onDialogChange(SchedulesDialog.Rename(it)) } },
      onDelete = { close { onDialogChange(SchedulesDialog.Delete(it)) } },
    )
  }
}

/** El contingut del full d'horaris, a part perquè les previews el puguin pintar sense el full. */
@Composable
internal fun SchedulesSheetContent(
  state: ScheduleUiState.Editing,
  onView: (String?) -> Unit,
  onSaveAs: () -> Unit,
  onRename: (SavedSchedule) -> Unit,
  onDelete: (SavedSchedule) -> Unit,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier =
      modifier
        .fillMaxWidth()
        .verticalScroll(rememberScrollState())
        .padding(horizontal = CaliuSpacing.l)
        .padding(bottom = CaliuSpacing.l),
  ) {
    Text(
      text = stringResource(R.string.schedules_title),
      style = CaliuType.stateTitle,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.padding(bottom = CaliuSpacing.s),
    )
    if (state.activeId == null) {
      ScheduleOptionRow(
        name = stringResource(R.string.schedules_unsaved),
        status = stringResource(R.string.schedules_on_thermostat),
        selected = state.viewedId == null,
        onClick = { onView(null) },
      )
    }
    state.schedules.items.forEach { schedule ->
      val active = schedule.id == state.activeId
      ScheduleOptionRow(
        name = schedule.name,
        status = if (active) stringResource(R.string.schedules_active) else null,
        selected = schedule.id == state.viewedId,
        onClick = { onView(schedule.id) },
        trailing = {
          ScheduleMenu(
            name = schedule.name,
            canDelete = !active,
            onRename = { onRename(schedule) },
            onDelete = { onDelete(schedule) },
          )
        },
      )
    }
    FilledTonalButton(
      onClick = onSaveAs,
      modifier = Modifier.fillMaxWidth().padding(top = CaliuSpacing.l).height(48.dp),
    ) {
      Text(stringResource(R.string.schedules_save_as), style = CaliuType.button)
    }
  }
}

@Composable
private fun ScheduleMenu(
  name: String,
  canDelete: Boolean,
  onRename: () -> Unit,
  onDelete: () -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }) {
      Icon(
        painterResource(DsR.drawable.ic_more_vert),
        contentDescription = stringResource(R.string.schedules_options, name),
      )
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      DropdownMenuItem(
        text = { Text(stringResource(R.string.schedules_rename)) },
        onClick = {
          expanded = false
          onRename()
        },
      )
      DropdownMenuItem(
        text = { Text(stringResource(R.string.schedules_delete)) },
        enabled = canDelete,
        onClick = {
          expanded = false
          onDelete()
        },
      )
    }
  }
}

@Composable
private fun NameDialog(
  title: String,
  isAvailable: (String) -> Boolean,
  onConfirm: (String) -> Unit,
  onDismiss: () -> Unit,
  initial: String = "",
) {
  var name by rememberSaveable { mutableStateOf(initial) }
  val available = isAvailable(name)
  val taken = name.isNotBlank() && !available
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text(stringResource(R.string.schedules_name)) },
        singleLine = true,
        isError = taken,
        supportingText = if (taken) ({ Text(stringResource(R.string.schedules_name_taken)) }) else null,
        keyboardOptions =
          KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { if (available) onConfirm(name) }),
      )
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(name) }, enabled = available) {
        Text(stringResource(R.string.schedule_save), style = CaliuType.button)
      }
    },
    dismissButton = { CancelButton(onDismiss) },
  )
}

/** [extra] és una tercera acció, amb el text i què fa. */
@Composable
private fun ConfirmDialog(
  title: String,
  confirm: String,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
  body: String? = null,
  enabled: Boolean = true,
  extra: Pair<String, () -> Unit>? = null,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = body?.let { { Text(it) } },
    confirmButton = {
      TextButton(onClick = onConfirm, enabled = enabled) { Text(confirm, style = CaliuType.button) }
    },
    dismissButton = {
      CancelButton(onDismiss)
      extra?.let { (text, onClick) ->
        TextButton(onClick = onClick, enabled = enabled) { Text(text, style = CaliuType.button) }
      }
    },
  )
}

@Composable
private fun CancelButton(onClick: () -> Unit) {
  TextButton(onClick = onClick) { Text(stringResource(R.string.action_cancel), style = CaliuType.button) }
}
