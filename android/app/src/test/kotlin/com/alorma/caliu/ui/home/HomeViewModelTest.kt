package com.alorma.caliu.ui.home

import com.alorma.caliu.data.fake.FakeThermostatRepository
import com.alorma.caliu.domain.MinuteOfDay
import com.alorma.caliu.domain.Mode
import com.alorma.caliu.domain.SavedSchedule
import com.alorma.caliu.domain.SavedSchedules
import com.alorma.caliu.domain.ThermostatController
import com.alorma.caliu.domain.ThermostatException
import com.alorma.caliu.domain.ThermostatRepository
import com.alorma.caliu.domain.ThermostatState
import com.alorma.caliu.testing.InMemoryPauseStore
import com.alorma.caliu.testing.InMemoryScheduleStore
import com.alorma.caliu.testing.MainDispatcherRule
import com.alorma.caliu.testing.MutableClock
import com.alorma.caliu.testing.RecordingRepository
import java.time.DayOfWeek
import java.time.Instant
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class HomeViewModelTest {
  @get:Rule
  val mainDispatcherRule = MainDispatcherRule()

  // 12:47: tram de 08:00 a 14:00 a 20,0 °C; 19,3 °C a casa, així que escalfa
  private val clock = MutableClock(Instant.parse("2026-11-02T12:47:00Z"))
  private val fake = FakeThermostatRepository(clock = clock, latency = Duration.ZERO, initialTemp = 19.3)
  private val repository = RecordingRepository(fake)

  // Lazy: el ViewModel s'ha de crear quan MainDispatcherRule ja ha posat el dispatcher principal
  private val viewModel by lazy { HomeViewModel(ThermostatController(repository, InMemoryPauseStore()), clock) }

  private fun test(block: suspend TestScope.() -> Unit) =
    runTest(mainDispatcherRule.dispatcher) {
      viewModel.refresh()
      advanceUntilIdle()
      block()
    }

  private val content get() = viewModel.uiState.value as HomeUiState.Content

  @Test
  fun `carrega l'estat del termòstat`() =
    test {
      assertEquals(Mode.AUTO, content.state.mode)
      assertEquals(20.0, content.state.setpoint, 0.0)
      assertTrue(content.state.heating)
      assertEquals(MinuteOfDay.of(12, 47), content.now)
      assertFalse(content.refreshing)
    }

  @Test
  fun `diu de quin horari desat surt el programa`() =
    runTest(mainDispatcherRule.dispatcher) {
      val store = InMemoryScheduleStore()
      val viewModel =
        HomeViewModel(ThermostatController(repository, InMemoryPauseStore()), clock, scheduleStore = store)

      suspend fun active(): ActiveSchedule? {
        viewModel.refresh()
        advanceUntilIdle()
        return (viewModel.uiState.value as HomeUiState.Content).activeSchedule
      }
      // Sense cap horari desat no es mostra res
      assertNull(active())

      store.save(SavedSchedules(listOf(SavedSchedule("1", "Normal", FakeThermostatRepository.DefaultWeek))))
      assertEquals(ActiveSchedule.Saved("Normal"), active())

      // Un dia que no és ni avui ni ahir també compta
      fake.setDayProgram(DayOfWeek.THURSDAY, FakeThermostatRepository.WeekendDay)
      assertEquals(ActiveSchedule.Unsaved, active())
    }

  @Test
  fun `els tocs ràpids de + s'envien una sola vegada després de 800 ms`() =
    test {
      viewModel.increase()
      viewModel.increase()
      viewModel.increase()
      runCurrent()

      // La UI ja ho mostra, però encara no s'ha enviat res
      assertEquals(21.5, content.state.setpoint, 0.0)
      assertEquals(MinuteOfDay.of(14), content.state.override?.until)
      assertTrue(repository.commands.isEmpty())

      advanceTimeBy(HomeViewModel.SETPOINT_DEBOUNCE.inWholeMilliseconds + 1)
      assertEquals(listOf("setpoint=21.5"), repository.commands)
    }

  @Test
  fun `un refresc mentre hi ha tocs pendents no trepitja la consigna`() =
    test {
      viewModel.increase()
      viewModel.refresh()
      runCurrent()

      assertEquals(20.5, content.state.setpoint, 0.0)
    }

  @Test
  fun `no es passa del màxim`() =
    test {
      viewModel.setMode(Mode.MANUAL)
      advanceUntilIdle()
      viewModel.setPreset(35.0)
      advanceUntilIdle()
      repository.commands.clear()

      viewModel.increase()
      advanceUntilIdle()

      assertEquals(35.0, content.state.setpoint, 0.0)
      assertTrue(repository.commands.isEmpty())
    }

  @Test
  fun `si una ordre falla, es reverteix i s'avisa`() =
    test {
      fake.failure = ThermostatException.Offline()

      viewModel.turnOff()
      runCurrent()
      advanceUntilIdle()

      assertTrue(content.state.power)
      assertEquals(HomeEvent.CommandFailed, viewModel.events.first())
    }

  @Test
  fun `pausar i activar`() =
    test {
      viewModel.pause()
      runCurrent()
      assertTrue(content.state.paused)
      advanceUntilIdle()
      assertTrue(content.state.paused)
      assertEquals(Mode.AUTO, content.state.mode)

      viewModel.activate()
      advanceUntilIdle()
      assertFalse(content.state.paused)
      assertEquals(listOf("mode=MANUAL", "setpoint=18.0", "mode=AUTO"), repository.commands)
    }

  @Test
  fun `tornar al programa descarta el canvi temporal`() =
    test {
      viewModel.increase()
      advanceUntilIdle()
      assertEquals(20.5, content.state.override?.setpoint)

      viewModel.backToSchedule()
      runCurrent()
      assertNull(content.state.override)
      assertEquals(20.0, content.state.setpoint, 0.0)
      advanceUntilIdle()
      assertEquals(listOf("setpoint=20.5", "mode=AUTO"), repository.commands)
    }

  @Test
  fun `apagat no es pot canviar la consigna`() =
    test {
      viewModel.turnOff()
      advanceUntilIdle()
      repository.commands.clear()

      viewModel.increase()
      viewModel.setPreset(21.0)
      advanceUntilIdle()

      assertTrue(repository.commands.isEmpty())
    }

  @Test
  fun `tornar-ho a provar des d'un error passa per la càrrega`() =
    runTest(mainDispatcherRule.dispatcher) {
      fake.failure = ThermostatException.Offline()
      viewModel.refresh()
      advanceUntilIdle()
      assertEquals(HomeUiState.Offline, viewModel.uiState.value)

      fake.failure = null
      viewModel.refresh()
      assertEquals(HomeUiState.Loading, viewModel.uiState.value)
      advanceUntilIdle()
      assertTrue(viewModel.uiState.value is HomeUiState.Content)
    }

  @Test
  fun `quan es desen credencials noves es torna a llegir, encara que hi hagués un error`() =
    runTest(mainDispatcherRule.dispatcher) {
      val saved = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
      fake.failure = ThermostatException.MissingConfig()
      val viewModel =
        HomeViewModel(ThermostatController(repository, InMemoryPauseStore()), clock, savedChanges = saved)
      viewModel.refresh()
      advanceUntilIdle()
      assertEquals(HomeUiState.MissingConfig, viewModel.uiState.value)

      fake.failure = null
      saved.emit(Unit)
      advanceUntilIdle()

      assertTrue(viewModel.uiState.value is HomeUiState.Content)
    }

  @Test
  fun `quan es desa el programa es llegeix ara i un altre cop al cap de 2 s`() =
    runTest(mainDispatcherRule.dispatcher) {
      val saved = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
      var fetches = 0
      val counting =
        object : ThermostatRepository by repository {
          override suspend fun fetch(): ThermostatState = repository.fetch().also { fetches++ }
        }
      val viewModel = HomeViewModel(ThermostatController(counting, InMemoryPauseStore()), clock, savedChanges = saved)
      viewModel.refresh()
      advanceUntilIdle()
      fetches = 0

      saved.emit(Unit)
      runCurrent()
      assertEquals(1, fetches)
      advanceTimeBy(HomeViewModel.SYNC_DELAY + 1.milliseconds)
      runCurrent()
      assertEquals(2, fetches)
    }

  @Test
  fun `després d'una ordre es llegeix sovint fins que canvia si escalfa, i després es para`() =
    runTest(mainDispatcherRule.dispatcher) {
      // El dispositiu triga 3 lectures a reportar que ja no escalfa
      val lagging = LaggingRepository(repository, lag = 3)
      val viewModel = HomeViewModel(ThermostatController(lagging, InMemoryPauseStore()), clock)
      viewModel.refresh()
      advanceUntilIdle()
      assertTrue((viewModel.uiState.value as HomeUiState.Content).state.heating)

      lagging.fetches = 0
      lagging.staleReads = 3
      viewModel.setPreset(18.0)
      advanceTimeBy(HomeViewModel.SYNC_DELAY * 3)
      runCurrent()
      assertTrue((viewModel.uiState.value as HomeUiState.Content).state.heating)
      advanceTimeBy(HomeViewModel.SYNC_DELAY)
      runCurrent()
      assertFalse((viewModel.uiState.value as HomeUiState.Content).state.heating)

      // Un cop ha canviat, es torna al ritme tranquil: ni una lectura més del seguiment
      val afterChange = lagging.fetches
      advanceTimeBy(HomeViewModel.SYNC_DELAY * HomeViewModel.SYNC_ATTEMPTS)
      runCurrent()
      assertEquals(afterChange, lagging.fetches)
    }
}

/** Repositori que, després d'una ordre, segueix reportant `heating` d'abans durant [staleReads] lectures. */
private class LaggingRepository(
  private val delegate: ThermostatRepository,
  lag: Int,
) : ThermostatRepository by delegate {
  var fetches = 0
  var staleReads = lag
  private var last: ThermostatState? = null

  override suspend fun fetch(): ThermostatState {
    fetches++
    val real = delegate.fetch()
    val previous = last
    val reported = if (staleReads > 0 && previous != null) real.copy(heating = previous.heating) else real
    if (staleReads > 0 && previous != null) staleReads--
    last = reported
    return reported
  }
}
