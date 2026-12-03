package ar.edu.anden

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * rows = la flota completa (verdad). selectedId y onlyLow = intención del operador.
 * La lista visible y la ficha se DERIVAN de eso: no hay copias que puedan quedar viejas.
 */
data class PanelState(
    val rows: List<Robot> = emptyList(),
    val selectedId: String? = null,
    val onlyLow: Boolean = false,
    val reviewed: Set<String> = emptySet(),
    val busy: Boolean = false,
    val status: String = ""
) {
    val visible: List<Robot> get() = if (onlyLow) rows.filter { it.battery < LOW_BATTERY } else rows
    val detail: Robot? get() = rows.firstOrNull { it.id == selectedId }   // sale de la lista completa, no de la filtrada
}

const val LOW_BATTERY = 30

class PanelModel(app: Application, private val saved: SavedStateHandle) : AndroidViewModel(app) {
    private val repo = FleetRepository(app)
    private val current = MutableStateFlow(
        PanelState(selectedId = saved["selected"], onlyLow = saved["onlyLow"] ?: false)
    )
    val state = current.asStateFlow()

    init { load(false) }

    fun inspect(robot: Robot) {
        saved["selected"] = robot.id
        current.update { it.copy(selectedId = robot.id) }
    }

    fun setOnlyLow(value: Boolean) {
        saved["onlyLow"] = value
        current.update { it.copy(onlyLow = value) }
    }

    fun markReviewed(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.markReviewed(id) }
            current.update { it.copy(reviewed = it.reviewed + id) }
        }
    }

    fun unmarkReviewed(id: String) {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { repo.unmarkReviewed(id) }
            current.update { it.copy(reviewed = it.reviewed - id) }
        }
    }

    fun load(remote: Boolean) {
        if (current.value.busy) return
        current.update { it.copy(busy = true) }
        viewModelScope.launch {
            try {
                val (rows, reviewed) = withContext(Dispatchers.IO) {
                    val rows = if (remote) repo.refresh() else repo.local()
                    rows to repo.reviewed()
                }
                current.update { state ->
                    // si la unidad seleccionada ya no está en la ronda, se cierra su ficha
                    val keep = state.selectedId?.takeIf { id -> rows.any { it.id == id } }
                    saved["selected"] = keep
                    state.copy(rows = rows, reviewed = reviewed, selectedId = keep,
                        status = if (remote) "Actualización recibida" else "Copia local")
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (rejected: InvalidRoundException) {
                current.update { it.copy(status = "${rejected.message} Se conserva la última copia válida.") }
            } catch (error: Exception) {
                current.update { it.copy(status = "Lectura fallida. Podés reintentar.") }
            } finally {
                current.update { it.copy(busy = false) }
            }
        }
    }
    override fun onCleared() { repo.close() }
}
