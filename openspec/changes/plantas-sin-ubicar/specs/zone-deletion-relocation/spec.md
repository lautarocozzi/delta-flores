# Delta for zone-deletion-relocation

Capacidad nueva. Todo en PR 2 (depende de PR 1). El historial de estas movidas se registra recién en PR 3.

## ADDED Requirements

### Requirement: Borrado con destino opcional (PR 2)

`DELETE /api/zonas/{id}?targetZonaId=` SHALL mover todas las plantas de la zona a la zona destino en una única transacción. Sin `targetZonaId`, SHALL comportarse como hoy: las plantas quedan sin ubicar y conservan `ubicacion` (requisito de `unplaced-plants`). El parámetro SHALL ser opcional (retrocompatible).

#### Scenario: Sin destino

- GIVEN una zona con 4 plantas
- WHEN `DELETE /api/zonas/{id}` sin parámetro
- THEN la zona se borra y las 4 plantas quedan sin ubicar

#### Scenario: Con destino

- GIVEN una zona con 4 plantas y una zona destino de la misma sala con espacio
- WHEN `DELETE /api/zonas/{id}?targetZonaId=T`
- THEN las 4 plantas quedan en T y la zona origen se borra

### Requirement: Asignación de celdas en destino (PR 2)

Al mover, el sistema SHALL conservar `(col, fila)` si la celda destino está libre; si no, SHALL usar las primeras celdas libres (fila luego columna). `ubicacion` SHALL regenerarse con `DtoMapper.generarUbicacion`.

#### Scenario: Celda libre

- GIVEN una planta en (col 2, fila 1) y esa celda libre en destino
- WHEN se mueve
- THEN queda en (2, 1) del destino

#### Scenario: Celda ocupada

- GIVEN (2, 1) ocupada en destino
- WHEN se mueve la planta
- THEN recibe la primera celda libre y su `ubicacion` refleja destino/col/fila

### Requirement: Todo o nada, 409 si no entran (PR 2)

Si el destino no tiene celdas libres suficientes, el sistema SHALL responder `409` con mensaje claro, SHALL NOT borrar la zona y SHALL NOT mover ninguna planta.

#### Scenario: Destino sin espacio

- GIVEN 4 plantas y un destino con 2 celdas libres
- WHEN se borra con `targetZonaId`
- THEN responde `409` con mensaje claro
- AND la zona y las 4 plantas permanecen intactas

### Requirement: Validaciones de destino y acceso (PR 2)

El destino SHALL pertenecer a la misma sala y no SHALL ser la zona a borrar. El sistema SHALL exigir `checkAccess(EDITOR)` sobre la sala de origen y la de destino.

#### Scenario: Destino en otra sala

- GIVEN `targetZonaId` de una zona de otra sala
- WHEN se invoca el `DELETE`
- THEN se rechaza y no hay cambios

#### Scenario: Destino igual al origen

- GIVEN `targetZonaId = {id}`
- WHEN se invoca el `DELETE`
- THEN se rechaza y no hay cambios

#### Scenario: Sin permiso de editor

- GIVEN un usuario sin rol EDITOR en la sala
- WHEN invoca el `DELETE`
- THEN recibe el rechazo de acceso y no hay cambios

### Requirement: Diálogo de borrado (PR 2)

`FormularioSala` y `ZonaGridModal` SHALL mostrar un diálogo con "Mover a zona ___" y "Dejar sin ubicar", con "Dejar sin ubicar" como default. Tras confirmar, la UI SHALL invalidar plantas y zonas de la sala.

#### Scenario: Default seguro

- GIVEN el diálogo recién abierto
- WHEN el usuario confirma sin cambiar nada
- THEN se borra sin `targetZonaId` y las plantas quedan sin ubicar

#### Scenario: Mover y refrescar

- GIVEN el usuario elige una zona destino y confirma
- WHEN el backend responde OK
- THEN las plantas se ven en el destino sin recargar

#### Scenario: Error 409

- GIVEN el backend responde `409`
- WHEN el diálogo recibe el error
- THEN muestra el mensaje y la zona sigue existiendo
