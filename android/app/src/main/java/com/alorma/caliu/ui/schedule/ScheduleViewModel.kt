package com.alorma.caliu.ui.schedule

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.alorma.caliu.domain.MinuteOfDay
import com.alorma.caliu.domain.ProgramChanges
import com.alorma.caliu.domain.ProgramEntry
import com.alorma.caliu.domain.SavedSchedule
import com.alorma.caliu.domain.SavedSchedules
import com.alorma.caliu.domain.ScheduleStore
import com.alorma.caliu.domain.ThermostatException
import com.alorma.caliu.domain.ThermostatRepository
import com.alorma.caliu.domain.ThermostatState
import com.alorma.caliu.domain.WeekProgram
import java.time.Clock
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface ScheduleUiState {
  data object Loading : ScheduleUiState

  /** No s'ha pogut llegir el programa. [message] és la causa; `null` vol dir sense connexió. */
  data class Error(
    val message: String?,
  ) : ScheduleUiState

  /** Algun dia no té els 6 trams del format: no se sap què s'escriuria, així que no es deixa editar. */
  data object Unreadable : ScheduleUiState

  /**
   * La còpia de treball dels 7 dies ([days]) i el que hi ha desat ([saved]): al termòstat o, si es veu un horari que
   * no és l'actiu, al mòbil. Un dia és modificat si són diferents; en desar-lo bé, [saved] passa a ser igual que [days].
   *
   * [viewedId] és l'horari que es veu i [activeId] el que hi ha al termòstat ([device]). `null` vol dir, en tots dos
   * casos, un programa del termòstat que no està desat com a horari.
   */
  data class Editing(
    val days: Map<DayOfWeek, List<ProgramEntry>>,
    val saved: Map<DayOfWeek, List<ProgramEntry>>,
    val selectedDay: DayOfWeek,
    val today: DayOfWeek,
    val minSetpoint: Double,
    val maxSetpoint: Double,
    val saving: Boolean = false,
    val device: Map<DayOfWeek, List<ProgramEntry>> = saved,
    val schedules: SavedSchedules = SavedSchedules(),
    val viewedId: String? = null,
    val activeId: String? = null,
    // Una activació s'ha quedat a mitges: el que hi ha al termòstat és una barreja i no val la pena desar-lo
    val activationIncomplete: Boolean = false,
  ) : ScheduleUiState {
    val viewed: SavedSchedule? get() = schedules[viewedId]

    /** El que es veu és el programa del termòstat: desar-lo l'hi escriu. */
    val viewingDevice: Boolean get() = viewedId == activeId

    /** Activar un altre horari faria perdre el programa del termòstat, perquè no està desat enlloc. */
    val deviceUnsaved: Boolean get() = activeId == null && !activationIncomplete

    val modifiedDays: Set<DayOfWeek> get() = DayOfWeek.entries.filterTo(mutableSetOf()) { days[it] != saved[it] }
    val hasChanges: Boolean get() = modifiedDays.isNotEmpty()
    val entries: List<ProgramEntry> get() = days.getValue(selectedDay)

    /** La setmana tal com s'està editant, per pintar la barra de 24 h (amb el tram de matinada del dia anterior). */
    val program: WeekProgram get() = WeekProgram(days)

    /** Les hores que pot tenir el tram [index]: entre la del tram anterior i la del següent, sense tocar-les. */
    fun startRange(index: Int): IntRange {
      val first = entries.getOrNull(index - 1)?.let { it.start.value + 1 } ?: 0
      val last = entries.getOrNull(index + 1)?.let { it.start.value - 1 } ?: (MinuteOfDay.MINUTES_PER_DAY - 1)
      return first..last
    }

    /** Les temperatures que es poden triar per a un tram, de [minSetpoint] a [maxSetpoint] a passos de 0,5 °C. */
    val setpointOptions: List<Double>
      get() {
        val steps = ((maxSetpoint - minSetpoint) / ThermostatState.SETPOINT_STEP).roundToInt()
        return (0..steps).map { minSetpoint + it * ThermostatState.SETPOINT_STEP }
      }
  }
}

sealed interface ScheduleEvent {
  data class Copied(
    val count: Int,
  ) : ScheduleEvent

  /** S'han desat tots els dies modificats: es torna a la pantalla principal. */
  data object Saved : ScheduleEvent

  /** No s'ha pogut desar [day]: es queda marcat com a modificat. */
  data class SaveFailed(
    val day: DayOfWeek,
  ) : ScheduleEvent

  /** L'horari [name] s'ha desat només al mòbil. */
  data class SavedLocally(
    val name: String,
  ) : ScheduleEvent

  data class Activated(
    val name: String,
  ) : ScheduleEvent

  /** No s'han pogut escriure tots els dies de [name]: no es dona per actiu i es pot tornar a provar. */
  data class ActivationFailed(
    val name: String,
  ) : ScheduleEvent
}

/**
 * Programa setmanal (`disseny/docs/01-especificacio.md` § Programa setmanal): edita una còpia dels 7 dies i, en desar,
 * envia només els dies modificats, una ordre per dia.
 *
 * Escriu el programa del termòstat real: cada dia que s'envia té sempre 6 trams en ordre d'hora, i l'encoder ho torna
 * a comprovar abans d'enviar res.
 *
 * També gestiona els horaris desats al mòbil: només s'escriu al termòstat en desar el programa que hi ha posat o en
 * activar-ne un altre amb [activate].
 */
class ScheduleViewModel(
  private val repository: ThermostatRepository,
  private val clock: Clock,
  private val scheduleStore: ScheduleStore,
  private val programChanges: ProgramChanges = ProgramChanges(),
) : ViewModel() {
  private val _uiState = MutableStateFlow<ScheduleUiState>(ScheduleUiState.Loading)
  val uiState: StateFlow<ScheduleUiState> = _uiState.asStateFlow()

  private val _events = Channel<ScheduleEvent>(Channel.BUFFERED)
  val events: Flow<ScheduleEvent> = _events.receiveAsFlow()

  init {
    load()
  }

  fun load() {
    _uiState.value = ScheduleUiState.Loading
    viewModelScope.launch {
      _uiState.value =
        try {
          coroutineScope {
            val program = async { repository.weekProgram() }
            val state = async { repository.fetch() }
            editing(program.await(), state.await(), scheduleStore.get())
          }
        } catch (e: CancellationException) {
          throw e
        } catch (e: ThermostatException.Offline) {
          ScheduleUiState.Error(message = null)
        } catch (e: ThermostatException) {
          ScheduleUiState.Error(message = e.message.orEmpty())
        }
    }
  }

  private fun editing(
    program: WeekProgram,
    state: ThermostatState,
    schedules: SavedSchedules,
  ): ScheduleUiState {
    val days = DayOfWeek.entries.associateWith { program[it] }
    // El dispositiu sempre en té 6; si no, no se sap què s'escriuria i millor no tocar res
    if (days.values.any { it.size != WeekProgram.SLOTS_PER_DAY }) return ScheduleUiState.Unreadable
    val today = LocalDate.now(clock).dayOfWeek
    val activeId = schedules.activeFor(WeekProgram(days))?.id
    return ScheduleUiState.Editing(
      days = days,
      saved = days,
      selectedDay = today,
      today = today,
      minSetpoint = state.minSetpoint,
      maxSetpoint = state.maxSetpoint,
      schedules = schedules,
      viewedId = activeId,
      activeId = activeId,
    )
  }

  fun selectDay(day: DayOfWeek) {
    _uiState.update { (it as? ScheduleUiState.Editing)?.copy(selectedDay = day) ?: it }
  }

  /** Canvia la temperatura del tram [index] del dia seleccionat, arrodonida a 0,5 °C i dins `[min, max]`. */
  fun setTemperature(
    index: Int,
    setpoint: Double,
  ) = edit {
    val step = ThermostatState.SETPOINT_STEP
    val value = ((setpoint / step).roundToInt() * step).coerceIn(minSetpoint, maxSetpoint)
    withEntries(entries.toMutableList().apply { set(index, get(index).copy(setpoint = value)) })
  }

  /** Canvia l'hora d'inici del tram [index]. Fora de l'interval que permeten els trams veïns no fa res. */
  fun setStart(
    index: Int,
    start: MinuteOfDay,
  ) = edit {
    if (start.value !in startRange(index)) return@edit this
    withEntries(entries.toMutableList().apply { set(index, get(index).copy(start = start)) })
  }

  /** Copia el dia seleccionat a [targets]. */
  fun copyTo(targets: Set<DayOfWeek>) {
    val state = _uiState.value as? ScheduleUiState.Editing ?: return
    val destinations = targets - state.selectedDay
    if (destinations.isEmpty() || state.saving) return
    _uiState.value = state.copy(days = state.days + destinations.associateWith { state.entries })
    _events.trySend(ScheduleEvent.Copied(destinations.size))
  }

  /**
   * Desa el que es veu. Si és el programa del termòstat, hi escriu els dies modificats, d'un en un i de dilluns a
   * diumenge, i el que falla es queda marcat com a modificat. Si és un altre horari, només el desa al mòbil.
   */
  fun save() {
    val state = _uiState.value as? ScheduleUiState.Editing ?: return
    if (state.saving) return
    if (!state.hasChanges) {
      _events.trySend(ScheduleEvent.Saved)
      return
    }
    _uiState.value = state.copy(saving = true)
    viewModelScope.launch {
      val viewed = state.viewed
      if (viewed != null && !state.viewingDevice) {
        persist(state.schedules.with(viewed.copy(program = state.program)))
        updateEditing { copy(saved = days, saving = false) }
        _events.send(ScheduleEvent.SavedLocally(viewed.name))
        return@launch
      }
      val failed = mutableListOf<DayOfWeek>()
      for (day in DayOfWeek.entries.filter { it in state.modifiedDays }) {
        if (writeDay(day, state.days.getValue(day))) {
          updateEditing { copy(saved = saved + (day to days.getValue(day))) }
        } else {
          failed += day
        }
      }
      // L'horari desat només canvia quan el termòstat ja el té sencer
      if (failed.isEmpty() && viewed != null) {
        persist(state.schedules.with(viewed.copy(program = state.program)).copy(lastActivatedId = viewed.id))
      }
      updateEditing { copy(saving = false) }
      if (failed.size < state.modifiedDays.size) programChanges.notifySaved()
      if (failed.isEmpty()) {
        _events.send(ScheduleEvent.Saved)
      } else {
        failed.forEach { _events.send(ScheduleEvent.SaveFailed(it)) }
      }
    }
  }

  /** Mostra l'horari [id] o, amb `null`, el programa del termòstat. Els canvis sense desar es perden. */
  fun view(id: String?) =
    edit {
      val program = schedules[id]?.program?.days ?: device
      copy(days = program, saved = program, viewedId = schedules[id]?.id ?: activeId)
    }

  /** Desa el que es veu, amb els canvis, com un horari nou. No escriu al termòstat. */
  fun saveAs(name: String) =
    change {
      if (!schedules.isNameAvailable(name)) return@change
      val schedule = newSchedule(name, program)
      persist(schedules.with(schedule))
      updateEditing {
        copy(
          saved = days,
          viewedId = schedule.id,
          activeId = activeId ?: schedule.id.takeIf { days == device },
        )
      }
    }

  /** Desa el programa que hi ha al termòstat com un horari nou, sense canviar el que es veu. */
  fun saveDeviceAs(name: String) =
    change {
      if (!deviceUnsaved || !schedules.isNameAvailable(name)) return@change
      val schedule = newSchedule(name, WeekProgram(device))
      persist(schedules.with(schedule))
      updateEditing { copy(activeId = schedule.id) }
    }

  fun rename(
    id: String,
    name: String,
  ) = change {
    val schedule = schedules[id] ?: return@change
    if (schedules.isNameAvailable(name, exceptId = id)) persist(schedules.with(schedule.copy(name = name.trim())))
  }

  /** Elimina un horari del mòbil. L'actiu no es pot eliminar. */
  fun delete(id: String) =
    change {
      if (id == activeId) return@change
      persist(schedules.without(id))
      if (viewedId == id) updateEditing { copy(days = device, saved = device, viewedId = activeId) }
    }

  /**
   * Posa al termòstat l'horari que es veu, amb els canvis que tingui. Només escriu els dies diferents i s'atura al
   * primer que falla.
   */
  fun activate() =
    change {
      val schedule = viewed?.copy(program = program) ?: return@change
      if (viewingDevice) return@change
      persist(schedules.with(schedule))
      updateEditing { copy(saved = days) }
      val pending = DayOfWeek.entries.filter { days[it] != device[it] }
      val written = pending.takeWhile { writeDay(it, days.getValue(it)) }
      if (written.isNotEmpty()) programChanges.notifySaved()
      if (written.size == pending.size) {
        persist(schedules.with(schedule).copy(lastActivatedId = schedule.id))
        updateEditing { copy(activeId = schedule.id, activationIncomplete = false) }
        _events.send(ScheduleEvent.Activated(schedule.name))
      } else {
        if (written.isNotEmpty()) updateEditing { copy(activeId = null, activationIncomplete = true) }
        _events.send(ScheduleEvent.ActivationFailed(schedule.name))
      }
    }

  private fun newSchedule(
    name: String,
    program: WeekProgram,
  ) = SavedSchedule(id = UUID.randomUUID().toString(), name = name.trim(), program = program)

  /** Escriu un dia al termòstat i, si va bé, l'apunta a [ScheduleUiState.Editing.device]. */
  private suspend fun writeDay(
    day: DayOfWeek,
    entries: List<ProgramEntry>,
  ): Boolean =
    try {
      repository.setDayProgram(day, entries)
      updateEditing { copy(device = device + (day to entries)) }
      true
    } catch (e: ThermostatException) {
      false
    }

  private suspend fun persist(schedules: SavedSchedules) {
    scheduleStore.save(schedules)
    updateEditing { copy(schedules = schedules) }
  }

  private inline fun updateEditing(block: ScheduleUiState.Editing.() -> ScheduleUiState.Editing) {
    _uiState.update { (it as? ScheduleUiState.Editing)?.block() ?: it }
  }

  /** Una operació amb els horaris desats. Mentre dura no es pot editar ni començar-ne cap altra. */
  private fun change(block: suspend ScheduleUiState.Editing.() -> Unit) {
    val state = _uiState.value as? ScheduleUiState.Editing ?: return
    if (state.saving) return
    _uiState.value = state.copy(saving = true)
    viewModelScope.launch {
      state.block()
      updateEditing { copy(saving = false) }
    }
  }

  private fun ScheduleUiState.Editing.withEntries(entries: List<ProgramEntry>) =
    copy(days = days + (selectedDay to entries))

  // Mentre es desa, la còpia de treball no es toca: el que s'envia ha de ser el que es veu
  private inline fun edit(block: ScheduleUiState.Editing.() -> ScheduleUiState.Editing) {
    _uiState.update { state ->
      if (state is ScheduleUiState.Editing && !state.saving) state.block() else state
    }
  }
}
