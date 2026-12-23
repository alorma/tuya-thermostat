package com.alorma.caliu.ui.schedule

import com.alorma.caliu.data.fake.FakeThermostatRepository
import com.alorma.caliu.domain.WeekProgram
import com.alorma.caliu.testing.InMemoryScheduleStore
import com.alorma.caliu.testing.MainDispatcherRule
import com.alorma.caliu.testing.MutableClock
import com.alorma.caliu.testing.RecordingRepository
import java.time.DayOfWeek
import java.time.Instant
import kotlin.time.Duration
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class SavedSchedulesViewModelTest {
  @get:Rule
  val mainDispatcherRule = MainDispatcherRule()

  private val clock = MutableClock(Instant.parse("2026-11-02T12:47:00Z"))
  private val fake = FakeThermostatRepository(clock = clock, latency = Duration.ZERO)
  private val repository = RecordingRepository(fake)
  private val store = InMemoryScheduleStore()
  private val events = mutableListOf<ScheduleEvent>()
  private lateinit var viewModel: ScheduleViewModel

  private val editing get() = viewModel.uiState.value as ScheduleUiState.Editing

  private fun test(block: suspend TestScope.() -> Unit) =
    runTest(mainDispatcherRule.dispatcher) {
      open()
      block()
    }

  /** Obre la pantalla de nou, com si s'hi tornés a entrar. */
  private fun TestScope.open() {
    viewModel = ScheduleViewModel(repository, clock, store)
    val opened = viewModel
    backgroundScope.launch { opened.events.collect { events += it } }
    advanceUntilIdle()
  }

  private fun TestScope.act(action: ScheduleViewModel.() -> Unit) {
    viewModel.action()
    advanceUntilIdle()
    // advanceUntilIdle no espera el backgroundScope, que és on es recullen els avisos
    runCurrent()
  }

  private fun id(name: String) =
    store.schedules.items
      .single { it.name == name }
      .id

  /** «Normal» és al termòstat i «Vacances», amb el dilluns diferent, només al mòbil. Es veu «Vacances». */
  private fun TestScope.normalAndHolidays() {
    act { saveAs("Normal") }
    act { saveAs("Vacances") }
    act { setTemperature(1, 18.0) }
    act { save() }
    events.clear()
  }

  @Test
  fun `el primer cop el programa del termòstat no està desat`() =
    test {
      assertNull(editing.activeId)
      assertTrue(editing.viewingDevice)
      assertTrue(editing.deviceUnsaved)
    }

  @Test
  fun `desar el programa del termòstat amb nom el fa actiu sense escriure-hi`() =
    test {
      act { saveAs("  Normal ") }
      assertEquals("Normal", editing.viewed?.name)
      assertEquals(id("Normal"), editing.activeId)
      assertEquals(
        FakeThermostatRepository.DefaultWeek,
        store.schedules.items
          .single()
          .program,
      )
      assertEquals(emptyList<String>(), repository.commands)
    }

  @Test
  fun `una copia acabada de fer no és l'activa`() =
    test {
      act { saveAs("Normal") }
      act { saveAs("Vacances") }
      assertEquals(id("Normal"), editing.activeId)
      assertEquals(id("Vacances"), editing.viewedId)
      open()
      assertEquals(id("Normal"), editing.activeId)
    }

  @Test
  fun `desar un horari no actiu no escriu al termòstat ni toca els altres`() =
    test {
      act { saveAs("Normal") }
      act { saveAs("Vacances") }
      act { setTemperature(1, 18.0) }
      act { save() }
      assertEquals(listOf<ScheduleEvent>(ScheduleEvent.SavedLocally("Vacances")), events)
      assertFalse(editing.hasChanges)
      assertEquals(emptyList<String>(), repository.commands)
      assertEquals(FakeThermostatRepository.DefaultWeek, store.schedules[id("Normal")]?.program)
      assertEquals(
        18.0,
        store.schedules[id("Vacances")]!!.program[DayOfWeek.MONDAY][1].setpoint,
        0.0,
      )
    }

  @Test
  fun `activar escriu només els dies diferents i es recorda en tornar a obrir`() =
    test {
      normalAndHolidays()
      act { activate() }
      assertEquals(listOf("program=MONDAY"), repository.commands)
      assertEquals(listOf<ScheduleEvent>(ScheduleEvent.Activated("Vacances")), events)
      assertEquals(id("Vacances"), editing.activeId)
      open()
      assertEquals("Vacances", editing.viewed?.name)
    }

  @Test
  fun `es pot tornar a l'horari normal tal com era`() =
    test {
      normalAndHolidays()
      act { activate() }
      act { view(id("Normal")) }
      act { activate() }
      assertEquals(FakeThermostatRepository.DefaultWeek, fake.weekProgram())
      assertEquals(id("Normal"), editing.activeId)
    }

  @Test
  fun `activar un horari igual que el del termòstat no escriu res`() =
    test {
      act { saveAs("Normal") }
      act { saveAs("Vacances") }
      act { activate() }
      assertEquals(emptyList<String>(), repository.commands)
      open()
      assertEquals(id("Vacances"), editing.activeId)
    }

  @Test
  fun `si falla un dia, no es dona per actiu i es pot reintentar`() =
    test {
      act { saveAs("Normal") }
      act { saveAs("Vacances") }
      act { setTemperature(1, 18.0) }
      act { copyTo(setOf(DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY)) }
      fake.failingDays = setOf(DayOfWeek.TUESDAY)
      act { activate() }
      assertEquals(ScheduleEvent.ActivationFailed("Vacances"), events.last())
      assertNull(editing.activeId)
      assertFalse(editing.viewingDevice)
      // La barreja que ha quedat al termòstat no s'ha d'oferir per desar
      assertFalse(editing.deviceUnsaved)
      // S'atura al primer que falla
      assertEquals(listOf("program=MONDAY"), repository.commands)

      fake.failingDays = emptySet()
      act { activate() }
      assertEquals(id("Vacances"), editing.activeId)
      assertEquals(listOf("program=MONDAY", "program=TUESDAY", "program=WEDNESDAY"), repository.commands)
      assertEquals(store.schedules[id("Vacances")]?.program, fake.weekProgram())
    }

  @Test
  fun `si falla tot, l'actiu continua sent el d'abans`() =
    test {
      normalAndHolidays()
      fake.failingDays = setOf(DayOfWeek.MONDAY)
      act { activate() }
      assertEquals(id("Normal"), editing.activeId)
    }

  @Test
  fun `desar l'actiu escriu al termòstat i actualitza l'horari`() =
    test {
      act { saveAs("Normal") }
      act { setTemperature(1, 22.0) }
      act { save() }
      assertEquals(listOf("program=MONDAY"), repository.commands)
      assertEquals(ScheduleEvent.Saved, events.last())
      assertEquals(fake.weekProgram(), store.schedules[id("Normal")]?.program)
      open()
      assertEquals(id("Normal"), editing.activeId)
    }

  @Test
  fun `si desar l'actiu falla, reintentar torna a escriure al termòstat`() =
    test {
      act { saveAs("Normal") }
      act { setTemperature(1, 22.0) }
      fake.failingDays = setOf(DayOfWeek.MONDAY)
      act { save() }
      assertEquals(FakeThermostatRepository.DefaultWeek, store.schedules[id("Normal")]?.program)
      assertTrue(editing.viewingDevice)

      fake.failingDays = emptySet()
      act { save() }
      assertEquals(listOf("program=MONDAY"), repository.commands)
      assertEquals(fake.weekProgram(), store.schedules[id("Normal")]?.program)
    }

  @Test
  fun `un canvi des de Smart Life surt com a programa sense desar i es pot desar abans d'activar`() =
    test {
      act { saveAs("Normal") }
      fake.setDayProgram(DayOfWeek.SUNDAY, FakeThermostatRepository.WeekendDay)
      val changed = fake.weekProgram()
      open()
      assertNull(editing.activeId)
      assertTrue(editing.deviceUnsaved)
      assertEquals(changed, WeekProgram(editing.days))

      act { view(id("Normal")) }
      assertFalse(editing.viewingDevice)
      act { saveDeviceAs("Smart Life") }
      assertEquals(changed, store.schedules[id("Smart Life")]?.program)
      assertEquals("Normal", editing.viewed?.name)
      act { activate() }
      assertEquals(FakeThermostatRepository.DefaultWeek, fake.weekProgram())
    }

  @Test
  fun `els noms no poden ser buits ni repetits`() =
    test {
      act { saveAs("Normal") }
      act { saveAs("normal ") }
      act { saveAs(" ") }
      assertEquals(listOf("Normal"), store.schedules.items.map { it.name })
      act { saveAs("Vacances") }
      act { rename(id("Vacances"), "Normal") }
      act { rename(id("Vacances"), "Nadal") }
      assertEquals(listOf("Normal", "Nadal"), store.schedules.items.map { it.name })
    }

  @Test
  fun `l'actiu no es pot eliminar i eliminar el que es veu torna al del termòstat`() =
    test {
      normalAndHolidays()
      act { delete(id("Normal")) }
      assertEquals(2, store.schedules.items.size)
      act { delete(id("Vacances")) }
      assertEquals(listOf("Normal"), store.schedules.items.map { it.name })
      assertEquals("Normal", editing.viewed?.name)
      assertEquals(editing.device, editing.days)
      assertFalse(editing.saving)
    }
}
