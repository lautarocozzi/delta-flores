# Delta for unplaced-plants

Capacidad nueva. Complementa `zonas-y-grid-plantas`. Regla rectora: ningún dato se destruye; la `ubicacion` vieja de una planta sin zona se conserva hasta migrarla al historial (PR 3).

## ADDED Requirements

### Requirement: Conservación de `ubicacion` al quedar sin zona (PR 1)

Cuando una planta queda sin zona (borrado de zona o `updateUbicacion` con `zonaId = null`), el sistema SHALL poner `zona`, `columnaEnZona` y `filaEnZona` en `null` y SHALL NOT modificar el valor almacenado de `ubicacion`. (Hoy `updateUbicacion(null)` la pone en `""`: se alinea a conservar.)

#### Scenario: Borrado de zona

- GIVEN una planta en la zona "A" con `ubicacion = "A-F2-C3"`
- WHEN se borra la zona "A" sin destino
- THEN la planta tiene `zona/col/fila = null`
- AND `ubicacion` sigue siendo `"A-F2-C3"`

#### Scenario: Desasignación explícita

- GIVEN una planta con zona y `ubicacion` no vacía
- WHEN se llama `updateUbicacion` con `zonaId = null`
- THEN `zona/col/fila` quedan `null` y `ubicacion` no cambia

### Requirement: Sin plantas fantasma (PR 1)

El sistema SHALL ignorar las plantas con `zonaId == null` en `getByUbicacion` y en cualquier lookup por celda o zona. `PlantListView` y `PlantProfile` SHALL mostrar "Sin ubicar" en lugar del string almacenado cuando `zonaId == null`.

#### Scenario: Letra de zona reusada

- GIVEN una planta sin zona con `ubicacion = "A-F2-C3"` y una zona "A" nueva
- WHEN se consulta `getByUbicacion("A-F2-C3")`
- THEN la planta sin zona no se devuelve

#### Scenario: Display

- GIVEN una planta con `zonaId == null` y `ubicacion` no vacía
- WHEN se muestra en el listado o en su perfil
- THEN se lee "Sin ubicar" y no el string viejo

### Requirement: Ubicación derivada, sin texto libre (PR 1; migración en PR 3)

Una planta SHALL estar en una celda de zona o "Sin ubicar". `ubicacion` SHALL derivarse únicamente de `zona/col/fila` (`DtoMapper.generarUbicacion`). `NewPlantForm` y `FormularioPlanta` SHALL NOT ofrecer un input de ubicación de texto libre. La API SHALL ignorar (no rechazar) un `ubicacion` enviado en create/update y SHALL derivarlo, por compatibilidad con clientes viejos. Si la planta no tiene zona, create SHALL dejar `ubicacion = ""`; update SHALL NOT sobrescribir un valor legacy ya almacenado (se preserva hasta PR 3). El texto libre existente se migra al historial según `plant-location-history`.

#### Scenario: Formularios

- GIVEN el formulario de alta o edición de planta
- WHEN se renderiza
- THEN solo ofrece el selector de zona/celda y no hay input de texto de ubicación

#### Scenario: API recibe texto libre en create

- GIVEN un `POST /api/plantas` con `ubicacion: "estante raro"` y `zonaId = Z`, col 2, fila 3
- WHEN se persiste
- THEN responde `201` y `ubicacion` se deriva de la zona/col/fila, no de `"estante raro"`

#### Scenario: API recibe texto libre sin zona

- GIVEN un `POST /api/plantas` con `ubicacion: "estante raro"` y sin zona
- WHEN se persiste
- THEN responde `201`, la planta queda "Sin ubicar" y `ubicacion = ""`

#### Scenario: Update no pisa valor legacy

- GIVEN una planta sin zona con `ubicacion = "Sala X / Zona"` legacy
- WHEN se actualiza otro campo, con o sin `ubicacion` en el body
- THEN `ubicacion` almacenada no cambia (PR 1) hasta que la migración la mueva al historial

### Requirement: Bandeja "Sin ubicar" por sala (PR 1)

`usePlantas` SHALL exponer `sinUbicar` = plantas de la sala con `zonaId == null`, derivado en el cliente de `GET /api/plantas/sala/{id}` (sin endpoints nuevos). La vista de sala SHALL mostrar el bloque "Sin ubicar (N)" solo si N > 0, con cada planta enlazada a su detalle.

#### Scenario: Con plantas sin ubicar

- GIVEN una sala con 3 plantas con `zonaId == null`
- WHEN se abre la vista de sala
- THEN se muestra "Sin ubicar (3)" con las 3 plantas clickeables

#### Scenario: Sin plantas sin ubicar

- GIVEN una sala donde todas las plantas tienen zona
- WHEN se abre la vista de sala
- THEN el bloque no se renderiza

### Requirement: Filtro "Sin ubicar" en el listado (PR 1)

El card "Plantas en esta Sala" de `SalaDetailPage` SHALL ofrecer el filtro "Sin ubicar (N)" (chip), que SHALL mostrar exactamente las plantas con `zonaId == null`. (`SalaFilterPanel` y `PlantListView` no están montados en ninguna página, por eso el filtro vive en `SalaDetailPage`.)

#### Scenario: Filtro activo

- GIVEN plantas con y sin zona
- WHEN se activa "Sin ubicar"
- THEN el listado muestra solo las de `zonaId == null`

### Requirement: Asignar una planta sin ubicar (PR 1)

Cada planta de la bandeja SHALL tener un botón "Asignar" que reutiliza el selector de zona/celda y `updateUbicacion`. El backend SHALL rechazar celdas fuera de grilla u ocupadas. Tras asignar, la UI SHALL invalidar `["plantas","sala",id]` y `["zonas","sala",id]` y actualizarse sin recargar.

#### Scenario: Asignación exitosa

- GIVEN una planta en la bandeja y una celda libre
- WHEN el usuario la asigna
- THEN la planta sale de la bandeja y aparece en la celda sin recargar la página

#### Scenario: Celda ocupada

- GIVEN una celda ocupada por otra planta
- WHEN se intenta asignar
- THEN el backend rechaza y la planta permanece en la bandeja

### Requirement: Acceso (PR 1)

La bandeja SHALL ser un filtro sobre datos ya autorizados; no SHALL introducir reglas de acceso nuevas.

#### Scenario: Usuario sin acceso a la sala

- GIVEN un usuario sin acceso a la sala
- WHEN pide `GET /api/plantas/sala/{id}`
- THEN recibe el rechazo habitual y no ve plantas sin ubicar
