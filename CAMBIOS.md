# Cambios - Andén (puesto móvil de inspección)

Tobias Rodriguez - Legajo 1177362

## Nota de la decisión de arquitectura

- **Decisión:** el ViewModel ahora guarda solo lo que elige el operador (qué unidad tiene abierta y si el filtro está prendido) más la flota completa. La lista, el contador y la ficha los calculo a partir de eso. La validación de lo que llega de la API la puse en el repositorio, antes de escribir en SQLite.
- **Síntoma:** `PanelState` guardaba `detail: Robot?`, o sea una copia del robot. Con G1-02 abierto en la ronda A, al actualizar a B la lista cambiaba pero la ficha seguía diciendo "Recepción, 76 %", y si la unidad desaparecía la ficha se quedaba abierta.
- **Prueba 1:** en A abrí G1-02, pasé el simulador a B y toqué Actualizar. La ficha pasó a "Ascensor · Batería 22%". Con el filtro prendido la ficha siguió abierta y el contador marcó 1.
- **Prueba 2:** con el simulador en `invalida` (AMR-03 con 145 %) toqué Actualizar. Salió "Ronda rechazada: AMR-03 informa batería 145 %, fuera de 0..100" y la lista siguió con las 2 unidades de B. Cerré la app, la abrí sin red y seguía igual.

## Antes de empezar: el proyecto no abría

Gradle tiraba "Configuring project ':app' without an existing directory": el repositorio tenía todos los archivos sueltos en la raíz. Los moví a la estructura normal de Android (`app/src/main/java/ar/edu/anden`, `res/layout`, `res/xml` y `gradle/wrapper`) con `git mv`, sin tocar lo que tenían adentro. Además hay que compilar con JDK 17: con el JDK 25 que tenía en la terminal, Gradle falla y el único mensaje es un "25".

## 1 - Priorizar visitas

Agregué el interruptor «Solo batería baja (menos de 30 %)». El 30 está en una constante (`LOW_BATTERY`) y también aparece en el texto, para que el operador vea cuál es el mínimo. Es estricto: en la ronda A, AMR-03 (30 %) queda afuera y GO2-07 (29 %) entra.

- El filtro vive en el ViewModel (y lo guardo también en `SavedStateHandle`), no en un `remember` de Compose, así que no se pierde al rotar.
- El contador sale de la lista ya filtrada, entonces siempre coincide con lo que se ve.
- La lista visible se filtra desde la flota completa que ya está en memoria. Por eso, al apagar el filtro vuelven todas las unidades, incluso sin red.
- Hice tocable toda la fila del interruptor y no solo el interruptor, que es más fácil de acertar con guantes.

## 2 - Seguir una unidad entre rondas

El problema era `detail: Robot?`, que guardaba una copia vieja del robot. Ahora el estado guarda solo el id seleccionado y la ficha se busca en la flota completa cada vez que se dibuja.

- De A a B, la ficha de G1-02 pasa sola a "Ascensor · Batería 22%".
- Si la unidad ya no está en la ronda, la ficha se cierra y me olvido del id (así no reaparece si la unidad vuelve en otra ronda).
- Como la ficha se busca en la flota completa y no en la lista filtrada, filtrar solo cambia la lista.

## 3 - Recordar la inspección

Cada actualización borra toda la tabla `fleet`, así que la marca no podía ser una columna de esa tabla: se perdería. Creé una tabla aparte, `reviewed(id TEXT PRIMARY KEY)`, que `replace()` no toca.

- Marcar usa `INSERT OR IGNORE`, así que marcar dos veces deja una sola fila, igual que marcar una. La identidad es el id del robot.
- La app ya estaba instalada con la base en versión 1, y en ese caso `onCreate` no corre. Por eso subí la base a la versión 2 y `onUpgrade` crea la tabla nueva sin tocar la flota guardada.
- La ficha muestra "✔ Revisada" al reabrirla. Probé que se mantiene después de actualizar y después de cerrar y volver a abrir la app sin red.
- Agregué también «Quitar revisada», que la consigna no pedía: sin eso, una marca puesta por error no se podía corregir. Es un `DELETE` por id, también se puede repetir sin problema, y lo probé igual: sin red, cerrando la app y con la pantalla rotada.

## 4 - Proteger la integridad del registro

Antes, `refresh()` hacía `store.replace(api.read())` sin mirar nada: una batería de 145 % se guardaba tal cual.

- Ahora `validateRound()` revisa la ronda entera antes de escribir. Si alguna batería está fuera de 0..100 tira `InvalidRoundException` y no toca SQLite, así que queda la última copia válida, también después de reiniciar.
- Lo que llega de la API lo leo primero en un `RobotDto` donde todos los campos pueden faltar. Recién después de validarlo lo convierto en `Robot`. Hice esto porque Gson deja en 0 un `Int` que no viene, y entonces una unidad sin batería se guardaba como 0 %. Ahora se rechaza la ronda con "G1-02 no informa batería".
- También rechazo la ronda si una unidad no trae id o sector, si hay un elemento `null` o si hay un id repetido.
- Una ronda vacía es válida y la acepto (se ve "Unidades (0)").
- El mensaje para el operador dice el motivo y que se conserva la copia: "Ronda rechazada: AMR-03 informa batería 145 %, fuera de 0..100. Se conserva la última copia válida." Cualquier otro error sigue mostrando "Lectura fallida. Podés reintentar."

## Cómo lo probé

Todo en el AVD Pixel 7 (API 34), con `simulador.py` y `adb reverse tcp:8765 tcp:8765`. Las capturas están en `capturas/`.

1. Instalé la versión nueva encima de la anterior con `adb install -r`, sin desinstalar: la base pasó de v1 a v2 y no perdió la flota guardada. `01_ronda_A_sin_filtro`.
2. Con la ronda A prendí el filtro: queda 1 unidad (GO2-07, 29 %). Roté el teléfono y sigue en 1. Lo apagué y volvieron las 3 (AMR-03, con 30 %, estuvo afuera mientras el filtro estaba prendido). `02_filtro_activo`, `03_filtro_tras_rotacion`.
3. En A abrí G1-02 (Recepción, 76 %), pasé el simulador a `b` y actualicé: la ficha dice Ascensor y 22 %. `04_ficha_G1-02_ronda_A`, `05_ficha_G1-02_ronda_B`.
4. Con esa ficha abierta prendí el filtro: la ficha sigue y la lista queda en 1. `06_filtro_no_cierra_ficha`.
5. Pasé a `vacia` y actualicé: la aceptó, quedó "Unidades (0)" y la ficha se cerró. `07_ronda_vacia_cierra_ficha`.
6. Marqué G1-02 como revisada, actualicé (sigue marcada), apagué el simulador, cerré la app y la volví a abrir: la ficha dice "✔ Revisada" con "Copia local". `08` a `10`.
7. Con la ronda B guardada, pasé a `invalida` y actualicé: apareció el rechazo con el motivo, la lista siguió con las 2 unidades de B y la marca de revisada se mantuvo. Cerré la app, la abrí sin red y mostró lo mismo. `11_ronda_invalida_rechazada`, `12_copia_valida_tras_reinicio`.
8. Sin conexión (simulador apagado) y cerrando la app entre paso y paso: marcar y quitar "revisada" se mantiene, y el filtro sigue andando (1 unidad con el filtro, 3 sin él). `13_revisada_sin_red`.
9. Con el teléfono en horizontal: la ficha abierta se mantiene, marcar y quitar "revisada" anda igual, y al volver a vertical se conserva. `14_revisada_rotada`.
10. Con un servidor aparte (sin tocar `simulador.py`) probé entradas raras: batería ausente, elemento `null`, unidad sin id, id repetido y batería negativa. En los cinco casos rechazó la ronda con su motivo y la copia válida de la ronda B quedó intacta.

Un arreglo más: `network.xml` hacía fallar el lint (error `NetworkSecurityConfig`, le faltaba `includeSubdomains` al dominio `localhost`). Le puse `includeSubdomains="false"`.

Para compilar: `JAVA_HOME=<JDK 17> ./gradlew assembleDebug`.
