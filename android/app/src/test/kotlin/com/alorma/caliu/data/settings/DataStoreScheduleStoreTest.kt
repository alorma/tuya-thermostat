package com.alorma.caliu.data.settings

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.alorma.caliu.data.fake.FakeThermostatRepository
import com.alorma.caliu.domain.SavedSchedule
import com.alorma.caliu.domain.SavedSchedules
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DataStoreScheduleStoreTest {
  @get:Rule
  val folder = TemporaryFolder()

  private val scope = CoroutineScope(SupervisorJob())
  private val store by lazy {
    DataStoreScheduleStore(
      PreferenceDataStoreFactory.create(scope = scope) { File(folder.root, "schedules.preferences_pb") },
    )
  }

  @After
  fun tearDown() {
    scope.cancel()
  }

  @Test
  fun `sense res desat no hi ha cap horari`() =
    runTest {
      assertEquals(SavedSchedules(), store.get())
    }

  @Test
  fun `desa i torna a llegir els horaris`() =
    runTest {
      val schedules =
        SavedSchedules(
          items =
            listOf(
              SavedSchedule("a", "Normal", FakeThermostatRepository.DebugWeek),
              SavedSchedule("b", "Vacances «Nadal»", FakeThermostatRepository.DefaultWeek),
            ),
          lastActivatedId = "b",
        )
      store.save(schedules)
      assertEquals(schedules, store.get())
    }
}
