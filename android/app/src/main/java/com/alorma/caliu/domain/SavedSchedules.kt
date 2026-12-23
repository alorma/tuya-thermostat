package com.alorma.caliu.domain

/** Un programa setmanal desat al mòbil amb nom. [id] és fix: no depèn del contingut, que es pot editar. */
data class SavedSchedule(
  val id: String,
  val name: String,
  val program: WeekProgram,
)

/**
 * Els horaris desats. El termòstat només guarda un programa i no sap de quin horari surt: l'actiu es dedueix
 * comparant-ne el contingut amb [activeFor].
 */
data class SavedSchedules(
  val items: List<SavedSchedule> = emptyList(),
  // L'últim que s'ha activat: desempata si n'hi ha dos amb el mateix contingut
  val lastActivatedId: String? = null,
) {
  operator fun get(id: String?): SavedSchedule? = items.firstOrNull { it.id == id }

  /** L'horari que té el mateix programa que el termòstat, o `null` si el del termòstat no està desat. */
  fun activeFor(device: WeekProgram): SavedSchedule? {
    val matches = items.filter { it.program == device }
    return matches.firstOrNull { it.id == lastActivatedId } ?: matches.firstOrNull()
  }

  /** Un nom val si no és buit i no el té cap altre horari que [exceptId]. */
  fun isNameAvailable(
    name: String,
    exceptId: String? = null,
  ): Boolean = name.isNotBlank() && items.none { it.id != exceptId && it.name.equals(name.trim(), ignoreCase = true) }

  /** Afegeix [schedule] o, si ja n'hi ha un amb el mateix id, el substitueix al mateix lloc. */
  fun with(schedule: SavedSchedule): SavedSchedules =
    copy(
      items =
        if (this[schedule.id] == null) {
          items + schedule
        } else {
          items.map { if (it.id == schedule.id) schedule else it }
        },
    )

  fun without(id: String): SavedSchedules = copy(items = items.filterNot { it.id == id })
}

interface ScheduleStore {
  suspend fun get(): SavedSchedules

  suspend fun save(schedules: SavedSchedules)
}
