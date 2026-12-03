package ar.edu.anden

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

@Composable
fun Board(
    state: PanelState,
    refresh: () -> Unit,
    inspect: (Robot) -> Unit,
    setOnlyLow: (Boolean) -> Unit,
    markReviewed: (String) -> Unit,
    unmarkReviewed: (String) -> Unit
) {
    MaterialTheme {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Button(onClick = refresh, enabled = !state.busy) { Text("Actualizar flota") }
                Text(if (state.busy) "Leyendo…" else state.status)
            }
            item {
                Row(
                    Modifier.fillMaxWidth().toggleable(
                        value = state.onlyLow, role = Role.Switch, onValueChange = setOnlyLow
                    ).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Switch(checked = state.onlyLow, onCheckedChange = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Solo batería baja (menos de $LOW_BATTERY %)")
                }
            }
            state.detail?.let { robot ->
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("Ficha · ${robot.id}", style = MaterialTheme.typography.titleLarge)
                            Text("${robot.sector} · Batería ${robot.battery}%")
                            if (robot.id in state.reviewed) {
                                Text("✔ Revisada")
                                OutlinedButton(onClick = { unmarkReviewed(robot.id) }) { Text("Quitar revisada") }
                            } else {
                                Button(onClick = { markReviewed(robot.id) }) { Text("Marcar como revisada") }
                            }
                        }
                    }
                }
            }
            item { Text("Unidades (${state.visible.size})", style = MaterialTheme.typography.titleMedium) }
            items(state.visible, key = { it.id }) { robot ->
                OutlinedButton(onClick = { inspect(robot) }, modifier = Modifier.fillMaxWidth()) {
                    Text("${robot.id} · ${robot.sector} · ${robot.battery}%")
                }
            }
        }
    }
}
