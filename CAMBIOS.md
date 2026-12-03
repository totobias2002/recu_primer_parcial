# Cambios - Andén (puesto móvil de inspección)

Tobias Rodriguez - Legajo 1177362

## Nota de la decisión de arquitectura

- **Decisión:** el `ViewModel` guarda solo lo que eligió el operador (`selectedId` y `onlyLow`) y la flota completa; la lista visible, el contador y la ficha se **calculan** a partir de eso. La validación de la API quedó en el repositorio, antes de escribir en SQLite.
- **Síntoma que la motivó:** `PanelState` guardaba `detail: Robot?`, una **copia** del robot. Con G1-02 abierto en la ronda A, al actualizar a B la lista cambiaba pero la ficha seguía diciendo "Recepción, 76 %", y si la unidad desaparecía la ficha quedaba abierta.
- **Prueba 1:** en A abrí G1-02, cambié el simulador a B y toqué Actualizar. La ficha pasó a "Ascensor · Batería 22%". Con "Solo batería baja" activo la ficha siguió abierta y el contador marcó 1.
- **Prueba 2:** con el simulador en `invalida` (AMR-03 con 145 %) toqué Actualizar. Apareció "Ronda rechazada: AMR-03 informa batería 145 %, fuera de 0..100", y la lista siguió con las 2 unidades de B. Cerré el proceso, abrí sin red y siguió igual.

## Antes de empezar: el proyecto no abría

Gradle daba "Configuring project ':app' without an existing directory": el repositorio tenía todos los archivos sueltos en la raíz. Los moví a la estructura estándar (`app/src/main/java/ar/edu/anden`, `res/layout`, `res/xml`, `gradle/wrapper`) con `git mv`, sin cambiar su contenido. Además hay que compilar con JDK 17: con el JDK 25 de la terminal Gradle falla con un "25" como único mensaje.

## 1 - Priorizar visitas

Agregué el interruptor **«Solo batería baja (menos de 30 %)»**; el umbral está en una constante (`LOW_BATTERY = 30`) y se muestra en el texto. Es estricto: en la ronda A, AMR-03 (30 %) queda afuera y GO2-07 (29 %) entra.

- El filtro es un dato del `ViewModel` (guardado también en `SavedStateHandle`), no un `remember` de Compose, por eso sobrevive a la rotación.
- El contador sale de la lista ya filtrada, así que siempre coincide con lo que se ve.
- La lista visible se calcula desde la flota completa en memoria, así que al desactivar el filtro vuelven todas las unidades, incluso sin red.
- Toda la fila del interruptor es tocable, no solo el interruptor (más fácil con guantes).

## 2 - Seguir una unidad entre rondas

El problema era `detail: Robot?`, una copia vieja. Ahora el estado guarda solo `selectedId` y la ficha (`detail`) se busca en la flota completa cada vez que se dibuja.

- De A a B, la ficha de G1-02 pasa a "Ascensor · Batería 22%" sola.
- Si la unidad ya no está en la ronda, la ficha se cierra y el id se descarta (así no reaparece si vuelve en otra ronda).
- Como la ficha se busca en la flota completa y no en la lista filtrada, filtrar solo cambia la lista.

## 3 - Recordar la inspección

Cada actualización hace `delete` de toda la tabla `fleet`, así que la marca no puede ser una columna ahí: se perdería. Creé una tabla aparte, `reviewed(id TEXT PRIMARY KEY)`, que `replace()` no toca.

- Marcar usa `INSERT OR IGNORE`: marcar dos veces deja una sola fila (mismo efecto que una). La identidad es el id del robot.
- La app ya estaba instalada con la base en versión 1 y `onCreate` no corre en ese caso, así que subí la base a la **versión 2**, y `onUpgrade` crea la tabla sin tocar la flota guardada.
- La ficha muestra "✔ Revisada" al reabrirla. Se probó que sobrevive a una actualización y al cierre y reapertura del proceso sin red.
- Agregué también **«Quitar revisada»** (no lo pedía la consigna): sin eso, una marca puesta por error no se podía corregir. Es un `DELETE` por id, también idempotente, y se probó igual: sin red, con el proceso cerrado y con la pantalla rotada.

## 4 - Proteger la integridad del registro

Antes, `refresh()` hacía `store.replace(api.read())` sin mirar el contenido: una batería de 145 % se guardaba tal cual.

- Ahora `validateRound()` revisa la ronda entera **antes** de escribir. Si alguna batería está fuera de 0..100 lanza `InvalidRoundException` y no se toca SQLite: queda la última copia válida, también después de reiniciar.
- La API ahora se lee en un objeto de entrada, `RobotDto`, con todos los campos opcionales (`id`, `sector` y `battery` pueden venir ausentes o `null`). Recién después de validarlo se convierte en `Robot`. Así una batería ausente ya no se guarda como 0 % (Gson deja los `Int` que faltan en 0): se rechaza la ronda con "G1-02 no informa batería".
- También se rechaza la ronda si una unidad llega sin id o sin sector, si hay un elemento `null` o si hay un id repetido.
- La ronda vacía es válida y se acepta (se muestra "Unidades (0)").
- El mensaje al operador dice el motivo y que se conserva la copia: "Ronda rechazada: AMR-03 informa batería 145 %, fuera de 0..100. Se conserva la última copia válida." Los demás errores siguen mostrando "Lectura fallida. Podés reintentar."

## Cómo lo probé

Todo en el AVD Pixel 7 (API 34), con `simulador.py` y `adb reverse tcp:8765 tcp:8765`. Capturas en `capturas/`.

1. Actualizando encima de la versión anterior con `adb install -r` (sin desinstalar), la base pasó de v1 a v2 sin perder la flota guardada. `01_ronda_A_sin_filtro`.
2. Con la ronda A, activé el filtro: queda 1 unidad (GO2-07, 29 %). Roté el teléfono y sigue en 1. Lo desactivé y vuelven las 3 (con AMR-03 en 30 % afuera mientras estuvo activo). `02_filtro_activo`, `03_filtro_tras_rotacion`.
3. En A abrí G1-02 (Recepción, 76 %), pasé el simulador a `b` y actualicé: la ficha dice Ascensor y 22 %. `04_ficha_G1-02_ronda_A`, `05_ficha_G1-02_ronda_B`.
4. Con esa ficha abierta activé el filtro: la ficha sigue y la lista queda en 1. `06_filtro_no_cierra_ficha`.
5. Pasé a `vacia` y actualicé: se aceptó, "Unidades (0)" y la ficha se cerró. `07_ronda_vacia_cierra_ficha`.
6. Marqué G1-02 como revisada, actualicé (sigue marcada), detuve el simulador, cerré el proceso y volví a abrir: la ficha dice "✔ Revisada" con "Copia local". `08` a `10`.
7. Con la ronda B guardada, pasé a `invalida` y actualicé: apareció el rechazo con el motivo, la lista siguió con las 2 unidades de B y la marca de revisada se mantuvo. Cerré el proceso, abrí sin red y mostró lo mismo. `11_ronda_invalida_rechazada`, `12_copia_valida_tras_reinicio`.
8. Sin conexión (simulador apagado) y cerrando el proceso entre pasos: marcar y quitar "revisada" se mantiene, y el filtro sigue funcionando (1 unidad con el filtro, 3 sin él). `13_revisada_sin_red`.
9. Con el teléfono en horizontal: la ficha abierta mantiene su estado, y marcar y quitar "revisada" funciona igual; al volver a vertical se conserva. `14_revisada_rotada`.

10. Entradas raras con un servidor aparte (sin tocar `simulador.py`): batería ausente, elemento `null`, unidad sin id, id repetido y batería negativa. En los cinco casos la ronda se rechazó con su motivo y la copia válida de la ronda B quedó intacta.

Otro arreglo menor: `network.xml` hacía fallar lint (error `NetworkSecurityConfig`, falta `includeSubdomains` en el dominio `localhost`); le agregué `includeSubdomains="false"`.

Para compilar: `JAVA_HOME=<JDK 17> ./gradlew assembleDebug`.
