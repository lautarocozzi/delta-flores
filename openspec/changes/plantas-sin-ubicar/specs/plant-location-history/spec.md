# Delta for plant-location-history

Capacidad nueva. Todo en PR 3 (depende de PR 2). Si el forecast excede 400 líneas: 3a backend (eventos, recorder, migración), 3b frontend (timeline/bitácora/vista).

## ADDED Requirements

### Requirement: `LocationChangeEvent` (PR 3)

El sistema SHALL persistir cambios de ubicación como subtipo de `PlantEvent` con discriminador `LOCATION_CHANGE`, con: `zonaId` origen/destino (nullable), snapshot del nombre de zona origen/destino, col/fila origen/destino, `origin` (`ZONA_DELETED`, `ASSIGNED`, `MOVED_ON_DELETE`, `SWAPPED`, `LEGACY_MIGRATION`) y `approximate` (boolean). El snapshot SHALL sobrevivir al borrado de la zona.

#### Scenario: Evento tras borrar la zona

- GIVEN una planta en la zona "A" (2, 3)
- WHEN se borra la zona "A" sin destino
- THEN existe un evento `LOCATION_CHANGE` con origen "A" (2, 3), destino `null` y `origin = ZONA_DELETED`
- AND el nombre "A" persiste aunque la zona ya no exista

### Requirement: Registro en todos los caminos de escritura (PR 3)

Cada camino de escritura SHALL generar exactamente un `LocationChangeEvent` por planta afectada, vía un único `LocationHistoryRecorder`: (1) `deleteZona` sin destino (`ZONA_DELETED`), (2) `deleteZona` con destino (`MOVED_ON_DELETE`), (3) `updateUbicacion` (`ASSIGNED`), (4) `swapPlantasUbicacion` (`SWAPPED`, un evento por cada planta), (5) create/update de planta cuando cambia la zona o la celda (`ASSIGNED`). Si la ubicación no cambia, SHALL NOT registrarse evento.

#### Scenario: Un test por camino

- GIVEN cada uno de los 5 caminos
- WHEN se ejecuta sobre N plantas
- THEN se crean exactamente N eventos con el `origin` correspondiente

#### Scenario: Swap

- GIVEN dos plantas en celdas distintas
- WHEN se hace swap
- THEN cada una tiene un evento `SWAPPED` con origen y destino invertidos

#### Scenario: Sin cambio

- GIVEN una planta en una celda
- WHEN se actualiza otro campo sin cambiar zona/col/fila
- THEN no se crea evento

### Requirement: Limpieza de `ubicacion` tras registrar (PR 3)

Desde PR 3, `deleteZona` y `updateUbicacion(zonaId = null)` SHALL limpiar `ubicacion` (`""`) solo después de registrar el evento, en la misma transacción. Si el registro falla, `ubicacion` SHALL NOT limpiarse.

#### Scenario: Orden evento y limpieza

- GIVEN una planta con `ubicacion = "A-F2-C3"`
- WHEN se borra su zona
- THEN el evento existe y `ubicacion = ""`

#### Scenario: Falla del registro

- GIVEN un error al persistir el evento
- WHEN se borra la zona
- THEN la transacción revierte y `ubicacion` conserva su valor

### Requirement: Migración legacy (PR 3)

Al arrancar, un `ApplicationRunner` (`LegacyUbicacionMigration`, activable por property) SHALL procesar las plantas con `zona IS NULL AND trim(ubicacion) <> ''`. Por planta, en una transacción, SHALL crear un evento `LEGACY_MIGRATION` con `approximate = true` y limpiar `ubicacion`. Si el string matchea `{zona}-F{n}-C{m}`, SHALL parsear zona/fila/columna; si no (p. ej. `"Sala X / Zona"` o texto libre del usuario), SHALL guardar el string crudo como snapshot de zona con col/fila `null`. Ningún valor SHALL descartarse. La migración SHALL ser idempotente: ejecutarla dos veces no duplica eventos.

#### Scenario: Formato parseable

- GIVEN una planta sin zona con `ubicacion = "A-F2-C3"`
- WHEN corre la migración
- THEN hay un evento `LEGACY_MIGRATION` con zona "A", fila 2, columna 3, `approximate = true`
- AND `ubicacion = ""`

#### Scenario: Texto libre

- GIVEN una planta sin zona con `ubicacion = "estante del fondo"`
- WHEN corre la migración
- THEN el evento guarda `"estante del fondo"` crudo como snapshot de zona, col/fila `null`, `approximate = true`
- AND `ubicacion = ""` y el texto sigue recuperable desde el evento

#### Scenario: Idempotencia

- GIVEN la migración ya ejecutada
- WHEN corre otra vez
- THEN no se crean eventos nuevos

#### Scenario: Fallo parcial

- GIVEN un error al procesar una planta
- WHEN corre la migración
- THEN esa planta conserva `ubicacion` sin evento, y se reintenta en la siguiente ejecución

#### Scenario: Desactivada

- GIVEN la property de migración desactivada
- WHEN arranca la app
- THEN no se modifica ninguna planta

### Requirement: Fecha de eventos migrados (PR 3)

Los eventos migrados SHALL llevar la fecha de migración (`@CreationTimestamp`, la real es desconocida) y `approximate = true`. La UI SHALL marcar visualmente toda entrada aproximada.

#### Scenario: Marca de aproximado

- GIVEN un evento `LEGACY_MIGRATION`
- WHEN se muestra en la UI
- THEN se ve marcado como "aproximado"

### Requirement: Visualización en timeline, bitácora e historial (PR 3)

`LOCATION_CHANGE` SHALL entrar en tipos/Zod de eventos y mostrarse en el timeline semanal y en la bitácora como evento de sistema (distinguible de una nota de usuario) y filtrable por tipo. La ficha de planta SHALL incluir una vista "Historial de zonas" que lista las zonas pasadas en orden cronológico, con snapshot de nombre, col/fila y marca de aproximadas.

#### Scenario: Historial de zonas

- GIVEN una planta con 3 eventos de ubicación, uno aproximado
- WHEN se abre "Historial de zonas"
- THEN lista los 3 en orden cronológico con el aproximado marcado

#### Scenario: Zona ya borrada

- GIVEN un evento cuya zona fue borrada
- WHEN se muestra
- THEN se ve el nombre del snapshot

#### Scenario: Distinción de notas

- GIVEN un `LOCATION_CHANGE` y una nota de usuario
- WHEN se listan en la bitácora
- THEN el primero se identifica como cambio de ubicación del sistema

### Requirement: Eventos de ubicación inmutables (PR 3)

No SHALL existir edición ni borrado manual de eventos de ubicación en esta iteración.

#### Scenario: Sin edición manual

- GIVEN un `LOCATION_CHANGE`
- WHEN se revisa la UI
- THEN no ofrece acciones de editar ni borrar ese evento
