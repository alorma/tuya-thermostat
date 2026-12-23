package com.alorma.caliu.data.settings

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.alorma.caliu.domain.MinuteOfDay
import com.alorma.caliu.domain.ProgramEntry
import com.alorma.caliu.domain.SavedSchedule
import com.alorma.caliu.domain.SavedSchedules
import com.alorma.caliu.domain.ScheduleStore
import com.alorma.caliu.domain.WeekProgram
import java.time.DayOfWeek
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Els horaris desats, en JSON a DataStore. El fitxer entra a la còpia de seguretat d'Android. */
class DataStoreScheduleStore(
  private val dataStore: DataStore<Preferences>,
) : ScheduleStore {
  private val json = Json { ignoreUnknownKeys = true }

  override suspend fun get(): SavedSchedules {
    val value = dataStore.data.first()[SCHEDULES] ?: return SavedSchedules()
    return json.decodeFromString<StoredSchedules>(value).toDomain()
  }

  override suspend fun save(schedules: SavedSchedules) {
    dataStore.edit { it[SCHEDULES] = json.encodeToString(schedules.toStored()) }
  }

  companion object {
    const val FILE_NAME = "schedules"
    private val SCHEDULES = stringPreferencesKey("schedules")
  }
}

@Serializable
private data class StoredSchedules(
  val items: List<StoredSchedule>,
  val lastActivatedId: String? = null,
)

/** [days] va per número de dia (1 = dilluns … 7 = diumenge). */
@Serializable
private data class StoredSchedule(
  val id: String,
  val name: String,
  val days: Map<Int, List<StoredSlot>>,
)

@Serializable
private data class StoredSlot(
  val startMinute: Int,
  val setpoint: Double,
)

private fun StoredSchedules.toDomain() =
  SavedSchedules(
    items =
      items.map { schedule ->
        SavedSchedule(
          id = schedule.id,
          name = schedule.name,
          program =
            WeekProgram(
              schedule.days.entries.associate { (day, slots) ->
                DayOfWeek.of(day) to slots.map { ProgramEntry(MinuteOfDay(it.startMinute), it.setpoint) }
              },
            ),
        )
      },
    lastActivatedId = lastActivatedId,
  )

private fun SavedSchedules.toStored() =
  StoredSchedules(
    items =
      items.map { schedule ->
        StoredSchedule(
          id = schedule.id,
          name = schedule.name,
          days =
            schedule.program.days.entries.associate { (day, entries) ->
              day.value to entries.map { StoredSlot(it.start.value, it.setpoint) }
            },
        )
      },
    lastActivatedId = lastActivatedId,
  )
